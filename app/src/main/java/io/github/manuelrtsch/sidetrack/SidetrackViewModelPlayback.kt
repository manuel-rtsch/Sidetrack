package io.github.manuelrtsch.sidetrack

import hrln.interactive.sidekit.design.action.NoticeKind
import io.github.manuelrtsch.sidetrack.playback.PlaybackEvent

/*
 * The playback and radio half of the ViewModel's action surface: transport controls, the radio,
 * the transient bar messages, shuffle/repeat and the sleep timer. Each is a pure forward to the
 * controller or session that owns the area — the class keeps the wiring and the state, this file
 * keeps the calls.
 */

/**
 * Closes whichever prompt owns the bar: the notice if there is one, otherwise the queue-replaced
 * offer. A notice hides an offer without consuming it, so dismissing the notice leaves it
 * running.
 */
fun SidetrackViewModel.dismissNotice() {
    if (!notifier.dismiss()) driver.discardQueueReplaceOffer()
}

/** Shows a transient bar message; [kind] decides how long it stays. */
fun SidetrackViewModel.notice(text: UiText, kind: NoticeKind = NoticeKind.Other) =
    notifier.say(text, kind)

/** Dismisses the transient now-playing confirmation and returns the normal action bar. */
fun SidetrackViewModel.dismissNowPlayingNotice() = effects.dismissNowPlayingNotice()

/** Puts back the queue the last page Play replaced, and resumes what was playing. */
fun SidetrackViewModel.undoQueueReplace() = driver.undoQueueReplaced()

/** Withdraws the queue-replaced offer without restoring anything: Back and the close square. */
fun SidetrackViewModel.dismissQueueReplace() = driver.discardQueueReplaceOffer()

fun SidetrackViewModel.playNow(item: MediaItem) = driver.playNow(item)

fun SidetrackViewModel.play(items: List<MediaItem>, index: Int) = driver.play(items, index)

fun SidetrackViewModel.playItem(item: MediaItem) = driver.playItem(item)

fun SidetrackViewModel.playEpisode(episode: Episode, origin: MediaKey? = null) =
    driver.playEpisode(episode, origin)

fun SidetrackViewModel.skipBack(milliseconds: Long = PODCAST_SKIP_MS) =
    driver.skipBack(milliseconds)

fun SidetrackViewModel.skipForward(milliseconds: Long = PODCAST_SKIP_MS) =
    driver.skipForward(milliseconds)

fun SidetrackViewModel.togglePlayPause() = driver.togglePlayPause()

fun SidetrackViewModel.next() = driver.next()

fun SidetrackViewModel.previous() = driver.previous()

fun SidetrackViewModel.seekTo(positionMs: Long) = driver.seekTo(positionMs)

fun SidetrackViewModel.jumpTo(index: Int) = driver.jumpTo(index)

internal fun SidetrackViewModel.handlePlaybackEvent(event: PlaybackEvent) =
    driver.handlePlaybackEvent(event)

fun SidetrackViewModel.ensureRadio() = radio.ensureRadio()

fun SidetrackViewModel.retryRadio() = radio.retryRadio()

fun SidetrackViewModel.playRadio(index: Int) = radio.playRadio(index)

fun SidetrackViewModel.ensureArtistRadio(artist: Artist) = radio.ensureArtistRadio(artist)

fun SidetrackViewModel.retryArtistRadio(artist: Artist) = radio.retryArtistRadio(artist)

fun SidetrackViewModel.playArtistRadio(index: Int) = radio.playArtistRadio(index)

fun SidetrackViewModel.toggleShuffle() =
    effects.applyQueue(queue.toggleShuffle(), syncNowPlaying = false)

fun SidetrackViewModel.cycleRepeat() =
    effects.applyQueue(queue.cycleRepeat(), syncNowPlaying = false)

fun SidetrackViewModel.setSleepTimer(minutes: Int) {
    session?.playback?.setSleepTimer(minutes)
}

fun SidetrackViewModel.setSleepTimerEndOfTrack() {
    session?.playback?.setSleepTimerEndOfTrack()
}

fun SidetrackViewModel.clearSleepTimer() {
    session?.playback?.clearSleepTimer()
}
