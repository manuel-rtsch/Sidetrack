package io.github.manuelrtsch.sidetrack.playback

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.action.LocalActionBarHeight
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.ARTWORK_CACHE_PX
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.ArtworkAccess
import io.github.manuelrtsch.sidetrack.data.ArtworkImages
import io.github.manuelrtsch.sidetrack.mediaIdOrNull
import io.github.manuelrtsch.sidetrack.mediaTextOrNull
import io.github.manuelrtsch.sidetrack.settings.SidetrackLocalSettings
import io.github.manuelrtsch.sidetrack.ui.CompactCorner
import io.github.manuelrtsch.sidetrack.ui.rememberShapeIndication
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/*
 * The song Now Playing layout: the cover fills the screen as a blurred backdrop, so it spends none of
 * the 480 x 640 panel on itself and the type takes that room. A separate layout rather than a variant
 * of [NowPlayingScreen] because the experiment is about what the screen becomes once the artwork
 * stops being a tile; episodes keep the existing screen, where the artwork carries the show.
 *
 * The backdrop is decorative except for one gesture: tapping it opens the album. It is not a focus
 * target, so a 480 dp tap area never lands in the D-pad order; the keypad opens the album from the
 * row under the artist instead, which is the one thing this layout would otherwise lose with the
 * cover.
 */

/**
 * The Now Playing backdrop setting, shared by the screen and Appearance. It persists in
 * [SidetrackLocalSettings]; the listener keeps a second screen (or a second Now Playing instance)
 * in step when the pref changes elsewhere.
 */
@Stable
internal class NowPlayingBackdropSetting internal constructor(
    private val settings: SidetrackLocalSettings
) {
    var enabled by mutableStateOf(settings.nowPlayingBackdrop)
        private set

    fun toggle() = set(!enabled)

    fun set(value: Boolean) {
        if (value == enabled) return
        enabled = value
        settings.nowPlayingBackdrop = value
    }

    internal fun observe(): () -> Unit = settings.observeNowPlayingBackdrop {
        enabled = settings.nowPlayingBackdrop
    }
}

@Composable
internal fun rememberNowPlayingBackdropSetting(): NowPlayingBackdropSetting {
    val context = LocalContext.current.applicationContext
    val setting = remember(context) { NowPlayingBackdropSetting(SidetrackLocalSettings(context)) }
    DisposableEffect(setting) {
        val stop = setting.observe()
        onDispose(stop)
    }
    return setting
}

/** How much the cover is softened behind the controls. Enough to read type over it, not a glass.
 * The softening itself happens once, at decode (see [blurredBackdrop]); this is the size it aims at.
 * 8 dp keeps the cover's colour masses — the blue field, the amber blobs — legible as the artwork
 * rather than dissolving them into a flat wash, which is what larger radii did. */
private val BackdropBlur = 8.dp

/** API level where [Modifier.blur] is supported (Android 12 / API 31). */
private val BlurApiLevel = 31

/**
 * The scrim's darkness at the anchors of the panel wash, top to bottom: solid black at both edges,
 * the lightest band of artwork above and below the words, and its darkest across the title and
 * artist. The values are the wash's shape, not layers to stack: one gradient is painted, so nothing
 * superposes on anything else. The words' darkness is the one exception: it is computed from the
 * artwork's own brightness (see [shadeAlpha]), not fixed here.
 *
 * [TopBandAlpha] is only used when [TOP_FADE_ENABLED] is on — the slightly darker band the top edge
 * used to keep below its fade. With the fade off it made the top of the panel darker than the words
 * on dark covers (the wash rose to a fixed 0.22 while the measured shade sat at 0.15), so the top
 * now shares [ClearAlpha] and the wash is symmetric: light above, darkest at the words, light below.
 */
private val EdgeAlpha = 1f
private val TopBandAlpha = 0.22f
private val ClearAlpha = 0.15f

/**
 * Whether the panel's top edge fades down from black. Optional by design: the wash reads fine
 * without it on most artwork, and it costs the top of bright covers their brightest band. Off for
 * now.
 */
private const val TOP_FADE_ENABLED = false

/**
 * The contrast ratio the words' shade aims for: WCAG AA for normal text. The title is large text,
 * but the artist line is not, and very bright covers made the 3:1 target read as a struggle — so
 * the shade aims at the stricter ratio. It is still the least black that brings the artwork behind
 * the words to this ratio against the text colour, and none at all where the artwork already meets
 * it, which is most dark covers.
 */
