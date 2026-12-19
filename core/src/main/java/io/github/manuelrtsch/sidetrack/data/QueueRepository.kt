package io.github.manuelrtsch.sidetrack.data

import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.RepeatMode
import io.github.manuelrtsch.sidetrack.ignoreFailure
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope

/**
 * Previous restarts the current item past this offset; before it, Previous moves back in the
 * queue. The ViewModel, the media-session transport and [QueueRepository] share one threshold.
 */
const val RESTART_THRESHOLD_MS = 3_000L

/**
 * The queue is owned by Sidetrack, not librespot: librespot plays one item at a time and this
 * repository decides what comes next. It is authoritative for shuffle and repeat too, because
 * librespot 0.8 reports those events without offering setters; native changes are adopted.
 *
 * History and upcoming are plain ordered lists, and shuffle is a view over upcoming alone, so the
 * current item and history never move. Deliberately free of Android and Compose types.
 */
class QueueRepository(
    private val random: Random = Random.Default,
    private val load: () -> Snapshot = { Snapshot() },
    private val save: (Snapshot) -> Unit = {},
    /**
     * Where [save] runs. Null writes inline, which keeps tests deterministic; the app hands in a
     * background scope so a queue edit or a track change never fsyncs on the main thread.
     */
    saveScope: CoroutineScope? = null
) {
    data class Snapshot(
        val current: MediaItem? = null,
        val upcoming: List<MediaItem> = emptyList(),
        val history: List<MediaItem> = emptyList(),
        val shuffle: Boolean = false,
        val repeat: RepeatMode = RepeatMode.Off,
        val context: List<MediaItem> = emptyList(),
        /** Upcoming order before shuffle, kept so shuffle can be turned off after process death. */
        val shuffleBackup: List<MediaItem>? = null,
        /**
         * The collection page the queue was started from, when it was started from one.
         *
         * A track does not know which album or playlist it was played from — no provider reports
         * that, and a playlist of another service's tracks would answer no — so the origin is
         * recorded by the page that owns the gesture: [play] for its Play tile, and a row tap
         * ([playNow]) for the page the row was tapped on. A row tap from elsewhere keeps the old
         * origin only while the picked item belongs to that context, so a page tile never claims a
         * queue it no longer owns.
         */
        val origin: MediaKey? = null
    )

    var snapshot: Snapshot = runCatching(load).getOrDefault(Snapshot())
        private set

    private val saver = saveScope?.let { scope ->
        ConflatedSaver<Snapshot>(scope) { next -> save(next) }
    }

    /**
     * Called after a commit that actually changed the queue. The Media3 runtime uses it to keep
     * the player's preloaded next item in step with a queue edit; ordinary tests leave it null.
     */
    var onChanged: ((Snapshot) -> Unit)? = null

    /** Replaces the queue, used when a new ViewModel adopts the process-wide playback state. */
    fun restore(snapshot: Snapshot): Snapshot = commit(snapshot)

    /**
     * Play from here: starts at [index] within [items], replacing the tail. The rows after it become
     * upcoming, the rows before it become history — most recent first, so Previous walks back up the
     * page — and whatever played before this page stays behind them. [items] is also the playback
     * context, so repeat-context replays the list — a page of it until [extendContext] adds the
     * rest. This is the page's Play tile (at index 0); like [playShuffled] it replaces a queue.
     */
    fun play(items: List<MediaItem>, index: Int, origin: MediaKey? = null): Snapshot {
        if (index !in items.indices) return snapshot
        val item = items[index]
        if (!item.playable) return snapshot
        val previous = snapshot.current
        // Re-adopting the item already playing (a station built around its seed) rewrites the tail
        // but must not claim the rows above it were played a second time.
        val same = previous?.key == item.key
        // The prefix is where Previous goes while this page plays, so it opens the history; the
        // item that was playing joins it only when it is not already one of those rows.
        val before = if (same) emptyList() else items.take(index).reversed()
        val interrupted = previous?.takeIf { playing ->
            !same &&
                before.none { row -> row.key == playing.key }
        }
        val nextUpcoming = items.drop(index + 1).let {
            if (snapshot.shuffle) it.shuffled(random) else it
        }
        return commit(
            snapshot.copy(
                current = item,
                upcoming = nextUpcoming,
                history = (
                    before + listOfNotNull(
                        interrupted
                    ) + snapshot.history
                    ).take(HISTORY_LIMIT),
                context = items,
                shuffleBackup = if (snapshot.shuffle) items.drop(index + 1) else null,
                origin = origin
            )
        )
    }

    fun playItem(item: MediaItem): Snapshot = play(listOf(item), 0)

    /**
     * The page's Shuffle Play: starts [items] on one of its rows and shuffles every other row
     * behind it, whatever the queue's mode was — the page owns the start, not the mode. The item
     * that was playing moves to history unless it is on this page too.
     *
     * Unlike [play], the whole page is Up next and nothing opens the history: shuffle exists to
     * leave the page's order, so there is no "back up the page" to walk. The page's order is kept
     * as the backup, so turning shuffle off returns every other row to it.
     *
     * A row already playing is only chosen when it is the page's only playable one: pressing
     * Shuffle Play on the page that is playing should reshuffle it, not resume the same track.
     */
    fun playShuffled(items: List<MediaItem>, origin: MediaKey? = null): Snapshot {
        val playable = items.withIndex().filter { it.value.playable }
        if (playable.isEmpty()) return snapshot
        val previous = snapshot.current
        val candidates = playable.filter { it.value.key != previous?.key }.ifEmpty { playable }
        val current = candidates.random(random).value
        val rest = items.filter { it.key != current.key }
        // One row is nothing to shuffle: the page starts there like a Play tile, and the mode stays
        // the queue's rather than this page's.
        if (rest.size < 2) return play(items, items.indexOfFirst { it.key == current.key }, origin)
        val interrupted = previous?.takeIf { it.key != current.key }
        return commit(
            snapshot.copy(
                current = current,
                upcoming = rest.shuffled(random),
                history = (listOfNotNull(interrupted) + snapshot.history).take(HISTORY_LIMIT),
                context = items,
                shuffle = true,
                shuffleBackup = rest,
                origin = origin
            )
        )
    }

    /**
     * Grows the tail of a collection whose later pages are still loading, given the page already
     * playing as [page]. Only the end of the queue moves, so Up next stays readable meanwhile.
     *
     * The page is the guard: the call does nothing once the context is no longer exactly that page,
     * which drops a load that lands after the user started something else and keeps one page from
     * being queued twice. A shuffled queue grows the tail and its backup, so shuffle still holds.
     */
    fun extendContext(page: List<MediaItem>, items: List<MediaItem>): Snapshot {
        if (items.size <= page.size) return snapshot
        val context = snapshot.context
        if (context.size != page.size) return snapshot
        if (context.map { it.key } != page.map { it.key }) return snapshot
        val delta = items.drop(page.size)
        val backup = snapshot.shuffleBackup
        return commit(
            snapshot.copy(
                context = context + delta,
                upcoming =
                    snapshot.upcoming + if (snapshot.shuffle) delta.shuffled(random) else delta,
                shuffleBackup =
                    if (snapshot.shuffle) (backup ?: snapshot.upcoming) + delta else backup
            )
        )
    }

    /**
     * The row tap: plays [item] now and keeps the tail. The item that was playing did play, so it
     * joins the history rather than becoming the next track — Next carries on with what was lined
     * up and Previous returns to the interrupted item. [play] and [playShuffled] are the only
     * gestures that replace a queue, and [jumpTo] the one that keeps the rows a skip passed.
     *
     * A caller that knows the page the row was tapped on passes it as [origin]; that page's library
     * row can then mark the playing track even though the queue itself was not replaced. Without
     * one, the context is adopted only when [item] belongs to it, which is what keeps the page tile
     * of the album you tapped on showing Pause; a track picked from somewhere else starts a context
     * of its own, and the page mark is dropped with it because no page owns the queue any more.
     */
    fun playNow(item: MediaItem, origin: MediaKey? = null): Snapshot {
        if (!item.playable) return snapshot
        if (item.key == snapshot.current?.key) {
            // The item is already playing, but a row tap can still name the page it came from.
            // That is what lets a playlist row mark a track the queue did not start with.
            return if (origin != null && origin != snapshot.origin) {
                commit(snapshot.copy(origin = origin))
            } else {
                snapshot
            }
        }
        val previous = snapshot.current

        // The picked track is about to play, so an occurrence further down would only play twice.
        fun withoutPicked(tail: List<MediaItem>): List<MediaItem> {
            val at = tail.indexOfFirst { it.key == item.key }
            return if (at < 0) tail else tail.filterIndexed { index, _ -> index != at }
        }
        val tail = withoutPicked(snapshot.upcoming)
        val backup = snapshot.shuffleBackup?.let { withoutPicked(it) }
        val belongs = snapshot.context.any { it.key == item.key }
        return commit(
            snapshot.copy(
                current = item,
                upcoming = tail,
                history = (listOfNotNull(previous) + snapshot.history).take(HISTORY_LIMIT),
                shuffleBackup = backup,
                context = if (belongs) snapshot.context else listOf(item),
                origin = origin ?: snapshot.origin.takeIf { belongs }
            )
        )
    }

    /** Stops and clears the queue. */
    fun stop(): Snapshot = commit(
        snapshot.copy(
            current = null,
            upcoming = emptyList(),
            history = emptyList(),
            context = emptyList(),
            shuffleBackup = null,
            origin = null
        )
    )

    fun toggleShuffle(): Snapshot = setShuffle(!snapshot.shuffle)

    /** Adopts a shuffle change from the native player without re-shuffling an already shuffled tail. */
    fun setShuffle(enabled: Boolean): Snapshot = when {
        enabled == snapshot.shuffle -> snapshot

        enabled -> commit(
            snapshot.copy(
                shuffle = true,
                upcoming = snapshot.upcoming.shuffled(random),
                shuffleBackup = snapshot.upcoming
            )
        )

        else -> commit(
            snapshot.copy(
                shuffle = false,
                upcoming = snapshot.shuffleBackup ?: snapshot.upcoming,
                shuffleBackup = null
            )
        )
    }

    fun clearHistory(): Snapshot = commit(snapshot.copy(history = emptyList()))

    fun removeHistory(item: MediaItem): Snapshot = commit(
        snapshot.copy(
            history = snapshot.history.filterNot {
                it.key ==
                    item.key
            }
        )
    )

    /** Puts a removed history entry back at its old position, unless it is already there again. */
    fun restoreHistory(index: Int, item: MediaItem): Snapshot {
        if (snapshot.history.any { it.key == item.key }) return snapshot
        val history = snapshot.history.toMutableList()
        history.add(index.coerceIn(0, history.size), item)
        return commit(snapshot.copy(history = history))
    }

    fun cycleRepeat(): Snapshot = commit(snapshot.copy(repeat = snapshot.repeat.next()))

    fun setRepeat(mode: RepeatMode): Snapshot = commit(snapshot.copy(repeat = mode))

    /**
     * Moves to the next upcoming item. [auto] distinguishes the end of a track from the user
     * pressing Next: an empty queue only stops automatically.
     */
    fun next(auto: Boolean): Snapshot {
        val current = snapshot.current ?: return snapshot
        if (auto && snapshot.repeat == RepeatMode.Track) return snapshot
        val next = snapshot.upcoming.firstOrNull()
        if (next != null) {
            return commit(
                snapshot.copy(
                    current = next,
                    upcoming = snapshot.upcoming.drop(1),
                    history = (listOf(current) + snapshot.history).take(HISTORY_LIMIT)
                )
            )
        }
        if (!auto) return snapshot
        return when (snapshot.repeat) {
            RepeatMode.Context -> replayContext()
            RepeatMode.Track -> snapshot
            RepeatMode.Off -> commit(snapshot.copy(current = null, history = snapshot.history))
        }
    }

    /** User pressed Previous. Restarts when past [RESTART_THRESHOLD_MS]. */
    fun previous(positionMs: Long): Snapshot {
        if (snapshot.current == null) return snapshot
        if (positionMs > RESTART_THRESHOLD_MS) return snapshot
        val previous = snapshot.history.firstOrNull() ?: return snapshot
        return commit(
            snapshot.copy(
                current = previous,
                upcoming = listOfNotNull(snapshot.current) + snapshot.upcoming,
                history = snapshot.history.drop(1)
            )
        )
    }

    /**
     * Skips to one upcoming occurrence without losing the queue: the picked track starts now and
     * everything the jump passed stays queued, in order, right behind it. Nothing the user lined up
     * is dropped — only the track that was playing becomes history, because it did play. The index,
     * not the track id, identifies the row so that duplicates stay apart.
     */
    fun jumpTo(index: Int): Snapshot {
        val current = snapshot.current ?: return snapshot
        if (index !in snapshot.upcoming.indices) return snapshot
        val skipped = snapshot.upcoming.take(index)
        val target = snapshot.upcoming[index]
        val rest = snapshot.upcoming.drop(index + 1)
        // The pre-shuffle order drops the pick as well, or switching shuffle off afterwards would
        // queue the track that is playing right now.
        val backup = snapshot.shuffleBackup?.let { pre ->
            val at = pre.indexOfFirst { it.key == target.key }
            if (at < 0) pre else pre.filterIndexed { position, _ -> position != at }
        }
        return commit(
            snapshot.copy(
                current = target,
                upcoming = skipped + rest,
                history = (listOf(current) + snapshot.history).take(HISTORY_LIMIT),
                shuffleBackup = backup
            )
        )
    }

    fun addToQueue(item: MediaItem): Snapshot = addToQueue(listOf(item))

    /**
     * Appends a batch as one commit. With shuffle on the pre-shuffle order grows too, or switching
     * shuffle off later would restore the old tail and drop everything added in the meantime.
     */
    fun addToQueue(items: List<MediaItem>): Snapshot {
        if (items.isEmpty()) return snapshot
        val backup = snapshot.shuffleBackup
        return commit(
            snapshot.copy(
                upcoming = snapshot.upcoming + items,
                shuffleBackup =
                    if (snapshot.shuffle) (backup ?: snapshot.upcoming) + items else backup
            )
        )
    }

    /**
     * Removes one upcoming occurrence by index and returns where it was so the caller can offer Undo.
     * Index, not track, keeps a duplicated track from taking its other copies with it.
     */
    fun removeUpcoming(index: Int): Int {
        if (index !in snapshot.upcoming.indices) return -1
        commit(snapshot.copy(upcoming = snapshot.upcoming.filterIndexed { at, _ -> at != index }))
        return index
    }

    /** Puts a removed occurrence back where it was, or as close to it as the tail allows. */
    fun restoreRemovedUpcoming(index: Int, item: MediaItem): Snapshot {
        val upcoming = snapshot.upcoming.toMutableList()
        upcoming.add(index.coerceIn(0, upcoming.size), item)
        return commit(snapshot.copy(upcoming = upcoming))
    }

    /**
     * Moves an upcoming item from [from] to [to], clamping both to the tail's bounds; only the tail
     * moves. A manual reorder is authoritative, so a shuffled queue drops its pre-shuffle backup and
     * switching shuffle off keeps the order the user just chose.
     */
    fun moveUpcoming(from: Int, to: Int): Snapshot {
        val upcoming = snapshot.upcoming
        if (from !in upcoming.indices) return snapshot
        val target = to.coerceIn(0, upcoming.lastIndex)
        if (from == target) return snapshot
        val moved = upcoming.toMutableList().apply { add(target, removeAt(from)) }
        // Shuffle and its backup stay untouched until the reorder is committed: a cancelled lift
        // must leave the state exactly as it was.
        return commit(snapshot.copy(upcoming = moved))
    }

    /**
     * Commits a hand-picked order: shuffle no longer describes it, so its backup must not replace the
     * chosen order later.
     */
    fun finishReorder(): Snapshot = if (!snapshot.shuffle && snapshot.shuffleBackup == null) {
        snapshot
    } else {
        commit(snapshot.copy(shuffle = false, shuffleBackup = null))
    }

    /** Removes every upcoming item and returns them so the caller can offer Undo. */
    fun clearUpcoming(): List<MediaItem> {
        val removed = snapshot.upcoming
        commit(snapshot.copy(upcoming = emptyList(), shuffle = false, shuffleBackup = null))
        return removed
    }

    /** Restores a cleared tail in front of whatever was appended in the meantime. */
    fun restoreUpcoming(items: List<MediaItem>): Snapshot = commit(
        snapshot.copy(
            upcoming =
                items + snapshot.upcoming
        )
    )

    private fun replayContext(): Snapshot {
        val items = snapshot.context
        if (items.isEmpty()) return commit(snapshot.copy(current = null))
        val first = items.first()
        return commit(
            snapshot.copy(
                current = first,
                upcoming = items.drop(1).let { if (snapshot.shuffle) it.shuffled(random) else it },
                history = snapshot.history,
                shuffleBackup = if (snapshot.shuffle) items.drop(1) else null
            )
        )
    }

    private fun commit(next: Snapshot): Snapshot {
        if (next != snapshot) {
            snapshot = next
            // The saver already swallows write failures; the inline path keeps the old guard.
            if (saver != null) saver.submit(next) else ignoreFailure { save(next) }
            ignoreFailure { onChanged?.invoke(next) }
        }
        return snapshot
    }

    private companion object {
        const val HISTORY_LIMIT = 16
    }
}
