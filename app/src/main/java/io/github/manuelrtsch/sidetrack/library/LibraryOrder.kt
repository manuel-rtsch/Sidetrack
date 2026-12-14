package io.github.manuelrtsch.sidetrack.library

import android.util.Log
import androidx.core.util.AtomicFile
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.core.mediaRowKey
import io.github.manuelrtsch.sidetrack.library.LibraryPage
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/**
 * One category's saved order, scoped by service and server address.
 *
 * The account is deliberately not part of this key: an account change clears the saved orders
 * through [LibraryOrderRepository.clearAll], the same fallback [AccountController.clear] uses for
 * every other account-owned cache. A provider that later exposes a stable account identity can be
 * added to this key without changing the store format.
 */
data class LibraryOrderScope(
    val service: ServiceId,
    val serverAddress: String?,
    val filter: LibraryFilter
)

/** One persisted order ready for the file. */
data class StoredLibraryOrder(val scope: LibraryOrderScope, val keys: List<String>)

/** Persists the saved row order. A corrupt or missing store reads as no orders. */
interface LibraryOrderStore {
    fun read(): List<StoredLibraryOrder>
    fun write(orders: List<StoredLibraryOrder>)
}

/** A small binary file replaced atomically, like the queue, history and resume stores. */
class FileLibraryOrderStore(file: File) : LibraryOrderStore {
    private val file = AtomicFile(file)

