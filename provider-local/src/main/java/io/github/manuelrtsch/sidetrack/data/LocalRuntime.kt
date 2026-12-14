package io.github.manuelrtsch.sidetrack.data

import android.content.Context
import android.os.Build
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.auth.LocalAuth
import io.github.manuelrtsch.sidetrack.auth.LocalServiceId
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import java.io.File

/**
 * The music already on the device, as a signed-in service.
 *
 * Catalog and writer are [LocalCatalog]; the rest is the shared [Media3ServiceRuntime], so local
 * playback gets the same media session, notification, audio focus, queue, history and resume point
 * as every other Media3-backed service. Nothing here talks to a network: [isOnline] is true because
 * a file needs none, and the queue/history/resume files are the provider's own, so a device library
 * does not mix with the last server account.
 */
class LocalRuntime(
    context: Context,
    val auth: LocalAuth = LocalAuth(context.applicationContext),
    files: LocalPlaylistFiles = defaultPlaylistFiles(context.applicationContext),
    source: () -> LocalLibrarySource = { MediaStoreLibrarySource(context.applicationContext) }
) : Media3ServiceRuntime(
    context = context,
    service = LocalServiceId,
    capabilities = ServiceCapabilities.Device,
    auth = auth,
    stores = StoreNames.forService(LocalServiceId.value)
) {
    /** Every item is a file on this phone, so an unreachable network changes nothing. */
    override val isOnline: Boolean get() = true

    override val catalog: MediaCatalog = LocalCatalog(
        source = source,
        files = files,
        favorites = FileLocalFavorites(File(appContext.filesDir, LIKED_FILE))
    )

    private val replayGain = LocalReplayGainReader(appContext)

    /**
     * The file's own loudness tag, read just before the source is prepared. The track pair is
     * preferred: Sidetrack's queue mixes albums, so an album gain would make one track in a shuffle
     * quieter than its neighbours. A file with only an album gain still gets that value.
     */
    override suspend fun playbackGain(item: MediaItem, source: PlaybackSource): Float? =
        replayGain.read(source.uri)?.gainDb()

    private companion object {
        const val LIKED_FILE = "sidetrack-device-liked.txt"
    }
}

/**
 * Playlist files, where this platform lets an app keep them.
 *
 * Android 10 made MediaStore the only way into the shared music folder; below that the folder is
 * addressed by path and the write needs the storage grant the device library already asks for.
 */
internal fun defaultPlaylistFiles(context: Context): LocalPlaylistFiles =
    if (Build.VERSION.SDK_INT >=
        Build.VERSION_CODES.Q
    ) {
        MediaStorePlaylistFiles(context)
    } else {
        FilePlaylistFiles()
    }

/**
 * The device library as a registered service.
 *
 * Sign-in is a permission grant ([SignInKind.Device]), so the sign-in screen has no fields to
 * render. Identity and label come from the auth object and the core constant, so the picker and the
 * running session cannot disagree about what the user selected.
 */
class LocalProvider(private val session: LocalRuntime) : MusicServiceProvider {
    override val id: ServiceId = LocalServiceId
    override val displayName: String = LocalAuth.DISPLAY_NAME
    override val capabilities: ServiceCapabilities = ServiceCapabilities.Device
    override val signInKind: SignInKind = SignInKind.Device

    override fun createAuth(): ServiceAuth = session.auth
}
