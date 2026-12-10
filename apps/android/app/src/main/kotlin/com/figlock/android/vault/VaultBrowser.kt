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

    /** Ids of items that failed to decrypt: shown as damaged, never dropped. */
    var damaged by mutableStateOf(0)
        private set

    /** Op files that could not be applied, by path. */
    var loadFailures by mutableStateOf<List<String>>(emptyList())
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
        val loaded =
            try {
                withContext(worker) {
                    val report = log.apply(session, applied, clock)
                    log.vaultJson()?.let { json -> bestEffort { session.noteVaultJson(json) } }
                    log.learnDevices(session)
                    val listing = session.items(false)
                    // Building the index is the slow part of the first search; do it now.
                    bestEffort { session.search("", clock().toULong(), 1u) }
                    Triple(report.failed, listing.items.map(VaultItem::of), listing.corruptIds.size)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loadFailures = listOf("The vault could not be read (${e::class.java.simpleName})")
                loading = false
                return
            }
        loadFailures = loaded.first
        all = loaded.second.sortedByDescending { it.updatedMs }
        byId = all.associateBy { it.id }
        damaged = loaded.third
        loading = false
        show(query)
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
