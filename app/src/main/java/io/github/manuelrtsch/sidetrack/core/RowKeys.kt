package io.github.manuelrtsch.sidetrack.core

import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.LibraryEntry
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.with

// One row identity for every list. The lazy-list key, the gutter/focus key a row publishes and the
// key the viewport state stores are the same string, so a row keeps its identity — and its cursor —
// across an insertion, a deletion or a page of history. The identity is the service-scoped
// MediaKey: an id alone is only unique within its type and its service.

/**
 * The identity of a row. Every [LibraryEntry] — playable or a container — uses its service-scoped
 * [LibraryEntry.key], so an album or playlist keeps its identity when its metadata changes.
 * Anything that is not a library entry falls back to its own string form.
 */
internal fun mediaRowKey(item: Any): String = when (item) {
    is LibraryEntry -> item.key.encode()
    else -> item.toString()
}

/**
 * Row identities in display order.
 *
 * A track can legitimately appear twice in history or in a playlist, so a repeated identity
 * carries its occurrence rank. The first occurrence keeps the plain key, which keeps a list with
 * no duplicates identical to [mediaRowKey] and leaves the category viewports' row lookup working
 * unchanged. Compute once per list with `remember(items)` rather than formatting a string per row
 * and again in the body.
 */
internal fun mediaRowKeys(items: List<Any>): List<String> {
    val seen = HashMap<String, Int>(items.size)
    return items.map { item ->
        val key = mediaRowKey(item)
        val rank = seen[key] ?: 0
        seen[key] = rank + 1
        if (rank == 0) key else "$key#$rank"
    }
}

/** What kind of row this is, for the lazy list's content-type reuse. */
internal fun mediaContentType(item: Any): String = when (item) {
    is Track -> "track"
    is Episode -> "episode"
    else -> "media"
}

/**
 * Row identities for a list the user can reorder.
 *
 * [mediaRowKeys] ranks duplicates by their position, so moving one of two identical tracks past
 * the other renames both rows: the moving row's lazy-list key changes, its node is replaced, and a
 * drag in flight loses its gesture (and its lift). These keys are handed out once per entry and
 * moved with [move] when the data moves, so a reorder never renames a row. The entry's
 * [mediaRowKey] stays in the key to keep it recognizable.
 *
 * The identities are reconciled against the items on every [keys] call, by the unchanged head and
 * the unchanged tail of the list. That is what keeps the rows that stayed named as themselves when
 * the queue changes without this class being told: playback consumes the head, a page is appended,
 * another surface edits the tail. Editing by length instead — trimming or appending ids — renamed
 * every row after a removal, which re-created its node and, on the queue screen, took the keypad's
 * cursor with it.
 */
internal class StableRowKeys {
    /** The media key of each row on the list, aligned with [ids]. */
    private val rows = ArrayList<String>()
    private val ids = ArrayList<Long>()
    private var nextId = 0L

    /** Keys for [items], aligned by position; new entries get an id the first time they appear. */
    fun keys(items: List<Any>): List<String> {
        val keys = items.map(::mediaRowKey)
        reconcile(keys)
        return keys.mapIndexed { index, key -> "$key#${ids[index]}" }
    }

    /** Mirrors the queue's move: remove at [from], insert at [to], clamped like the data. */
    fun move(from: Int, to: Int) {
        if (from !in ids.indices) return
        val target = to.coerceIn(0, ids.lastIndex)
        if (from == target) return
        ids.add(target, ids.removeAt(from))
        rows.add(target, rows.removeAt(from))
    }

    /**
     * Takes the identity at [index] off the list, for an edit that can be taken back: [give] puts
     * the same row back with it, so the restored row is the row that left rather than a new one.
     */
    fun take(index: Int): Long? {
        if (index !in ids.indices) return null
        rows.removeAt(index)
        return ids.removeAt(index)
    }

    /** Puts a taken identity back where its row returns, keeping its media key aligned with it. */
    fun give(index: Int, id: Long?, item: Any) {
        if (id == null) return
        val at = index.coerceIn(0, rows.size)
        rows.add(at, mediaRowKey(item))
        ids.add(at, id)
    }

    /**
     * Lines the identities up with the list by its unchanged head and unchanged tail. The rows in
     * between are gone or new, so only they get fresh identities; everything that stayed keeps the
     * one it had.
     */
    private fun reconcile(keys: List<String>) {
        var head = 0
        while (head < rows.size && head < keys.size && rows[head] == keys[head]) head++
        // The head and the tail must not meet in the middle, or the rows they share would be
        // counted twice.
        val common = minOf(rows.size, keys.size) - head
        var tail = 0
        while (tail < common && rows[rows.size - 1 - tail] == keys[keys.size - 1 - tail]) tail++
        if (head == rows.size && head == keys.size) return
        val next = ArrayList<Long>(keys.size)
        for (index in 0 until head) next.add(ids[index])
        repeat(keys.size - head - tail) { next.add(nextId++) }
        for (index in rows.size - tail until rows.size) next.add(ids[index])
        ids.clear()
        ids.addAll(next)
        rows.clear()
        rows.addAll(keys)
    }
}
