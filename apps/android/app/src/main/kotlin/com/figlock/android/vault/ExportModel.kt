package com.figlock.android.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.VaultSession

/** What the last export said. */
enum class ExportMessage {
    /** The screen lock was not confirmed, so nothing was written. */
    NotConfirmed,

    /** The phone has no screen lock, so secrets cannot be exported. */
    NoScreenLock,

    Failed,
    Saved,
    SavedWithSecrets,
}

/**
 * Settings > Export: the vault as a JSON file for the person to save. Step one chooses the items, step two the options.
 * Secrets are left out unless the person asks and confirms the screen lock; the text exists only while the file is
 * written. The same flow as the iPhone `ExportView`.
 */
class ExportModel(
    private val session: VaultSession,
    private val browser: VaultBrowser,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    var selection by mutableStateOf(ExportSelection())
        private set
    var query by mutableStateOf("")
        private set
    var choosing by mutableStateOf(true)
        private set
    var includeSecrets by mutableStateOf(false)
        private set
    var includeDeleted by mutableStateOf(false)
        private set
    var working by mutableStateOf(false)
        private set
    var message by mutableStateOf<ExportMessage?>(null)
        private set

    /** Every live item, in the order the picker shows them. */
    val items: List<VaultItem> get() = browser.liveItems

    val visible: List<VaultItem> get() = ExportSelection.matching(items, query)

    fun search(text: String) {
        query = text
    }

    fun toggle(id: String) {
        selection = selection.toggled(id)
    }

    /** Select every item shown, or none when all of them already are. */
    fun toggleAll() {
        val shown = visible
        selection = if (selection.isAll(shown)) ExportSelection() else selection.allOf(shown)
    }

    fun continueToOptions() {
        if (selection.count == 0) return
        message = null
        choosing = false
    }

    fun changeItems() {
        message = null
        choosing = true
    }

    fun chooseSecrets(on: Boolean) {
        includeSecrets = on
        message = null
    }

    fun chooseDeleted(on: Boolean) {
        includeDeleted = on
        message = null
    }

    fun say(text: ExportMessage?) {
        message = text
    }

    /** The chosen items, and with the toggle on every deleted one: the file holds exactly these. */
    private fun ids(): List<String> =
        selection.ids.toList() + if (includeDeleted) browser.deleted.map { it.id } else emptyList()

    /** The file's bytes, or null when the core could not make them. The caller writes them and wipes them. */
    suspend fun render(): ByteArray? {
        working = true
        return try {
            withContext(worker) {
                runCatching { session.exportJson(includeSecrets, includeDeleted, ids()).toByteArray(Charsets.UTF_8) }
                    .getOrNull()
            }
        } finally {
            working = false
        }
    }

    /** The file was written (or not). */
    fun written(ok: Boolean) {
        message =
            when {
                !ok -> ExportMessage.Failed
                includeSecrets -> ExportMessage.SavedWithSecrets
                else -> ExportMessage.Saved
            }
    }
}
