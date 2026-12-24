package com.figlock.android.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.ImportFailure
import uniffi.figlock_ffi.ImportPlan
import uniffi.figlock_ffi.ImportPreview
import uniffi.figlock_ffi.prepareImport

/** What the last step of an import did, for the screen to word. None of these carries text from the file. */
sealed interface ImportOutcome {
    data class Imported(
        val count: Int,
    ) : ImportOutcome

    /** Some chunks were added before one failed. */
    data class Stopped(
        val added: Int,
    ) : ImportOutcome

    /** Nothing was added: the vault could not be written. */
    data object NotWritten : ImportOutcome

    data class Refused(
        val failure: ImportFailure,
    ) : ImportOutcome

    data object Unreadable : ImportOutcome

    data object Failed : ImportOutcome
}

/**
 * Settings > Import: the person picks the source, then the file. The Rust core parses it and only counts and titles
 * come back for the preview; nothing reaches the vault until [confirm]. The same flow as the iPhone `ImportView`.
 */
class ImportModel(
    private val editor: VaultEditor,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    /** Called after items were added (also when an import stopped part way), so the Vault list shows them at once. */
    private val onAdded: suspend () -> Unit = {},
) {
    var source by mutableStateOf(ImportSource.Chrome)
        private set
    var preview by mutableStateOf<ImportPreview?>(null)
        private set
    var working by mutableStateOf(false)
        private set
    var outcome by mutableStateOf<ImportOutcome?>(null)
        private set
    private var plan: ImportPlan? = null

    fun chooseSource(chosen: ImportSource) {
        if (!working) source = chosen
    }

    /** A new file is about to be chosen. */
    fun startPicking() {
        outcome = null
    }

    /** Parse the picked file. [bytes] is null when it could not be read. Nothing is written. */
    suspend fun prepare(bytes: ByteArray?) {
        if (bytes == null) {
            outcome = ImportOutcome.Unreadable
            return
        }
        working = true
        outcome = null
        try {
            val made =
                withContext(worker) {
                    try {
                        prepareImport(source.wire, bytes)
                    } finally {
                        bytes.fill(0)
                    }
                }
            drop()
            plan = made
            preview = made.preview()
        } catch (failure: ImportFailure) {
            outcome = ImportOutcome.Refused(failure)
        } catch (_: Exception) {
            outcome = ImportOutcome.Failed
        } finally {
            working = false
        }
    }

    /** Add everything in the preview to the vault. */
    suspend fun confirm() {
        val ready = plan ?: return
        working = true
        outcome =
            try {
                ImportOutcome.Imported(withContext(worker) { editor.importItems(ready) })
            } catch (partial: ImportPartial) {
                ImportOutcome.Stopped(partial.added)
            } catch (_: EditException) {
                ImportOutcome.NotWritten
            } catch (_: Exception) {
                ImportOutcome.Failed
            } finally {
                working = false
            }
        drop()
        preview = null
        when (val result = outcome) {
            is ImportOutcome.Imported -> onAdded()
            is ImportOutcome.Stopped -> if (result.added > 0) onAdded()
            else -> Unit
        }
    }

    /** Back to choosing a source, nothing added. */
    fun cancel() {
        if (working) return
        drop()
        preview = null
        outcome = null
    }

    /** Drop the parsed items: they are wiped when the handle goes. */
    fun drop() {
        plan?.let { runCatching { it.close() } }
        plan = null
    }
}
