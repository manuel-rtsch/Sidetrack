package io.github.manuelrtsch.sidetrack

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitTile
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.sdk.media.RemoteArtworkImage
import hrln.interactive.sidekit.sdk.media.Thumbnail
import io.github.manuelrtsch.sidetrack.data.ArtworkAccess
import io.github.manuelrtsch.sidetrack.data.ArtworkImages

/**
 * Artwork shown beside text in a media row. 80 dp on a 100 dp row leaves a 10 dp margin on every
 * side (see [rememberMediaRowMetrics]) and still gives the cover more presence than the two-line
 * text block next to it. The 104 dp tile band on Home has its own copy at the same size; see
 * `NowPlayingTile`.
 */
internal val ListArtworkSize = 80.dp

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
    requestSize: Dp? = null
) {
    val colors = SidekitTheme.colors
    val remoteUrl = artUrl.mediaTextOrNull()
    Box(
        modifier
            .clip(shape)
            .background(colors.surfaceA2)
            .then(if (bordered) Modifier.border(1.dp, colors.light, shape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, onClick = onClick) else Modifier)
    ) {
        when {
            // Device artwork is a MediaProvider thumbnail, not a download: the album-art endpoint
            // is a content:// URI that the network loader cannot open.
            remoteUrl != null && ArtworkImages.isContentUri(remoteUrl) -> Box(Modifier.fillMaxSize()) {
                SidekitIconImage(
                    SidekitIcon.Album,
                    Modifier.align(Alignment.Center),
                    contentDescription = null
                )
                if (requestSize != null) {
                    Thumbnail(Uri.parse(remoteUrl), requestSize, requestSize, Modifier.fillMaxSize())
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        Thumbnail(Uri.parse(remoteUrl), maxWidth, maxHeight, Modifier.fillMaxSize())
                    }
                }
            }

            remoteUrl != null && requestSize != null -> RemoteArtworkImage(
                remoteUrl,
                width = requestSize,
                height = requestSize,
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

@Composable
fun QueueTile(onClick: () -> Unit, modifier: Modifier = Modifier) {
    SidekitTile(
        modifier,
        color = SidekitTheme.colors.successA1,
        onClick = onClick,
        onClickLabel = "Open queue"
    ) {
        SidekitIconImage(
            SidekitIcon.QueueMusic,
            size = SidekitTheme.spacing.tileIconSize,
            contentDescription = "Queue"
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
    SidekitTile(modifier, onClick = onClick, onClickLabel = if (onClick != null) "View artwork" else null) {
        Cover(artRes, Modifier.fillMaxSize(), shape = SidekitTheme.shapes.item, contentDescription = label, artUrl = artUrl)
    }
}
