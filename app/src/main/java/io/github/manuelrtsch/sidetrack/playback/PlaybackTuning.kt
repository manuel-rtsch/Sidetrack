package io.github.manuelrtsch.sidetrack.playback

import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.writes

// Timing constants for the playback path.
//
// They live in their own file so the seek/resume behaviour can be read and tuned without paging
// through the ViewModel. They are internal to the module rather than private to a file so the
// playback collaborators can share them.

/** How long the now-playing confirmation owns the action bar before the normal actions return. */
const val NOW_PLAYING_NOTICE_MS = 4_000L

/**
 * How long the bar offers to put back a queue a page's Play tile replaced. Longer than the
 * now-playing confirmation: reading "Queue replaced" and deciding to undo it is a decision, not a
 * glance, and the tile that caused it did not announce itself the way a row action does.
 */
internal const val QUEUE_REPLACED_UNDO_MS = 8_000L

/** The podcast transport's rewind and fast-forward step. */
internal const val PODCAST_SKIP_MS = 30_000L

/** How often a playing episode writes its local resume point. */
internal const val EPISODE_PROGRESS_INTERVAL_MS = 5_000L

/** How often the player event queue is polled while playback is active. */
internal const val EVENT_POLL_ACTIVE_MS = 300L

/** How often the player event queue is polled while idle, so a paused app stays quiet. */
internal const val EVENT_POLL_IDLE_MS = 3_000L

/**
 * Events applied per poll before the ticker yields again.
 *
 * One event per 300 ms cannot keep up with a seek or a reconnect, which emit a burst of loading,
 * seeked and position events at once. The backlog delayed the one event that mattered (the
 * confirmation or the end), and a process that lost its activity for a while came back to a queue
 * of stale positions. Draining a bounded batch clears the burst without letting one poll walk an
 * unbounded queue.
 */
internal const val EVENT_DRAIN_LIMIT = 32

/**
 * A native position event this far from the UI clock is treated as a real seek from another
 * client. Smaller differences are the decoder's normal lead over the speaker, and adopting them
 * would make the bar jump forward every time an event arrives.
 */
internal const val POSITION_EVENT_JUMP_MS = 5_000L

/**
 * Upper bound on how long the seek bar waits for the native player to confirm a new item. The
 * hold normally ends with the loading/playing event; this only keeps a lost event from freezing
 * the bar forever.
 */
internal const val PLAYBACK_START_TIMEOUT_MS = 10_000L

/** How long a resumed track ignores player events from the generation that was stopped. */
internal const val RESUME_GRACE_MS = 8_000L

/** An event this far below the resumed offset is the old player state, not a real seek. */
internal const val RESUME_EVENT_SLACK_MS = 2_000L

/** How long a local seek owns the bar while waiting for the player to report the new offset. */
internal const val SEEK_CONFIRM_TIMEOUT_MS = 15_000L

/**
 * How close a player position has to be to the offset that was asked for to count as its
 * confirmation. Wider than a frame because a seek map can land near the target rather than on it.
 */
internal const val SEEK_CONFIRM_SLACK_MS = 2_000L

/**
 * How long a run of seeks is collected before the player is asked for the last one. A player
 * answers a seek by buffering again, so a burst asked separately would drain the buffer far past
 * where the finger stopped; one press of its own still goes out at once.
 */
internal const val SEEK_BUNDLE_WINDOW_MS = 300L