private const val TARGET_CONTRAST = 4.5f

/** The most the words' shade may darken, however bright the artwork: past this the cover stops reading as a cover. */
private const val MAX_TEXT_SHADE = 0.75f

/** The words' shade before the artwork's brightness has been measured: the first frame only. */
private const val FALLBACK_TEXT_SHADE = 0.35f

/** How far above the title the shade starts, and how far below the artist it has faded out again. */
private val TextShadeFadeIn = 80.dp
private val TextShadeFadeOut = 96.dp

/** Where the top edge's black has eased into the top band: a short ramp, not a wash down the panel.
 * Only consulted when [TOP_FADE_ENABLED] is on; with the fade off the top anchor is already final. */
private val TopBandReach = 0.12f

/** The words' band before it has been measured, as fractions of the panel: the first frame only. */
private val TextFallbackTop = 0.30f
private val TextFallbackBottom = 0.42f

/**
 * The wash's darkness at [t], eased between its anchors: every segment runs on smoothstep, so each
 * anchor is a smooth crest or trough rather than a corner, and the panel reads as one continuous
 * wash of black over the artwork instead of several fades stacked on each other.
 */
private fun alphaAt(anchors: List<Pair<Float, Float>>, t: Float): Float {
    val next = anchors.indexOfFirst { it.first >= t }.coerceAtLeast(1)
    val (t0, a0) = anchors[next - 1]
    val (t1, a1) = anchors[next]
    if (t1 <= t0) return a1
    val local = ((t - t0) / (t1 - t0)).coerceIn(0f, 1f)
    return a0 + (a1 - a0) * smoothstep(local)
}

/** Samples [anchors] (panel fractions to alphas) into the fine gradient that paints the wash. */
private fun sampledScrim(anchors: List<Pair<Float, Float>>, steps: Int = 96): Brush {
    val stops = (0..steps).map { index ->
        val t = index / steps.toFloat()
        t to Color.Black.copy(alpha = alphaAt(anchors, t))
    }
    return Brush.verticalGradient(*stops.toTypedArray())
}

