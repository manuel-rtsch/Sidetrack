package io.github.manuelrtsch.sidetrack.core

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitTile
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.sdk.media.RemoteArtworkImage
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.data.ArtworkAccess
import io.github.manuelrtsch.sidetrack.data.ArtworkImages
import io.github.manuelrtsch.sidetrack.mediaTextOrNull
import io.github.manuelrtsch.sidetrack.ui.rememberShapeIndication
import kotlinx.coroutines.CancellationException

/** Square artwork: remote when the catalog has a URL, otherwise a local fixture or icon. */
@Composable
fun Cover(
    @DrawableRes artRes: Int,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = SidekitTheme.shapes.control,
    bordered: Boolean = false,
    contentDescription: String? = null,
    artUrl: String? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    // When the caller already knows the square's size, request exactly that bitmap instead of
    // letting RemoteArtworkImage measure itself with a BoxWithConstraints subcomposition. Long
    // lists pay that subcomposition once per row, so the list rows pass their fixed size.
    // Square only: the bitmap is fetched at this width and height, so a box of another shape
    // would crop or scale it against the wrong aspect. A caller drawing a wider or taller box
    // passes null and lets the loader measure the box itself.
    requestSquare: Dp? = null
) {
    val colors = SidekitTheme.colors
    val remoteUrl = artUrl.mediaTextOrNull()
    val interactionSource = remember { MutableInteractionSource() }
    val indication = rememberShapeIndication(shape)
    Box(
        modifier
            .clip(shape)
            .background(colors.surfaceA2)
            .then(if (bordered) Modifier.border(1.dp, colors.light, shape) else Modifier)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = indication,
                        onClickLabel = onClickLabel,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
    ) {
        when {
            // Device artwork is a MediaProvider read, not a download: the album-art endpoint is
            // a content:// URI that the network loader cannot open. It goes through the same
            // [ArtworkImages] entry point as the backdrop, notification and artwork screen, which
            // falls back to decoding the art stream when the OEM's thumbnail provider refuses.
            remoteUrl != null && ArtworkImages.isContentUri(
                remoteUrl
            ) -> Box(Modifier.fillMaxSize()) {
                SidekitIconImage(
                    SidekitIcon.Album,
                    Modifier.align(Alignment.Center),
                    contentDescription = null
                )
                if (requestSquare != null) {
                    DeviceArtwork(
                        remoteUrl,
                        requestSquare,
                        requestSquare,
                        contentDescription,
                        Modifier.fillMaxSize()
                    )
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        DeviceArtwork(
                            remoteUrl,
                            maxWidth,
                            maxHeight,
                            contentDescription,
                            Modifier.fillMaxSize()
                        )
                    }
                }
            }

            remoteUrl != null && requestSquare != null -> RemoteArtworkImage(
                remoteUrl,
                width = requestSquare,
                height = requestSquare,
                modifier = Modifier.fillMaxSize(),
                placeholder = SidekitIcon.Album,
                contentDescription = contentDescription,
                // The signed-in service's artwork auth, when it needs one. Empty for Spotify and
                // Navidrome, whose URLs already carry their credentials.
                headers = ArtworkAccess.current()
            )

            remoteUrl != null -> RemoteArtworkImage(
                remoteUrl,
                Modifier.fillMaxSize(),
                placeholder = SidekitIcon.Album,
                contentDescription = contentDescription,
                headers = ArtworkAccess.current()
            )

            artRes != 0 -> Image(
                painter = painterResource(artRes),
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

            else -> SidekitIconImage(
                SidekitIcon.Album,
                Modifier.align(Alignment.Center),
                contentDescription = contentDescription
            )
        }
    }
}

/**
 * A cover the device already holds, decoded through [ArtworkImages] and drawn at [width] x [height].
 *
 * The icon underneath stays visible until the bitmap arrives, then the image covers it. Unlike
 * Sidekit's `Thumbnail` this path retries with `openInputStream` when `loadThumbnail` returns
 * nothing, which the album-art endpoint does on some devices; the backdrop needed that fallback
 * before lists and Now Playing could use it.
 */
@Composable
private fun DeviceArtwork(
    url: String,
    width: Dp,
    height: Dp,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    val w = with(density) { width.roundToPx() }
    val h = with(density) { height.roundToPx() }
    val image by produceState<ImageBitmap?>(null, url, w, h) {
        if (w <= 0 || h <= 0) return@produceState
        value = try {
            ArtworkImages.load(context, url, w, h)?.asImageBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    image?.let {
        Image(
            it,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    }
}

@Composable
fun QueueTile(onClick: () -> Unit, modifier: Modifier = Modifier) {
    // The one container that wears the accent: this square is one of Home's three anchors, not a
    // state, and beside the accent Library/Search bar it is a way in rather than a saved thing.
    // Green would read as a checked box, and the idle surface would disappear next to the
    // now-playing tile.
    SidekitTile(
        modifier,
        color = TileTone.Accent.colour(SidekitTheme.colors),
        onClick = onClick,
        onClickLabel = LocalContext.current.resources.getString(R.string.option_open_queue)
    ) {
        SidekitIconImage(
            SidekitIcon.QueueMusic,
            size = SidekitTheme.spacing.tileIconSize,
            contentDescription = LocalContext.current.resources.getString(R.string.queue_title)
        )
    }
}

@Composable
fun ArtworkTile(
    @DrawableRes artRes: Int,
    label: String,
    modifier: Modifier = Modifier,
    artUrl: String? = null,
    onClick: (() -> Unit)? = null
) {
    SidekitTile(
        modifier,
        onClick = onClick,
        onClickLabel =
            if (onClick != null) {
                LocalContext.current.resources.getString(R.string.a11y_view_artwork)
            } else {
                null
            }
    ) {
        Cover(
            artRes,
            Modifier.fillMaxSize(),
            shape = SidekitTheme.shapes.item,
            contentDescription = label,
            artUrl = artUrl
        )
    }
}
