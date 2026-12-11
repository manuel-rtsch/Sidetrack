package io.github.manuelrtsch.sidetrack.playback

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow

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
internal class NowPlayingBackdropSetting internal constructor(private val settings: SidetrackLocalSettings) {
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

/** How much the cover is softened behind the controls. Enough to read type over it, not a glass. */
private val BackdropBlur = 11.dp

/** API level where [Modifier.blur] is supported (Android 12 / API 31). */
private val BlurApiLevel = 31

/**
 * Base scrim applied on all Android versions to ensure text readability over bright artwork.
 * Stronger than the original scrim to work without blur on older versions.
 */
private val BaseScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.25f),
    0.4f to Color.Black.copy(alpha = 0.45f),
    1f to Color.Black.copy(alpha = 0.65f)
)

/** How far above the title the shade starts, and how far below the artist it has faded out again. */
private val TextShadeFadeIn = 80.dp
private val TextShadeFadeOut = 96.dp

/**
 * The top fade's reach before the title block has been measured: a fraction of the panel, clamped
 * so it never swallows the middle nor leaves the edge as a sliver.
 */
private val TopScrimFallbackFraction = 0.3f
private val TopScrimMinHeight = 120.dp
private val TopScrimMaxFraction = 0.45f

/** The shade's colour where it is strongest: over the words, not across the whole panel. */
private val TextShadeColor = Color.Black.copy(alpha = 0.24f)

/**
 * Eased trapezoid: flat between [rise] and [fall], easing to nothing at both ends. A two-stop ramp
 * still has a visible corner where it meets the flat part; this has none.
 */
private fun trapezoid(rise: Float, fall: Float, color: Color): Brush {
    val steps = 24
    val stops = (0..steps).map { index ->
        val t = index / steps.toFloat()
        val weight = when {
            t < rise -> smoothstep(t / rise)
            t > fall -> smoothstep((1f - t) / (1f - fall))
            else -> 1f
        }
        t to color.copy(alpha = color.alpha * weight)
    }
    return Brush.verticalGradient(*stops.toTypedArray())
}

private fun smoothstep(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * [color] at the edge, eased to nothing: the mirror of a ramp up to solid, with the same
 * smoothstep easing at both ends so the fade shows no corner where it stops.
 */
private fun edgeFade(color: Color): Brush {
    val steps = 24
    val stops = (0..steps).map { index ->
        val t = index / steps.toFloat()
        t to color.copy(alpha = color.alpha * (1f - smoothstep(t)))
    }
    return Brush.verticalGradient(*stops.toTypedArray())
}

/**
 * The fade from the top edge down, mirroring [ChromeScrim]: bright artwork used to be framed only
 * at the bottom, which left the panel's top row — the brightest band of a cover crop — as the
 * brightest thing on the screen. Solid black at the edge, eased to nothing where the title's shade
 * begins ([TextShadeFadeIn] above the words), so the two scrims merge into one darkening from the
 * edge down to the text instead of two fades with a bright gap between. Before the first
 * measurement the fade covers a fixed fraction of the panel.
 */
@Composable
private fun BoxScope.TopScrim(maxHeight: Dp, textBlock: Rect?, backdropTop: Float?) {
    val density = LocalDensity.current
    val measured = if (textBlock != null && backdropTop != null) {
        with(density) { (textBlock.top - backdropTop - TextShadeFadeIn.toPx()).toDp() }
    } else {
        null
    }
    val height = (measured ?: maxHeight * TopScrimFallbackFraction)
        .coerceIn(TopScrimMinHeight, maxHeight * TopScrimMaxFraction)
    if (height <= 0.dp) return
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(height)
            .background(edgeFade(Color.Black))
    )
}

/**
 * The shade behind the title and artist, placed on the block those two lines actually occupy rather
 * than on a fraction of the panel: the body's spacers above and below the type are weights, so where
 * the words land depends on how many lines the title takes. [block] is the measured text area in
 * root coordinates, [backdropTop] this layer's own root origin, so the band follows the type as it
 * reflows and fades out below the artist instead of running down to the transport.
 *
 * The band is full-bleed, so its sides are the panel's own edges and only the top and bottom need a
 * ramp; both are eased, so there is no corner where the fade meets the flat part.
 */
@Composable
private fun BoxScope.TextShade(block: Rect?, backdropTop: Float?) {
    if (block == null || backdropTop == null) return
    val density = LocalDensity.current
    val blockTop = with(density) { (block.top - backdropTop).toDp() }
    val blockHeight = with(density) { block.height.toDp() }
    val top = blockTop - TextShadeFadeIn
    val height = blockHeight + TextShadeFadeIn + TextShadeFadeOut
    if (height <= 0.dp) return
    val rise = (TextShadeFadeIn / height).coerceIn(0f, 1f)
    val fall = (1f - TextShadeFadeOut / height).coerceIn(0f, 1f)
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .offset(y = top)
            .height(height)
            .background(trapezoid(rise, fall, TextShadeColor))
    )
}