private fun smoothstep(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** The artwork sampled this small for the words' shade: one pixel per row band, sixteen across. */
private const val LUMINANCE_COLUMNS = 16
private const val LUMINANCE_ROWS = 32

/** WCAG's sRGB decode: an encoded channel to linear light. */
private fun toLinear(channel: Float): Float = if (channel <=
    0.04045f
) {
    channel / 12.92f
} else {
    ((channel + 0.055f) / 1.055f).pow(2.4f)
}

/** The relative luminance of an encoded sRGB colour (WCAG). */
private fun luminance(r: Float, g: Float, b: Float): Float =
    0.2126f * toLinear(r) + 0.7152f * toLinear(g) + 0.0722f * toLinear(b)

/**
 * The least black overlay that brings the artwork's colour down to [TARGET_CONTRAST] against text
 * of [textLuminance]: zero where the artwork already meets the ratio on its own. The overlay
 * blends in sRGB, so the search runs on the encoded channels and judges the result in linear
 * light; twelve bisections are four orders of magnitude finer than a step of alpha.
 */
private fun shadeAlpha(artwork: Triple<Float, Float, Float>, textLuminance: Float): Float {
    fun contrast(alpha: Float): Float {
        val scale = 1f - alpha
        val light = luminance(artwork.first * scale, artwork.second * scale, artwork.third * scale)
        return (maxOf(textLuminance, light) + 0.05f) / (minOf(textLuminance, light) + 0.05f)
    }
    if (contrast(0f) >= TARGET_CONTRAST) return 0f
    var low = 0f
    var high = 1f
    repeat(12) {
        val middle = (low + high) / 2f
        if (contrast(middle) >= TARGET_CONTRAST) high = middle else low = middle
    }
    return high.coerceAtMost(MAX_TEXT_SHADE)
}

/**
 * The artwork's brightness row by row: the mean encoded sRGB colour of each of [LUMINANCE_ROWS]
 * horizontal bands of [scaled], averaged over the middle half of the width — the strip the
 * centred words sit on, not the edges the panel may crop away.
 */
private fun rowChannels(scaled: Bitmap): FloatArray {
    val pixels = IntArray(scaled.width * scaled.height)
    scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
    val from = scaled.width / 4
    val width = scaled.width - 2 * from
    val out = FloatArray(LUMINANCE_ROWS * 3)
    for (row in 0 until LUMINANCE_ROWS) {
        var r = 0f
        var g = 0f
        var b = 0f
        for (column in from until scaled.width - from) {
            val pixel = pixels[row * scaled.width + column]
            r += ((pixel shr 16) and 0xFF) / 255f
            g += ((pixel shr 8) and 0xFF) / 255f
            b += (pixel and 0xFF) / 255f
        }
        out[row * 3] = r / width
        out[row * 3 + 1] = g / width
        out[row * 3 + 2] = b / width
    }
    return out
}

/**
 * The one scrim over the whole panel: solid black behind the action bar, up through the lightest
 * band of artwork, darkest across the words, and back out through the same clear band above them —
 * into the top edge, whose fade to black [TOP_FADE_ENABLED] decides. One gradient rather than a base plus a
 * shade plus two edge fades, because stacked fades superpose — every transition was the sum of two
 * or three ramps, and on bright artwork the pile-ups read as bands rather than as one darkening.
 *
 * The darkness follows the things it serves. The bottom is anchored to the chrome's real geometry,
 * so the action bar has no seam and the artwork never meets it directly. The words' band follows
 * the title and artist where the body placed them — the body's spacers are weights, so where the
 * words land depends on how many lines the title takes — and its darkness is not a constant but
 * the least black [shadeAlpha] finds that puts the artwork behind the words at a standard
 * contrast against the text: none on dark covers, more only as the cover brightens. [rows] is the
 * artwork's row-by-row brightness (see [rememberBackdropRows]); [side] maps the words' position
 * onto the drawn image, which is the panel's width at most and anchored to its top.
 */
@Composable
private fun BoxScope.PanelScrim(
    maxHeight: Dp,
    spacing: SidekitSpacing,
    side: Dp,
    textBlock: Rect?,
    backdropTop: Float?,
    rows: FloatArray?
) {
    val density = LocalDensity.current
    val text = SidekitTheme.colors.light
    val actionBarTop = maxHeight - spacing.pagePadding - LocalActionBarHeight.current
    val transportTop = actionBarTop - spacing.pageGap - spacing.itemHeight
    val (textTop, textBottom) = if (textBlock != null && backdropTop != null) {
        with(density) {
            (textBlock.top - backdropTop).toDp() to (textBlock.bottom - backdropTop).toDp()
        }
    } else {
        maxHeight * TextFallbackTop to maxHeight * TextFallbackBottom
    }
    // The words' shade: the artwork's own brightness in the band the words occupy, read off the
    // row profile. Before the profile exists, a middling shade holds the first frame.
    val textShade = rows?.let { profile ->
        val from = ((textTop.value / side.value) * LUMINANCE_ROWS).toInt().coerceIn(
            0,
            LUMINANCE_ROWS - 1
        )
        val to = (((textBottom.value / side.value) * LUMINANCE_ROWS).toInt() + 1).coerceIn(
            from + 1,
            LUMINANCE_ROWS
        )
        var r = 0f
        var g = 0f
        var b = 0f
        for (row in from until to) {
            r += profile[row * 3]
            g += profile[row * 3 + 1]
            b += profile[row * 3 + 2]
        }
        val bands = (to - from).toFloat()
        shadeAlpha(
            Triple(r / bands, g / bands, b / bands),
            luminance(text.red, text.green, text.blue)
        )
    } ?: FALLBACK_TEXT_SHADE
    // Never lighter than the bands around it: the wash dips to the words, it does not rise.
    val shade = textShade.coerceAtLeast(ClearAlpha)
    // Above the words the wash holds the same clear band, so the fade in is the mirror of the fade
    // out instead of a step up to a darker fixed top. Only the optional top-edge fade asks for a
    // darker anchor, and only then is its easing anchor needed.
    val topAlpha = if (TOP_FADE_ENABLED) EdgeAlpha else ClearAlpha
    val anchors = buildList {
        add(0.dp to topAlpha)
        if (TOP_FADE_ENABLED) add((maxHeight * TopBandReach) to TopBandAlpha)
        add((textTop - TextShadeFadeIn) to ClearAlpha)
        add(textTop to shade)
        add(textBottom to shade)
        add((textBottom + TextShadeFadeOut) to ClearAlpha)
        add(transportTop to ClearAlpha)
        add(actionBarTop to EdgeAlpha)
        add(maxHeight to EdgeAlpha)
    }.map { (y, alpha) -> (y / maxHeight).coerceIn(0f, 1f) to alpha }
        .sortedBy { it.first }
    Box(Modifier.matchParentSize().background(sampledScrim(anchors)))
}

/**
 * The cover, scaled to cover the panel's width (cropped at the long axis, never letterboxed).
 * On Android 12+ it's blurred; on older versions the scrim alone carries readability. [PanelScrim]
 * is the whole darkening: one wash from the black edges through the clear artwork to the words.
 */
@Composable
internal fun ArtworkBackdrop(
    item: MediaItem,
    onOpenAlbum: (() -> Unit)?,
    modifier: Modifier = Modifier,
    textBlock: Rect? = null
) {
    val spacing = SidekitTheme.spacing
    var backdropTop by remember { mutableStateOf<Float?>(null) }
    BoxWithConstraints(
        modifier
            .clipToBounds()
            .onGloballyPositioned { backdropTop = it.boundsInRoot().top }
    ) {
        val actionBarTop = maxHeight - spacing.pagePadding - LocalActionBarHeight.current
        val side = maxOf(maxWidth, actionBarTop)
        val blurSupported = Build.VERSION.SDK_INT >= BlurApiLevel
        // One decode serves the drawn cover and the words' shade: the profile is read off the same
        // pixels the backdrop paints.
        val bitmap = rememberBackdropBitmap(item.artUrl, side, blurSupported)
        val rows = rememberBackdropRows(bitmap, item.artRes)
        // Artwork image (blurred on API 31+)
        BackdropImage(bitmap, item.artRes, side, blurSupported, Modifier.align(Alignment.TopCenter))
        // The one wash over the artwork: clear across the middle, darkest at the words by exactly
        // as much as their artwork needs.
        PanelScrim(maxHeight, spacing, side, textBlock, backdropTop, rows)
        // Tap handling
        val open by rememberUpdatedState(onOpenAlbum)
        Box(
            Modifier
                .matchParentSize()
                .then(
                    if (onOpenAlbum == null) {
                        Modifier
                    } else {
                        val openAlbumLabel = LocalContext.current.resources.getString(
                            R.string.a11y_open_album
                        )
                        Modifier
                            .pointerInput(item.id) { detectTapGestures { open?.invoke() } }
                            .semantics {
                                onClick(label = openAlbumLabel) {
                                    open?.invoke()
                                    open != null
                                }
                            }
                    }
                )
        )
    }
}

@Composable
private fun BackdropImage(
    bitmap: ImageBitmap?,
    artRes: Int,
    side: Dp,
    blurSupported: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier.size(side)) {
        when {
            bitmap != null -> key(bitmap) {
                // The bitmap arrives already blurred (or deliberately sharp on devices without
                // blur support), so drawing adds no render effect: the frame loop blits.
                Image(
                    bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                    filterQuality = FilterQuality.Medium
                )
            }

            artRes != 0 -> Image(
                painterResource(artRes),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().then(
                    if (blurSupported) Modifier.blur(BackdropBlur) else Modifier
                ),
                contentScale = ContentScale.Crop
            )
        }
    }
}

