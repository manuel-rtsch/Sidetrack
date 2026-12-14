package io.github.manuelrtsch.sidetrack.app

import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.account.AccountController
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.library.LibraryController
import io.github.manuelrtsch.sidetrack.playback.PlaybackClock
import io.github.manuelrtsch.sidetrack.playback.PlaybackDriver
import io.github.manuelrtsch.sidetrack.playback.PlaybackNotice
import io.github.manuelrtsch.sidetrack.playback.TransportState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Connects the ViewModel to the signed-in service runtime: account and settings mirrors, the
 * transport handlers the media session calls back into, and the recovery notices that have to
 * reach the user.
 *
 * It exists so the ViewModel stays a facade: the wiring only translates runtime events into the
 * store and the controllers it is given.
 */
internal class SidetrackSessionWiring(
    private val scope: CoroutineScope,
    private val session: ServiceRuntime,
    private val store: UiStateStore,
    private val clock: PlaybackClock,
    private val transport: TransportState,
    private val driver: PlaybackDriver,
    private val account: AccountController,
    private val library: LibraryController,
    private val onNotice: (UiText) -> Unit
) {
    private val nextHandler = { driver.next() }
    private val previousHandler = { driver.previous() }
    private val seekHandler = { position: Long -> driver.seekTo(position) }

    fun install() {
        val runtime = session
        scope.launch {
            runtime.signedIn.collect { signed ->
                store.update { state -> state.copy(signedIn = signed) }
                if (signed) account.load() else account.clear()
            }
        }
        scope.launch {
            runtime.playback.buffering.collect { buffering ->
                if (!buffering) clock.anchorCurrent()
                // A fetch that never arrives keeps the ticking bar and the pause button while
                // nothing is audible. The bound says so instead of letting it look like progress.
                transport.buffering(buffering) {
                    clock.endStart()
                    onNotice(UiText.of(R.string.notice_playback_stalled))
                }
            }
        }
        scope.launch {
            runtime.settings.collect { settings ->
                store.update { state ->
                    state.copy(
                        audioQuality = settings.audioQuality,
                        normalization = settings.normalization,
                        gapless = settings.gapless,
                        autoplay = settings.autoplay
                    )
                }
            }
        }
        runtime.playback.onNext = nextHandler
        runtime.playback.onPrevious = previousHandler
        runtime.playback.onSeek = seekHandler
        // A play command from a headset or the notification can arrive before anything is
        // loaded: a cold process restores the queue but not the native player, so resuming
        // would only deliver silence. Restore already anchored the saved offset here.
        runtime.playback.onResumeWithoutSource = {
            val item = store.value.current
            if (item != null && item.service != ServiceId.Local) {
                val resume = clock.value
                // startRemote owns the phase: it reports Starting until the player confirms.
                driver.startRemote(item, resume, resuming = resume > 0L)
            }
        }
        // Playback upkeep (a stall that had to reconnect) has to reach the user: from the
        // outside it looked like the player was running while nothing was audible.
        scope.launch {
            runtime.playback.notice.collect { notice ->
                if (notice != null) {
                    onNotice(
                        when (notice) {
                            PlaybackNotice.Reconnecting -> UiText.of(R.string.notice_reconnecting)

                            PlaybackNotice.ReconfigureDeferred -> UiText.of(
                                R.string.notice_reconfigure_deferred
                            )

                            PlaybackNotice.BrowsingDegraded -> UiText.of(
                                R.string.notice_browsing_degraded
                            )

                            PlaybackNotice.PlaybackStopped -> UiText.of(
                                R.string.notice_playback_stopped
                            )
                        }
                    )
                    runtime.playback.emitNotice(null)
                }
            }
        }
        // Starting offline leaves the library empty. Retry as soon as a network appears, so
        // the user does not have to restart the app or hunt for a refresh action. And while the
        // route is underfoot, a notice on screen was phrased against the old one — "rate limited"
        // from before an outage, a timeout from before a recovery — so let it go: the retry below,
        // or the next request, phrases what is true now.
        runtime.network?.let { network ->
            scope.launch {
                var wasOnline = network.online.value
                network.online.collect { online ->
                    if (online != wasOnline) store.update { it.copy(notice = null) }
                    if (online && !wasOnline && store.value.signedIn) {
                        account.load()
                        // Cache-first: this refetches the open category when the offline attempt
                        // left it empty or failed, and leaves a list that loaded fine alone.
                        library.ensure(store.value.filter)
                        // An artist or collection the user opened while offline is a failed page
                        // too, not just the category list, and it retries without another tap.
                        library.retryFailed()
                    }
                    wasOnline = online
                }
            }
        }
    }

    fun detach() {
        val playback = session.playback
        if (playback.onNext === nextHandler) playback.onNext = null
        if (playback.onPrevious === previousHandler) playback.onPrevious = null
        if (playback.onSeek === seekHandler) playback.onSeek = null
    }
}