    override fun read(): List<StoredLibraryOrder> {
        val stream = try {
            file.openRead()
        } catch (_: IOException) {
            return emptyList()
        }
        return try {
            DataInputStream(BufferedInputStream(stream)).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION) return emptyList()
                val count = input.readInt()
                if (count !in 0..MAX_ORDERS) return emptyList()
                buildList {
                    repeat(count) {
                        val service = ServiceId(input.readUTF())
                        val server = if (input.readBoolean()) input.readUTF() else null
                        val filterName = input.readUTF()
                        val keyCount = input.readInt()
                        if (keyCount !in 0..MAX_KEYS) return emptyList()
                        val keys = List(keyCount) { input.readUTF() }
                        val filter = LibraryFilter.entries.firstOrNull { it.name == filterName }
                        if (service.value.isNotEmpty() && filter != null) {
                            add(
                                StoredLibraryOrder(LibraryOrderScope(service, server, filter), keys)
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun write(orders: List<StoredLibraryOrder>) {
        val out = file.startWrite()
        try {
            val data = DataOutputStream(BufferedOutputStream(out))
            data.writeInt(MAGIC)
            data.writeInt(VERSION)
            data.writeInt(orders.size)
            orders.forEach { order ->
                data.writeUTF(order.scope.service.value)
                data.writeBoolean(order.scope.serverAddress != null)
                order.scope.serverAddress?.let(data::writeUTF)
                data.writeUTF(order.scope.filter.name)
                data.writeInt(order.keys.size)
                order.keys.forEach(data::writeUTF)
            }
            data.flush()
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    private companion object {
        const val MAGIC = 0x534B4C4F // "SKLO"
        const val VERSION = 1
        const val MAX_ORDERS = 1_000
        const val MAX_KEYS = 100_000
    }
}

/** The in-memory default for tests and fixtures; the app injects [FileLibraryOrderStore]. */
class InMemoryLibraryOrderStore(initial: List<StoredLibraryOrder> = emptyList()) :
    LibraryOrderStore {
    private var orders = initial

    override fun read(): List<StoredLibraryOrder> = orders

    override fun write(orders: List<StoredLibraryOrder>) {
        this.orders = orders
    }
}

/**
 * Applies a saved order to a provider-ordered source list.
 *
 * A row named by the mask is emitted in mask order. A row the mask does not name stays with the
 * nearest known item that preceded it in provider order, and rows before the first known item stay
 * at the head. Stale and duplicate mask entries are ignored, and an empty mask leaves the provider
 * order untouched.
 */
internal fun orderLibraryItems(source: List<Any>, mask: List<String>): List<Any> {
    if (source.isEmpty() || mask.isEmpty()) return source
    val keys = source.map(::mediaRowKey)
    // A mask is generated from the rows that were loaded when the user committed it. If the source
    // now has fewer copies of a key than the mask, the extra source row is unknown, not dropped.
    val remaining = mask.groupingBy { it }.eachCount().toMutableMap()
    val known = HashSet<Int>(minOf(source.size, mask.size))
    keys.forEachIndexed { index, key ->
        val left = remaining[key] ?: 0
        if (left > 0) {
            known += index
            remaining[key] = left - 1
        }
    }
    if (known.isEmpty()) return source

    val bySlot = HashMap<String, ArrayDeque<Int>>()
    known.forEach { index -> bySlot.getOrPut(keys[index]) { ArrayDeque() }.add(index) }

    val head = mutableListOf<Any>()
    val after = HashMap<Int, MutableList<Any>>()
    var previousKnown: Int? = null
    source.forEachIndexed { index, item ->
        when {
            index in known -> previousKnown = index
            previousKnown != null -> after.getOrPut(previousKnown) { mutableListOf() }.add(item)
            else -> head += item
        }
    }

    val ordered = ArrayList<Any>(source.size)
    ordered.addAll(head)
    mask.forEach { key ->
        val index = bySlot[key]?.removeFirstOrNull() ?: return@forEach
        ordered += source[index]
        after[index]?.let(ordered::addAll)
    }
    return ordered
}

/** The list as drawn: the ordered source, cut to the page prefix the list currently shows. */
internal fun LibraryPage.orderedItems(mask: List<String>): List<Any> =
    orderLibraryItems(items, mask).take(visibleCount.coerceIn(0, items.size))

/** Moves one entry from [from] to [to] with the same clamping the list uses. */
internal fun moveLibraryOrder(keys: List<String>, from: Int, to: Int): List<String> {
    if (from !in keys.indices) return keys
    val target = to.coerceIn(0, keys.lastIndex)
    if (from == target) return keys
    return keys.toMutableList().apply { add(target, removeAt(from)) }
}

/**
 * The loaded saved orders for the active service and server, and the only writer of their file.
 *
 * Writes happen only on Done or Reset, not on every drag, and a failed write keeps the in-memory
 * order: persistence is best-effort, the current session's order is not.
 */
internal class LibraryOrderRepository(
    private val store: LibraryOrderStore,
    private val service: () -> ServiceId,
    private val serverAddress: () -> String?
) {
    private var orders: Map<LibraryOrderScope, List<String>> =
        runCatching { store.read() }
            .getOrDefault(emptyList())
            .associate { it.scope to it.keys }

    fun forFilter(filter: LibraryFilter): List<String> = orders[scope(filter)].orEmpty()

    /** The active service's orders, keyed by the category the screen shows. */
    fun forFilters(): Map<LibraryFilter, List<String>> = LibraryFilter.entries
        .mapNotNull { filter -> forFilter(filter).takeIf { it.isNotEmpty() }?.let { filter to it } }
        .toMap()

    fun save(filter: LibraryFilter, keys: List<String>) {
        val scope = scope(filter)
        val next = keys.distinct()
        orders = if (next.isEmpty()) orders - scope else orders + (scope to next)
        persist()
    }

    fun clear(filter: LibraryFilter) = save(filter, emptyList())

    /** Called on sign-out and account change: an order must never outlive the account that made it. */
    fun clearAll() {
        orders = emptyMap()
        persist()
    }

    private fun scope(filter: LibraryFilter) = LibraryOrderScope(service(), serverAddress(), filter)

    private fun persist() {
        runCatching {
            store.write(orders.map { (scope, keys) -> StoredLibraryOrder(scope, keys) })
        }.onFailure {
            Log.w(TAG, "Could not persist the library order", it)
        }
    }

    private companion object {
        const val TAG = "SidetrackLibraryOrder"
    }
}