/**
 * One box-blur pass over [pixels], horizontally or vertically, with an edge-clamped sliding
 * window: each output pixel is the mean of its window, edge pixels repeated outward. Two passes
 * per axis (four in all) approximate a Gaussian closely enough for artwork whose detail is being
 * destroyed anyway, and 256 x 256 is cheap even run naively on the default dispatcher.
 */
private fun boxBlurPass(
    pixels: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean
) {
    val len = if (horizontal) width else height
    val lines = if (horizontal) height else width
    val window = 2 * radius + 1
    val tmp = IntArray(pixels.size)
    fun at(i: Int, line: Int) = if (horizontal) {
        line * width + i.coerceIn(0, width - 1)
    } else {
        i.coerceIn(0, height - 1) * width + line
    }
    for (line in 0 until lines) {
        var sr = 0
        var sg = 0
        var sb = 0
        for (k in -radius..radius) {
            val c = pixels[at(k, line)]
            sr += (c shr 16) and 0xFF
            sg += (c shr 8) and 0xFF
            sb += c and 0xFF
        }
        for (i in 0 until len) {
            val c = pixels[at(i, line)]
            tmp[at(i, line)] =
                (c and -0x1000000) or ((sr / window) shl 16) or ((sg / window) shl 8) or
                (sb / window)
            val out = pixels[at(i - radius, line)]
            sr -= (out shr 16) and 0xFF
            sg -= (out shr 8) and 0xFF
            sb -= out and 0xFF
            val incoming = pixels[at(i + radius + 1, line)]
            sr += (incoming shr 16) and 0xFF
            sg += (incoming shr 8) and 0xFF
            sb += incoming and 0xFF
        }
    }
    tmp.copyInto(pixels)
}