/**
 * The fade from the bottom chrome up: solid black behind the action bar, reaching transparent at
 * the transport row's top edge. Anchored to the real chrome, not a fraction of the screen, so the
 * bar has no seam and the artwork never meets it directly.
 */
@Composable
private fun BoxScope.ChromeScrim(maxHeight: Dp, spacing: SidekitSpacing) {
    val actionBarTop = maxHeight - spacing.pagePadding - LocalActionBarHeight.current
    val transportTop = actionBarTop - spacing.pageGap - spacing.itemHeight
    val scrimHeight = maxHeight - transportTop
    if (scrimHeight <= 0.dp) return
    val blackAt = ((actionBarTop - transportTop) / scrimHeight).coerceIn(0f, 1f)
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(scrimHeight)
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    blackAt to Color.Black,
                    1f to Color.Black
                )
            )
    )
}

/**
 * The cover, scaled to cover the panel's width (cropped at the long axis, never letterboxed).
 * On Android 12+ it's blurred; on older versions a stronger base scrim ensures readability.
 * The top edge and the bottom chrome each fade the artwork down, and a shade measured to the title
 * and artist adds contrast for them on all versions.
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
        // Artwork image (blurred on API 31+)
        BackdropImage(item.artRes, item.artUrl, side, Modifier.align(Alignment.TopCenter))
        // Base scrim for all versions — stronger on older Android where blur is unavailable
        Box(Modifier.matchParentSize().background(BaseScrim))
        // The top edge fades down to meet the title's shade; the chrome's fade rises to meet it.
        TopScrim(maxHeight, textBlock, backdropTop)
        // The contrast band follows the words the body measured.
        TextShade(textBlock, backdropTop)
        // The chrome's own fade, back where it was: the action bar sits on solid black.
        ChromeScrim(maxHeight, spacing)
        // Tap handling
        val open by rememberUpdatedState(onOpenAlbum)
        Box(
            Modifier
                .matchParentSize()
                .then(
                    if (onOpenAlbum == null) {
                        Modifier
                    } else {
                        val openAlbumLabel = LocalContext.current.resources.getString(R.string.a11y_open_album)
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
private fun BackdropImage(artRes: Int, artUrl: String?, side: Dp, modifier: Modifier = Modifier) {
    val remoteUrl = artUrl.mediaTextOrNull()
    val blurSupported = Build.VERSION.SDK_INT >= BlurApiLevel
    Box(modifier.size(side)) {
        when {
            remoteUrl != null -> RemoteBackdrop(remoteUrl, side, blurSupported)

            artRes != 0 -> Image(
                painterResource(artRes),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().then(if (blurSupported) Modifier.blur(BackdropBlur) else Modifier),
                contentScale = ContentScale.Crop
            )
        }
    }
}

@Composable
private fun RemoteBackdrop(url: String, side: Dp, blurSupported: Boolean) {
    val context = LocalContext.current.applicationContext
    // With blur (API 31+) the detail is destroyed anyway, so ask for the square the media session
    // already fetched: one download, decode and disk entry serve the notification, the lock screen
    // and this backdrop. Without blur the cover is drawn sharply, so it needs the panel's own size
    // and is the one case where the two requests diverge.
    val px = if (blurSupported) {
        ARTWORK_CACHE_PX
    } else {
        with(LocalDensity.current) { side.roundToPx() }.coerceIn(96, ARTWORK_CACHE_PX * 4)
    }
    val bitmap by produceState<ImageBitmap?>(null, url, px) {
        value = try {
            ArtworkImages.load(context, url, px, px, ArtworkAccess.current())?.asImageBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    bitmap?.let { image ->
        key(image) {
            Image(
                image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().then(if (blurSupported) Modifier.blur(BackdropBlur) else Modifier),
                contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.Medium
            )
        }
    }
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
                SidekitText(
                    current.creator,
                    Modifier.fillMaxWidth().clickable(
                        enabled = artistAction != null,
                        onClickLabel = LocalContext.current.resources.getString(R.string.a11y_open_artist),
                        role = Role.Button,
                        onClick = { artistAction?.invoke() }
                    ),
                    style = typography.body,
                    color = colors.light.copy(alpha = 0.82f),
                    textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.weight(0.7f))
        NowPlayingSeek(
            playbackPositionMs,
            current.durationMs,
            onSeek,
            buffering = playback.transport == Transport.Buffering,
            middle = albumId?.let { id -> { AlbumRow(id, onAlbum) } }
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
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(SidekitTheme.shapes.control)
            .clickable(onClickLabel = resources.getString(R.string.a11y_open_album), role = Role.Button, onClick = onOpenAlbum)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SidekitIconImage(SidekitIcon.Album, size = 24.dp, tint = colors.light)
        SidekitText(resources.getString(R.string.category_album), style = SidekitTheme.typography.small, color = colors.light)
    }
}
