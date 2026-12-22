package com.figlock.android.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.VaultSession

/**
 * The list and search of the vault screens. Items are read once from the session and kept; a search asks the Rust
 * index (typo tolerant, domain aware) and maps the hits back to items, so no matching runs in Kotlin.
 */
class VaultBrowser(
    val session: VaultSession,
    private val log: VaultLog,
    private val clock: () -> Long = System::currentTimeMillis,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    /** What the list shows now: every live item, or the search hits, best first. */
    var visible by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    /** Every live item, whatever the search shows: for choosing what to export. */
    val liveItems: List<VaultItem> get() = all

    /** Deleted items, most recently changed first, for "Recently deleted". */
    var deleted by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    /** Ids of items that failed to decrypt: shown as damaged, never dropped. */
    var damaged by mutableStateOf(0)
        private set

    /** Op files that could not be applied, by path. */
    var loadFailures by mutableStateOf<List<String>>(emptyList())
        private set

    /** True when a load failed (a storage error, or the vault was locked while it ran). */
    var loadError by mutableStateOf(false)
        private set

    /** When the vault removed this phone, in Unix milliseconds, once a load has seen that. */
    var removedAtMs by mutableStateOf<Long?>(null)
        private set

    /** True until the first load finishes, so the list does not flash its empty state. */
    var loading by mutableStateOf(true)
        private set

    var query by mutableStateOf("")
        private set

    private var all = emptyList<VaultItem>()
    private var byId = emptyMap<String, VaultItem>()
    private val applied = mutableMapOf<String, Long>()

    /** Read new op files, then the item list, then build the search index, off the main thread. */
    suspend fun reload() {
        try {
            var removed: Long? = null
            val loaded =
                withContext(worker) {
                    // Devices first: the ops of a phone that joined elsewhere only verify once its record is known.
                    log.vaultJson()?.let { json -> bestEffort { session.noteVaultJson(json) } }
                    log.learnDevices(session)
                    val report = log.apply(session, applied, clock)
                    removed = runCatching { session.removedAtMs()?.toLong() }.getOrNull()
                    report.failed to read()
                }
            removed?.let { removedAtMs = it }
            loadFailures = loaded.first
            take(loaded.second)
            loadError = false
        } catch (_: Exception) {
            // A storage error, or the vault was locked while this ran: say so, keep what the list already shows.
            loadError = true
        } finally {
            loading = false
        }
        show(query)
    }

    /** Read the item list again without touching the op files: for after this device's own change. */
    suspend fun refresh() {
        try {
            take(withContext(worker) { read() })
            loadError = false
        } catch (_: Exception) {
            loadError = true
        }
        show(query)
    }

    /** The op file at [path] was written by this device and is already in the session: do not apply it again. */
    fun didWrite(path: String) {
        val (device, seq) = VaultLog.parse(path) ?: return
        if (seq > (applied[device] ?: 0L)) applied[device] = seq
    }

    private class Listing(
        val items: List<VaultItem>,
        val corrupt: Int,
    )

    private fun read(): Listing {
        val listing = session.items(true)
        // Building the index is the slow part of the first search; do it now.
        bestEffort { session.search("", clock().toULong(), 1u) }
        return Listing(listing.items.map(VaultItem::of), listing.corruptIds.size)
    }

    private fun take(listing: Listing) {
        val newestFirst = listing.items.sortedByDescending { it.updatedMs }
        all = newestFirst.filterNot { it.isDeleted }
        deleted = newestFirst.filter { it.isDeleted }
        byId = newestFirst.associateBy { it.id }
        damaged = listing.corrupt
    }

    /** Show the items that match [text]; an empty query shows every item, most recent first. */
    suspend fun search(text: String) {
        query = text
        show(text)
    }

    fun item(id: String): VaultItem? = byId[id]

    private suspend fun show(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            visible = all
            return
        }
        val ids = withContext(worker) { session.search(trimmed, clock().toULong(), SEARCH_LIMIT).map { it.id } }
        // A reload or a newer query may have landed while the search ran: only the latest query is shown.
        if (query.trim() == trimmed) visible = ids.mapNotNull { byId[it] }
    }

    companion object {
        const val SEARCH_LIMIT = 200u
    }
}
