package com.figlock.android.vault

import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.CommittedFile
import uniffi.figlock_ffi.FieldInput
import uniffi.figlock_ffi.FigLockException
import uniffi.figlock_ffi.ImportPlan
import uniffi.figlock_ffi.VaultSession

/**
 * Why a save did not happen. None of them says anything about the content, so a message built from it cannot leak a
 * secret.
 */
enum class EditFailure {
    /** The core refused the change: a value over its limit, too many fields, a field the item type does not have. */
    Rejected,

    /** The change could not be written to this phone's vault folder. Nothing was changed. */
    Storage,

    /** The item is no longer in the vault. */
    Missing,

    /** This device was removed from the vault, so nothing it writes would be accepted. */
    Removed,
}

class EditException(
    val failure: EditFailure,
) : Exception(failure.name)

/** An import that stopped part way: [added] items are in the vault, the rest are not. */
class ImportPartial(
    val added: Int,
    val failure: EditFailure,
) : Exception("import stopped after $added items")

/**
 * Creates, edits, deletes and restores items. Every change goes through the core ([VaultSession]), is committed as one
 * op file and written to the local vault folder, where the sync engine picks it up (FIG-184). A failure at any step
 * leaves the session as it was: the edits are dropped and the commit is taken back, so the list always shows what is
 * stored. The same flow as the iOS `VaultEditor`.
 */
class VaultEditor(
    private val session: VaultSession,
    private val store: BlobStoreFfi,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Called with the path of every op file that reached the vault folder, so a reload does not apply it again. */
    private val onWritten: (String) -> Unit = {},
) {
    /** Add the item. Returns its id. */
    fun create(draft: ItemDraft): String =
        perform { stamp ->
            val fields = draft.newItemFields().map { FieldInput(it.first, it.second) }
            listOf(session.addItem(draft.kind.wire, VAULT_NAME, fields, stamp))
        }.first()

    /** Write what changed in [draft] against the item it was made from. Nothing is written when nothing changed. */
    fun update(draft: ItemDraft) {
        val original = draft.original ?: throw EditException(EditFailure.Missing)
        val changes = draft.changes()
        if (changes.isEmpty()) return
        perform { stamp ->
            for (change in changes) session.setField(original.id, change.name, change.value, stamp)
            listOf(original.id)
        }
    }

    fun delete(id: String) {
        perform { stamp ->
            session.deleteItem(id, stamp)
            listOf(id)
        }
    }

    fun restore(id: String) {
        perform { stamp ->
            session.restoreItem(id, stamp)
            listOf(id)
        }
    }

    /**
     * Add the items of [plan] to the vault a chunk at a time, one op file per chunk, so a huge file never makes one
     * giant commit. Returns how many were added. If a chunk fails after others were added the earlier chunks stay and
     * [ImportPartial] says how many; if the first fails the [EditException] says why.
     */
    fun importItems(
        plan: ImportPlan,
        chunk: Int = IMPORT_CHUNK,
    ): Int {
        var added = 0
        while (true) {
            val ids =
                try {
                    perform { stamp -> plan.addNext(session, chunk.toUInt(), stamp) }
                } catch (failure: EditException) {
                    if (added > 0) throw ImportPartial(added, failure.failure)
                    throw failure
                }
            if (ids.isEmpty()) return added
            added += ids.size
        }
    }

    /** Run the edits, commit them as one op file and store it. A failure at any step leaves the session as it was. */
    private fun perform(work: (ULong) -> List<String>): List<String> {
        val stamp = clock().toULong()
        val ids =
            try {
                work(stamp)
            } catch (failure: FigLockException) {
                bestEffort { session.discardPending() }
                throw EditException(
                    if (failure is FigLockException.DeviceRemoved) EditFailure.Removed else EditFailure.Rejected,
                )
            }
        val file: CommittedFile? =
            try {
                session.commit()
            } catch (_: FigLockException) {
                bestEffort { session.discardPending() }
                throw EditException(EditFailure.Rejected)
            }
        if (file == null) return ids
        try {
            store.putNew(file.path, file.bytes)
        } catch (_: Exception) {
            // The file is not stored: take the commit back and drop the edits, so the list shows what is stored.
            bestEffort { session.rollbackCommit() }
            bestEffort { session.discardPending() }
            throw EditException(EditFailure.Storage)
        }
        bestEffort { session.confirmCommit() }
        onWritten(file.path)
        return ids
    }

    companion object {
        /** The vault name items are created in. Vaults beyond the first are not offered on the phone yet. */
        const val VAULT_NAME = "personal"

        /** Items per op file when importing. */
        const val IMPORT_CHUNK = 100
    }
}
