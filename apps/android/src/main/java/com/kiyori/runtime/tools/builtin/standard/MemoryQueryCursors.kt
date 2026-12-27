package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemorySearchConfig
import com.ai.assistance.operit.data.model.MemorySearchSort
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.sync.Mutex

/** An issued cursor tracks returned UUIDs for one live query. Named sets intentionally span queries. */
internal object MemoryQueryCursors {
    private const val PREFIX = "mq1_"
    private const val CAPACITY = 32
    data class Scope(val profile: String, val caller: String?)
    data class Selection(
        val query: String,
        val folder: String?,
        val kind: String?,
        val category: String?,
        val tags: Set<String>,
        val pinned: Boolean,
        val validOnly: Boolean,
        val visibility: MemoryLibraryPolicy.ArchiveVisibility,
        val asOf: Long?,
        val start: Long?,
        val end: Long?,
        val importance: Float?,
        val credibility: Float?,
        val threshold: Double,
        val sort: MemorySearchSort,
        val settings: MemorySearchConfig,
        val titleLocale: Locale? = if (sort == MemorySearchSort.TITLE) Locale.getDefault() else null,
    )

    class State(val id: String, val selection: Selection?) {
        val seenMemoryIds = mutableSetOf<String>()
        val lock = Mutex()
        var users = 0
        // The page mutex protects UUIDs. Publication must also serialize with eviction across pages.
        var published = false
            get() = synchronized(MemoryQueryCursors) { field }
            set(value) {
                synchronized(MemoryQueryCursors) { field = value }
            }
    }

    private val stores = mutableMapOf<Scope, LinkedHashMap<String, State>>()

    fun isIssuedCursor(snapshotId: String?): Boolean = snapshotId?.startsWith(PREFIX) == true

    @Synchronized
    fun peekSelection(scope: Scope, requested: String?): Selection? {
        if (!isIssuedCursor(requested)) return null
        return stores[scope]?.get(requested)?.selection
    }

    // Reserve before suspending for search. Never evict another request's in-flight cursor.
    @Synchronized
    fun acquire(scope: Scope, requested: String?, selection: Selection): Pair<State, Boolean> {
        val existing = requested?.let { stores[scope]?.get(it) }
        if (existing != null) {
            require(existing.selection == null || existing.selection == selection) {
                "SNAPSHOT_MISMATCH: query, filters, sort or settings changed. Omit snapshot_id to restart."
            }
            existing.users++
            return existing to false
        }
        require(requested?.startsWith(PREFIX) != true) {
            "SNAPSHOT_EXPIRED: unknown or expired cursor. Omit snapshot_id to restart."
        }
        val state = State(requested ?: PREFIX + UUID.randomUUID(), selection.takeIf { requested == null })
        stores.getOrPut(scope) { LinkedHashMap(CAPACITY, 0.75f, true) }[state.id] = state
        state.users++
        return state to true
    }

    @Synchronized
    fun release(scope: Scope, state: State) {
        val store = stores.getValue(scope)
        state.users--
        // Successful publications count as recent even if a slow search outlived 32 other calls.
        if (state.published) store[state.id] = state
        if (state.users == 0 && !state.published) {
            store.remove(state.id)
        }
        if (store.size > CAPACITY) {
            // Other in-flight first pages may still fail or be cancelled.
            var excess = store.values.count { it.published } - CAPACITY
            val iterator = store.values.iterator()
            while (excess > 0 && iterator.hasNext()) {
                val candidate = iterator.next()
                if (candidate.published && candidate.users == 0) {
                    iterator.remove()
                    excess--
                }
            }
        }
        if (store.isEmpty()) stores.remove(scope)
    }
}
