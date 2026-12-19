package io.github.manuelrtsch.sidetrack.data

import io.github.manuelrtsch.sidetrack.Chapter
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.PlaylistDto
import org.jellyfin.sdk.model.api.SearchHint
import org.jellyfin.sdk.model.api.SearchHintResult

internal fun Long.toTicks(): Long = this * 10_000L

internal fun Long.ticksToMs(): Long = this / 10_000L

internal fun BaseItemDtoQueryResult.toPage(): JellyfinPage = JellyfinPage(
    items = items.map { it.toItem() },
    total = totalRecordCount,
    startIndex = startIndex
)

internal fun PlaylistDto.toPlaylist(item: JellyfinItem, userId: UUID?): JellyfinPlaylist {
    val ownShare = userId?.let { id -> shares.firstOrNull { it.userId == id } }
    return JellyfinPlaylist(
        item = item,
        itemIds = itemIds.map { it.toString() },
        editable = openAccess || ownShare?.canEdit == true,
        ownerId = shares.firstOrNull()?.userId?.toString()
    )
}

internal fun SearchHintResult.toSearchResult(): JellyfinSearchResult = JellyfinSearchResult(
    hints = searchHints.map { it.toHint() },
    total = totalRecordCount
)

internal fun BaseItemDto.toItem(): JellyfinItem {
    // A track has no picture of its own: `/Items/{trackId}/Images/Primary` answers 404, and the
    // server states the album's artwork beside the album id instead ("AlbumPrimaryImageTag",
    // measured on 12.4). Without this the track row, the queue and the notification keep the
    // album placeholder while the album page above them shows the very same cover.
    val ownTag = imageTags?.get(ImageType.PRIMARY)
    val albumTag = albumPrimaryImageTag.takeIf { ownTag == null && type == BaseItemKind.AUDIO }
    return JellyfinItem(
        id = id.toString(),
        name = name.orEmpty(),
        kind = type.toKind(),
        albumId = albumId?.toString(),
        album = album,
        albumArtist = albumArtist,
        artists = artists.orEmpty(),
        albumArtistId = albumArtists?.firstOrNull()?.id?.toString(),
        artistIds = artistItems.orEmpty().map { it.id.toString() },
        runTimeTicks = runTimeTicks,
        productionYear = productionYear,
        childCount = childCount,
        recursiveItemCount = recursiveItemCount,
        imageTag = ownTag ?: albumTag,
        imageItemId = albumTag?.let { albumId?.toString() },
        isFavorite = userData?.isFavorite,
        playbackPositionTicks = userData?.playbackPositionTicks,
        playlistItemId = playlistItemId,
        chapters = chapters.toChapters()
    )
}

/**
 * The server's `Chapters` in start order. A chapter without a name keeps no title: the server's
 * own names for untitled chapters are not copy Sidetrack shows, and nothing in the app reads the
 * title yet — Previous/Next only ever read the starts.
 */
internal fun List<ChapterInfo>?.toChapters(): List<Chapter> = this.orEmpty()
    .filter { it.startPositionTicks >= 0L }
    .sortedBy { it.startPositionTicks }
    .map {
        Chapter(startMs = it.startPositionTicks.ticksToMs(), title = it.name?.trim().orEmpty())
    }

internal fun SearchHint.toHint(): JellyfinSearchHint = JellyfinSearchHint(
    itemId = id.toString(),
    name = name,
    kind = type.toKind(),
    albumId = albumId?.toString(),
    album = album,
    albumArtist = albumArtist,
    artists = artists,
    runTimeTicks = runTimeTicks,
    productionYear = productionYear,
    // A hint names the tag under `ThumbImageTag` when it points at another item's picture.
    imageTag = primaryImageTag ?: thumbImageTag,
    imageItemId = thumbImageItemId
)

internal fun BaseItemKind.toKind(): JellyfinKind = when (this) {
    BaseItemKind.AUDIO -> JellyfinKind.Audio

    // A single-file audiobook is a track: it plays, resumes and gets liked like one. Jellyfin's
    // chapter children never arrive here — the server stores none for these files.
    BaseItemKind.AUDIO_BOOK -> JellyfinKind.Audio

    BaseItemKind.MUSIC_ALBUM -> JellyfinKind.Album

    BaseItemKind.MUSIC_ARTIST -> JellyfinKind.Artist

    BaseItemKind.PLAYLIST -> JellyfinKind.Playlist

    else -> JellyfinKind.Other
}
