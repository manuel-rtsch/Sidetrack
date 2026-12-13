package io.github.manuelrtsch.sidetrack.data

import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.playback.PlaybackController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Everything the UI needs from one signed-in music service.
 *
 * A runtime owns the service's catalog, writer, queue, history, settings and playback controller.
 * [AppSession] keeps one runtime per installed service and exposes the active one, so the UI never
 * reaches into a provider-specific session. Each provider supplies one runtime; the UI only sees
 * this contract.
 *
 * The core is deliberately small. Provider-specific abilities live in the optional interfaces
 * below, so a service that has no native player, no quality settings or no cache does not have to
 * pretend it does.
 */
interface ServiceRuntime {
    val service: ServiceId
    val capabilities: ServiceCapabilities

    val catalog: MediaCatalog
    val writer: MediaLibraryWriter?

    val queue: QueueRepository
    val history: HistoryRepository
    val settings: StateFlow<PlaybackSettings>
    val playback: PlaybackController

    val signedIn: StateFlow<Boolean>
    val network: NetworkMonitor?
    val isOnline: Boolean

    /**
     * True when this runtime's player reports its own lifecycle events (loading, playing, paused,
     * ended, errors). The ticker polls those runtimes instead of advancing a simulated clock, so
     * the bar, the media session and the end-of-track advance follow the real player rather than
     * a stopwatch. Fixtures and remote-control sessions leave it false.
     */
    val drivesPlaybackEvents: Boolean get() = false

    val resumePoint: ResumePoint?
    val episodeProgress: EpisodeProgressRepository
    val episodeMeta: EpisodeMetaRepository

    suspend fun signIn(input: AuthInput)
    fun signOut()

    /** Resolves the item's playback source and starts it. */
    suspend fun play(item: MediaItem, positionMs: Long = 0L, gapless: Boolean = false)
    suspend fun resume(): Boolean
    suspend fun seek(positionMs: Long)
    fun pause()
    fun togglePlayback()
    fun stopPlayback()
    fun haltPlayback()

    fun setAutoplay(enabled: Boolean)
    fun clearCaches()
}

/**
 * A runtime whose session may or may not carry an account on top of a working anonymous one.
 *
 * For most services "signed in" and "has an account" are the same fact: the token *is* the account.
 * A service that answers a visitor — search, playback and radio with no account at all — reports
 * them separately, because the account can be added later (or expire) without the session ending.
 * The UI keeps the two apart for the same reason: an anonymous session is not a broken one, so the
 * Settings row says "No account" beside a live app rather than sending the user back to the picker.
 */
interface LinkableAccountRuntime {
    /** True when the current session carries the service's own account. */
    val accountLinked: StateFlow<Boolean>

    /**
     * What connecting an account after the fact shows. The same [SignInKind] the picker offered is
     * the answer; null means this service cannot add one to a live session.
     */
    val linkAccountKind: SignInKind?
}

/**
 * A runtime whose player connection can die without the session admitting it.
 *
 * An access point that stopped answering still looks connected until librespot gives up on it,
 * which it does long after the first track failed: the player answers a load on the dead
 * connection with the same `Unavailable` it answers a removed track with. A reload therefore has
 * to rebuild the connection first, or it is refused for the same reason it was asked for.
 */
interface ReconnectablePlaybackRuntime {
    /** Rebuilds the player connection. The next play starts on a live one. */
    suspend fun reconnectPlayback()
}

/**
 * A session whose service will not stream audio for this account's plan.
 *
 * Spotify reports it per track: a free account is refused every load, and the refusal is
 * indistinguishable from a track that was taken down. The owner needs the difference to stop the
 * queue with a reason rather than skip through it.
 */
interface PlaybackEntitlementRuntime {
    /**
     * False only when the service has *confirmed* the account cannot play audio. Unknown answers
     * true, so a plan that was never read cannot stop playback that works.
     */
    val playbackEntitled: Boolean
}

/** A runtime backed by a native player that can report its own availability and halt state. */
interface NativePlaybackRuntime {
    val nativeAvailable: Boolean
    val halting: Boolean
    fun notePlayRequest(id: Long, uri: String?)
    fun consumeHaltStop(uri: String?, playRequestId: Long): Boolean
}

/**
 * A runtime whose session is reached at a server address.
 *
 * The address is not a secret, so the sign-in form may show it after sign-out. The credentials that
 * authenticate against it stay inside the provider.
 */
interface ServerAddressRuntime {
    val serverAddress: String?
}

/** A runtime that exposes audio-quality and DSP preferences. */
interface QualitySettingsRuntime {
    fun setAudioQuality(quality: AudioQuality)
    fun setNormalization(enabled: Boolean)
    fun setGapless(enabled: Boolean)
}

/**
 * A runtime with a local audio cache.
 *
 * Both calls walk a directory tree of thousands of files, so they are `suspend` and the
 * implementation dispatches to `Dispatchers.IO`. The UI must never wait on them synchronously.
 */
interface CacheRuntime {
    suspend fun cacheSizeBytes(): Long
    suspend fun clearAudioCache()
}

// The UI asks the runtime these questions without caring which optional interface it implements.
// A service that does not implement one gets the neutral answer instead of a no-op override.

val ServiceRuntime.nativeAvailable: Boolean
    get() = (this as? NativePlaybackRuntime)?.nativeAvailable ?: false

/** Rebuilds the connection when the runtime has one; a failure is reported, not thrown. */
suspend fun ServiceRuntime.reconnectPlayback(): Boolean =
    (this as? ReconnectablePlaybackRuntime)?.let {
        runCatching { it.reconnectPlayback() }.isSuccess
    }
        ?: false

val ServiceRuntime.playbackEntitled: Boolean
    get() = (this as? PlaybackEntitlementRuntime)?.playbackEntitled ?: true

val ServiceRuntime.halting: Boolean
    get() = (this as? NativePlaybackRuntime)?.halting ?: false

fun ServiceRuntime.notePlayRequest(id: Long, uri: String?) {
    (this as? NativePlaybackRuntime)?.notePlayRequest(id, uri)
}

fun ServiceRuntime.consumeHaltStop(uri: String?, playRequestId: Long): Boolean =
    (this as? NativePlaybackRuntime)?.consumeHaltStop(uri, playRequestId) ?: false

val ServiceRuntime.serverAddress: String?
    get() = (this as? ServerAddressRuntime)?.serverAddress

fun ServiceRuntime.setAudioQuality(quality: AudioQuality) {
    (this as? QualitySettingsRuntime)?.setAudioQuality(quality)
}

fun ServiceRuntime.setNormalization(enabled: Boolean) {
    (this as? QualitySettingsRuntime)?.setNormalization(enabled)
}

fun ServiceRuntime.setGapless(enabled: Boolean) {
    (this as? QualitySettingsRuntime)?.setGapless(enabled)
}

/** True when a session that has no account is a normal session rather than a missing one. */
val ServiceRuntime.accountLinked: StateFlow<Boolean>
    get() = (this as? LinkableAccountRuntime)?.accountLinked ?: NeverLinked

/** What connecting an account after the fact shows, or null when the service offers no such route. */
val ServiceRuntime.linkAccountKind: SignInKind?
    get() = (this as? LinkableAccountRuntime)?.linkAccountKind

private val NeverLinked = MutableStateFlow(true)

suspend fun ServiceRuntime.cacheSizeBytes(): Long = (this as? CacheRuntime)?.cacheSizeBytes() ?: 0L

suspend fun ServiceRuntime.clearAudioCache() {
    (this as? CacheRuntime)?.clearAudioCache()
}