/**
 * The backdrop's blur, applied once where the bitmap is loaded instead of every frame: [Modifier.blur]
 * ran a render effect over the drawn layer on every pass, while the cover's detail is destined for
 * the bin anyway. Two box passes per axis spread an edge over about four radii, so [radius] is
 * scaled from the drawn size to land on [BackdropBlur] of visible softness whatever the source is.
 */
private fun blurredBackdrop(source: ImageBitmap, radius: Int): ImageBitmap {
    if (radius < 1) return source
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.asAndroidBitmap().getPixels(pixels, 0, width, 0, 0, width, height)
    repeat(2) {
        boxBlurPass(pixels, width, height, radius, horizontal = true)
        boxBlurPass(pixels, width, height, radius, horizontal = false)
    }
    val blurred = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    blurred.setPixels(pixels, 0, width, 0, 0, width, height)
    return blurred.asImageBitmap()
}

/**
 * The remote cover, loaded and blurred once per track. With blur (API 31+) the detail is destroyed
 * anyway, so ask for the square the media session already fetched: one download, decode and disk
 * entry serve the notification, the lock screen and this backdrop — and soften it here, off the
 * main thread, so the frame loop draws a finished bitmap instead of re-blurring a layer per frame.
 * Without blur the cover is drawn sharply, so it needs the panel's own size and is the one case
 * where the two requests diverge.
 */
