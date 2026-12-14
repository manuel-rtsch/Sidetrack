package io.github.manuelrtsch.sidetrack.playback

import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.playback.POSITION_TICK_MS
import io.github.manuelrtsch.sidetrack.playback.PlaybackEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drives the playback clock. A real player (librespot or Media3) reports its own events, so the
 * ticker polls them and advances the seek bar only while the UI is on screen and playing. A
 * fixture, or a build without a player, falls back to a simulated clock.
 */
internal class PlaybackTicker(
    private val scope: CoroutineScope,
    private val session: ServiceRuntime?,
    private val store: UiStateStore,
    private val clock: PlaybackClock,
    private val driver: PlaybackDriver,
    private val uiVisible: StateFlow<Boolean>,
    private val simulatePlayback: Boolean
) {
    fun start() {
        val runtime = session
        if (runtime == null || !runtime.drivesPlaybackEvents) {
            if (simulatePlayback) {
                // Local fixtures and builds without a player still need a moving progress bar.
                scope.launch {
                    // Suspend on the playing flag instead of polling: a paused player costs no wakeups.
                    while (true) {
                        store.state.map { it.isPlaying }.first { it }
                        while (store.value.isPlaying) {
                            delay(POSITION_TICK_MS)
                            guarded { driver.tick() }
                        }
                    }
                }
            }
        } else {
            scope.launch {
                // Player events only matter while something is playing. Poll tight when active, back
                // off to a slow heartbeat when idle so this does not run forever on the main path.
                while (true) {
                    delay(if (store.value.isPlaying) EVENT_POLL_ACTIVE_MS else EVENT_POLL_IDLE_MS)
                    // A seek or reconnect emits several events at once. Applying only one per poll
                    // left the confirmation (or the end) behind a backlog; drain a bounded batch so
                    // a burst is caught up with in the tick it belongs to.
                    val batch = ArrayList<PlaybackEvent>(EVENT_DRAIN_LIMIT)
                    while (batch.size < EVENT_DRAIN_LIMIT) {
                        // A failed native poll must not kill the pump: the next tick tries again.
                        val event = try {
                            withContext(Dispatchers.IO) { runtime.playback.pollEvent() }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            SidetrackDebug.log("playback event poll failed", e)
                            null
                        } ?: break
                        batch.add(event)
                    }
                    for (event in batch.forApplication()) {
                        // The pump is a loop, not a request: an exception raised while applying an
                        // event would reach the default handler as a fatal exception and take the
                        // process with it, losing the queue over one malformed event. A dropped
                        // event is recoverable; a dead process is not.
                        guarded { driver.handlePlaybackEvent(event) }
                    }
                }
            }
            scope.launch {
                // The seek bar only needs to advance while it is on screen and playing. When the
                // app is backgrounded or paused this suspends on the flows instead of waking up.
                while (true) {
                    uiVisible.combine(store.state) { visible, s ->
                        visible && s.isPlaying && !s.isBuffering
                    }.first { it }
                    while (uiVisible.value && store.value.isPlaying && !store.value.isBuffering) {
                        delay(POSITION_TICK_MS)
                        guarded { clock.advanceTick() }
                    }
                }
            }
        }
    }

    /**
     * Runs one loop step so a thrown exception cannot end the loop or the process.
     *
     * Cancellation is the one exception that must travel: these loops live in a scope whose
     * lifetime is the ViewModel's, and swallowing a cancel would leave them spinning.
     */
    private inline fun guarded(step: () -> Unit) {
        try {
            step()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SidetrackDebug.log("playback tick failed", e)
        }
    }
}

/**
 * The events of one drained batch that are worth applying, in the order they arrived.
 *
 * A burst is mostly positions: a seek or a reconnect reports where the player is several times
 * on its way to the confirmation. Every one of them writes the same clock, so applying all of
 * them means the UI walks through offsets the batch has already left behind while the one event
 * that matters waits behind them. Only the last position in the batch describes where playback
 * ended up; everything else is applied as it arrived.
 */
internal fun List<PlaybackEvent>.forApplication(): List<PlaybackEvent> {
    val lastPosition = indexOfLast { it is PlaybackEvent.Position }
    if (lastPosition < 0) return this
    return filterIndexed { index, event ->
        event !is PlaybackEvent.Position || index == lastPosition
    }
}
