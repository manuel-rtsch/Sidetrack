package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.playbackEntitled

/**
 * What the service's "no" costs the queue: one reload per item on a rebuilt connection, then a
 * decision — hold, stop, or skip on.
 *
 * Spotify answers a regional or removed track this way; so does a fetch or a decrypt that failed on
 * the way; and so does a player whose access point died without noticing, which is the one of the
 * three that no reload could ever fix. They are indistinguishable from the event alone, so the
 * refusal buys the item one reload — and that reload rebuilds the session first
 * ([PlaybackLauncher.reloadAfterRefusal]), because a reload sent into the connection that just
 * refused it is refused again. That is what turned one dead access point into a queue that skipped
 * to the end on its own.
 *
 * A second refusal for the same attempt is therefore the item or the service saying no, and the
 * queue moves on as it would after a finished track — with three deliberate differences from the
 * path that caused the field reports:
 *
 * - a *transient* refusal is not a refusal of the item, so the queue stays where it is and the bar
 *   says the connection stopped playback;
 * - an account the service has confirmed cannot stream audio stops the queue with that reason
 *   instead of a skip, because every further item is refused for the same cause;
 * - a run of [RefusalStreak.LIMIT] refusals with no confirmed start between them stops the queue
 *   and says so, instead of walking the library and Autoplay's fresh tracks after it.
 *
 * The refused item does not enter the history either: it never played. [UnavailableRetries] and
 * [RefusalStreak] are both released by the first confirmed start, so an item that plays after a
 * retry leaves the next refusal to play out normally. Repeat-track deliberately does not apply.
 */
internal class PlaybackRefusals(
    private val store: UiStateStore,
    private val session: ServiceRuntime?,
    private val effects: PlaybackEffects,
    private val retries: UnavailableRetries,
    private val launcher: PlaybackLauncher,
    /** The queue moves on from the refused item, as it would after a finished track. */
    private val advance: () -> Unit
) {

    private val refusals = RefusalStreak()

    private val service: ServiceId get() = session?.service ?: ServiceId.Local

    fun onPlaybackUnavailable(transient: Boolean) {
        val skipped = store.value.current
        val key = skipped?.key?.encode()
        // Recorded durably, not just to the debug log: a release build has no log to ask for, and
        // this line plus the connect reasons beside it is what makes a report diagnosable.
        Diagnostics.note(
            "refused service=${service.value} id=${key.orEmpty()} transient=$transient " +
                "entitled=${session?.playbackEntitled != false} uri=${skipped?.uri.orEmpty()}"
        )
        if (skipped != null && retries.claim(key)) {
            SidetrackDebug.log(
                "unavailable: reloading $key once before skipping (transient=$transient)"
            )
            launcher.reloadAfterRefusal(skipped)
            return
        }
        if (transient) {
            // The item did not refuse; the connection did. The same item plays once the connection
            // does, so the queue keeps its place instead of stepping over tracks that were never
            // the problem — the user presses play again when the network is back.
            SidetrackDebug.log("unavailable: transient failure, holding ${key.orEmpty()}")
            effects.stopAtQueueEnd(UiText.of(R.string.notice_playback_stopped))
            return
        }
        if (session?.playbackEntitled == false) {
            // Nothing about this item is wrong and no skip can fix it: the account cannot stream.
            SidetrackDebug.log("unavailable: account cannot stream audio, stopping")
            effects.stopAtQueueEnd(UiText.of(R.string.notice_playback_needs_premium))
            return
        }
        if (!refusals.allow()) {
            SidetrackDebug.log("unavailable: ${RefusalStreak.LIMIT} refusals in a row, stopping")
            effects.stopAtQueueEnd(UiText.of(R.string.notice_playback_stopped))
            return
        }
        advance()
        // Announced after the advance, which clears the notice on its way in, and only when the
        // queue really moved: the end-of-queue and autoplay messages must not be overwritten.
        if (store.value.current !== skipped) {
            store.update { it.say(UiText.of(R.string.notice_skipped_unavailable)) }
        }
    }

    /** Releases the streak: a confirmed start is a fresh attempt. */
    fun reset() = refusals.reset()
}