@Composable
private fun rememberBackdropBitmap(
    artUrl: String?,
    side: Dp,
    blurSupported: Boolean
): ImageBitmap? {
    val url = artUrl.mediaTextOrNull() ?: return null
    val context = LocalContext.current.applicationContext
    val px = if (blurSupported) {
        ARTWORK_CACHE_PX
    } else {
        with(LocalDensity.current) { side.roundToPx() }.coerceIn(96, ARTWORK_CACHE_PX * 4)
    }
    // The blur radius in source pixels: [BackdropBlur] of screen softness expressed in the
    // bitmap's own scale. The scale comes from the drawn size in dp, not in pixels, so the same
    // dp of softness survives whatever the screen density is — measuring against `side.roundToPx()`
    // ties the radius to this panel's density and halves it on a 3x screen.
    val radius = if (blurSupported) {
        if (side.value > 0f) {
            (BackdropBlur.value * px / side.value).roundToInt().coerceAtLeast(1)
        } else {
            1
        }
    } else {
        0
    }
    val bitmap by produceState<ImageBitmap?>(null, url, px, radius) {
        value = try {
            val loaded =
                ArtworkImages.load(context, url, px, px, ArtworkAccess.current())?.asImageBitmap()
            if (loaded != null && radius > 0) {
                withContext(Dispatchers.Default) { blurredBackdrop(loaded, radius) }
            } else {
                loaded
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    return bitmap
}

/**
 * The artwork's row-by-row brightness for the words' shade, or null while there is no artwork to
 * read: the drawn cover downscaled once per track, off the main thread. Local drawables take the
 * same road, so the shade adapts to bundled art as it does to a download.
 */
@Composable
private fun rememberBackdropRows(bitmap: ImageBitmap?, artRes: Int): FloatArray? {
    val context = LocalContext.current.applicationContext
    var rows by remember(bitmap, artRes) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(bitmap, artRes) {
        rows = withContext(Dispatchers.Default) {
            when {
                bitmap != null -> rowChannels(
                    Bitmap.createScaledBitmap(
                        bitmap.asAndroidBitmap(),
                        LUMINANCE_COLUMNS,
                        LUMINANCE_ROWS,
                        true
                    )
                )

                artRes != 0 -> {
                    val drawable = context.getDrawable(artRes) ?: return@withContext null
                    val scaled = Bitmap.createBitmap(
                        LUMINANCE_COLUMNS,
                        LUMINANCE_ROWS,
                        Bitmap.Config.ARGB_8888
                    )
                    val bounds = android.graphics.Rect(0, 0, LUMINANCE_COLUMNS, LUMINANCE_ROWS)
                    drawable.setBounds(bounds)
                    drawable.draw(android.graphics.Canvas(scaled))
                    rowChannels(scaled)
                }

                else -> null
            }
        }
    }
    return rows
}

/**
 * The song screen's body over [ArtworkBackdrop]: a poster block of title and artist in the upper
 * half, then the seek bar and the transport pinned above the action bar. The album rides in the
 * seek row's middle slot, between the two times, so it costs the screen no row of its own.
 * The weighted spacers keep the title optically centred without hard-coding a height for the
 * 480 x 640 panel.
 */
@Composable
internal fun BackdroppedNowPlayingBody(
    playback: PlaybackUiState,
    current: Track,
    playbackPositionMs: StateFlow<Long>,
    padding: PaddingValues,
    playPauseFocus: FocusRequester? = null,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onAlbum: () -> Unit,
    onArtist: () -> Unit,
    onTextBlock: (Rect) -> Unit = {}
) {
    val colors = SidekitTheme.colors
    val typography = SidekitTheme.typography
    val artistAction = onArtist.takeIf { current.artistId.mediaIdOrNull() != null }
    // A track without an album id has no row to show, and an empty middle slot would still cost
    // the seek row its taller band, so the slot follows the row.
    val albumId = current.albumId.takeIf { it.isNotBlank() }
    Column(
        Modifier.fillMaxSize().padding(padding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(1f))
        // The typesetter reports where the words land: the shade on the backdrop is measured from
        // this block instead of guessed from a fraction of the panel.
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .onGloballyPositioned { onTextBlock(it.boundsInRoot()) },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SidekitText(
                current.title,
                Modifier.fillMaxWidth(),
                style = typography.title,
                color = colors.light,
                maxLines = 3,
                textAlign = TextAlign.Center
            )
            if (current.creator.isNotBlank()) {
                // The link wraps the words, not the text block: the ring then hugs the line
                // instead of drawing a full-width stadium across the backdrop. The padding sits
                // inside the clickable so the ring keeps its distance from the glyphs.
                SidekitText(
                    current.creator,
                    Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = rememberShapeIndication(RoundedCornerShape(CompactCorner)),
                            enabled = artistAction != null,
                            onClickLabel = LocalContext.current.resources.getString(
                                R.string.a11y_open_artist
                            ),
                            role = Role.Button,
                            onClick = { artistAction?.invoke() }
                        )
                        .padding(horizontal = 12.dp),
                    style = typography.body,
                    color = colors.light.copy(alpha = 0.82f)
                )
            }
        }
        Spacer(Modifier.weight(0.7f))
        NowPlayingSeek(
            playbackPositionMs,
            current.durationMs,
            onSeek,
            buffering = playback.transport == Transport.Buffering,
            // A chaptered item spends the slot on its chapter number — the album row would be the
            // destination of a book's "album", which is noise next to the number that matters.
            middle = current.chapters.takeIf { it.isNotEmpty() }?.let { chapters ->
                { ChapterIndicator(chapters, playbackPositionMs, color = colors.light) }
            } ?: albumId?.let { id -> { AlbumRow(id, onAlbum) } }
        )
        Spacer(Modifier.height(6.dp))
        SongTransportRow(
            playback,
            onPlayPause = onPlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            onShuffle = onShuffle,
            onRepeat = onRepeat,
            playPauseFocus = playPauseFocus
        )
    }
}

/**
 * The album, as a row: this layout spent the cover on the background, so the album has no tile to be
 * tapped and the backdrop is deliberately not a focus target. This is the one control the screen
 * would otherwise lose with the cover, so it is a 48 dp row with a glyph and a word rather than a
 * hidden gesture. It sits in the seek row's middle slot, between the two times, where the sleep
 * timer once was: the row already carries a band tall enough for a touch target.
 *
 * The label names the kind, not the album: a track carries its album's id but not its name, so the
 * word can only promise the destination. The press is announced as "Open album" like the cover tap.
 * It is painted in full light, not the muted `surfaceA6` other secondary labels use: it is the only
 * control on a blurred artwork, and a grey word there disappeared into a dark cover.
 */
@Composable
private fun AlbumRow(albumId: String, onOpenAlbum: () -> Unit) {
    if (albumId.isBlank()) return
    val colors = SidekitTheme.colors
    val resources = LocalContext.current.resources
    val shape = RoundedCornerShape(CompactCorner)
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = rememberShapeIndication(shape),
                onClickLabel = resources.getString(R.string.a11y_open_album),
                role = Role.Button,
                onClick = onOpenAlbum
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SidekitIconImage(SidekitIcon.Album, size = 24.dp, tint = colors.light)
        SidekitText(
            resources.getString(R.string.category_album),
            style = SidekitTheme.typography.small,
            color = colors.light
        )
    }
}
