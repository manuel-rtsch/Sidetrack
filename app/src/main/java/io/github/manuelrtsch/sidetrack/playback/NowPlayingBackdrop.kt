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
 * The scrim's darkness at the anchors of the panel wash, top to bottom: solid black at both edges,
 * a slightly darker band of artwork near the top, the lightest band between the words and the
 * transport, and its darkest across the title and artist. The values are the wash's shape, not
 * layers to stack: one gradient is painted, so nothing superposes on anything else.
 */
private val EdgeAlpha = 1f
private val TopBandAlpha = 0.22f
private val ClearAlpha = 0.15f
private val TextAlpha = 0.5f

/** How far above the title the shade starts, and how far below the artist it has faded out again. */
private val TextShadeFadeIn = 80.dp
private val TextShadeFadeOut = 96.dp

/** Where the top edge's black has eased into the top band: a short ramp, not a wash down the panel. */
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

/**
 * The one scrim over the whole panel: solid black behind the action bar, up through the lightest
 * band of artwork, darkest across the words, and back through a slightly brighter band into solid
 * black at the top edge. One gradient rather than a base plus a shade plus two edge fades, because
 * stacked fades superpose — every transition was the sum of two or three ramps, and on bright
 * artwork the pile-ups read as bands rather than as one darkening.
 *
 * The darkness follows the things it serves: the chrome's real geometry anchors the bottom (so the
 * action bar has no seam and the artwork never meets it directly), and the title and artist are
 * measured where the body placed them — the body's spacers are weights, so where the words land
 * depends on how many lines the title takes. Before the first measurement the words' band falls
 * back to fixed fractions of the panel; the frame after corrects it.
 */
@Composable
private fun BoxScope.PanelScrim(maxHeight: Dp, spacing: SidekitSpacing, textBlock: Rect?, backdropTop: Float?) {
    val density = LocalDensity.current
    val actionBarTop = maxHeight - spacing.pagePadding - LocalActionBarHeight.current
    val transportTop = actionBarTop - spacing.pageGap - spacing.itemHeight
    val (textTop, textBottom) = if (textBlock != null && backdropTop != null) {
        with(density) {
            (textBlock.top - backdropTop).toDp() to (textBlock.bottom - backdropTop).toDp()
        }
    } else {
        maxHeight * TextFallbackTop to maxHeight * TextFallbackBottom
    }
    // Sorted so a low title or a tall panel compresses the segments instead of inverting them.
    val anchors = listOf(
        0.dp to EdgeAlpha,
        (maxHeight * TopBandReach) to TopBandAlpha,
        (textTop - TextShadeFadeIn) to TopBandAlpha,
        textTop to TextAlpha,
        textBottom to TextAlpha,
        (textBottom + TextShadeFadeOut) to ClearAlpha,
        transportTop to ClearAlpha,
        actionBarTop to EdgeAlpha,
        maxHeight to EdgeAlpha
    ).map { (y, alpha) -> (y / maxHeight).coerceIn(0f, 1f) to alpha }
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
        // Artwork image (blurred on API 31+)
        BackdropImage(item.artRes, item.artUrl, side, Modifier.align(Alignment.TopCenter))
        // The one wash over the artwork: black at both edges, clear across the middle, dark at the words.
        PanelScrim(maxHeight, spacing, textBlock, backdropTop)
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
