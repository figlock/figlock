package com.figlock.android.vault

import com.figlock.android.auth.KeystoreSealer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.VaultSession
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File

/** Changes are committed as op files in the vault folder, survive a reopen, and a failed write changes nothing. */
class VaultEditorTest {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated-test-password"

    private fun repository() =
        VaultRepository(
            File(temp.root, "vault"),
            KeyKeeper(File(temp.root, "keys")) { KeystoreSealer("figlock-test-sealer", it) },
            "Test phone",
            kdf = ::minimumKdfSettings,
        )

    private fun openNewVault(repo: VaultRepository) = repo.commit(repo.startCreation(password))

    private fun draft(title: String) =
        ItemDraft
            .new(ItemKind.Login)
            .copy(title = title)
            .withValue("username", "ada")
            .withValue("password", "generated-secret")

    /** Reopen the vault from disk as a new process would, applying the op files. */
    private fun reopenSession(repo: VaultRepository): VaultSession {
        val session = repo.unlock(password)
        VaultLog(uniffi.figlock_ffi.FolderStore.open(File(temp.root, "vault").path)).apply(session, mutableMapOf())
        return session
    }

    private fun reopen(repo: VaultRepository): List<VaultItem> =
        reopenSession(repo).items(true).items.map(VaultItem::of)

    @Test
    fun aCreatedItemIsWrittenAsAnOpFileAndSurvivesAReopen() {
        val repo = repository()
        val session = openNewVault(repo)
        val written = mutableListOf<String>()
        val editor = repo.editor(session) { written += it }
        val id = editor.create(draft("Example Mail"))
        assertEquals(1, written.size)
        assertTrue("an op file under log/", written.single().startsWith("log/"))
        assertTrue(File(temp.root, "vault/${written.single()}").exists())
        val items = reopen(repo)
        assertEquals(listOf(id), items.map { it.id })
        assertEquals("Example Mail", items.single().title)
        assertEquals(listOf("password"), items.single().secretFields)
    }

    @Test
    fun theOpFileHoldsNoPlainText() {
        val repo = repository()
        val session = openNewVault(repo)
        repo.editor(session) {}.create(draft("Distinct Title Value"))
        val everything =
            temp.root
                .walkTopDown()
                .filter {
                    it.isFile
                }.map { it.readBytes().toString(Charsets.ISO_8859_1) }
                .toList()
        assertTrue(everything.none { "Distinct Title Value" in it || "generated-secret" in it })
    }

    @Test
    fun anEditChangesOnlyWhatChangedAndAnUntouchedEditWritesNoFile() {
        val repo = repository()
        val session = openNewVault(repo)
        val written = mutableListOf<String>()
        val editor = repo.editor(session) { written += it }
        val id = editor.create(draft("Example Mail"))
        val item = VaultItem.of(session.items(false).items.single())
        editor.update(ItemDraft.editing(item))
        assertEquals("nothing changed, nothing written", 1, written.size)
        editor.update(ItemDraft.editing(item).copy(title = "Renamed"))
        assertEquals(2, written.size)
        val items = reopen(repo)
        assertEquals("Renamed", items.single { it.id == id }.title)
        assertEquals("generated-secret", reopenSession(repo).revealField(id, "password"))
    }

    @Test
    fun deletedItemsComeBackWhenRestored() {
        val repo = repository()
        val session = openNewVault(repo)
        val editor = repo.editor(session) {}
        val id = editor.create(draft("Example Mail"))
        editor.delete(id)
        assertTrue(reopen(repo).single().isDeleted)
        editor.restore(id)
        assertFalse(reopen(repo).single().isDeleted)
    }

    @Test
    fun aFailedWriteLeavesTheSessionAndTheFolderAsTheyWere() {
        val repo = repository()
        val session = openNewVault(repo)
        val failing = FailingStore(uniffi.figlock_ffi.FolderStore.open(File(temp.root, "vault").path))
        val editor = VaultEditor(session, failing)
        failing.failWrites = true
        try {
            editor.create(draft("Never Stored"))
            fail("the save must report the failure")
        } catch (failure: EditException) {
            assertEquals(EditFailure.Storage, failure.failure)
        }
        assertTrue("the list shows what is stored", session.items(true).items.isEmpty())
        assertFalse(File(temp.root, "vault/log").walkTopDown().any { it.isFile })
        // The edit can be tried again once storage works.
        failing.failWrites = false
        editor.create(draft("Stored Now"))
        assertEquals(listOf("Stored Now"), reopen(repo).map { it.title })
    }

    @Test
    fun aValueTheCoreRefusesIsReportedAsRejectedAndChangesNothing() {
        val repo = repository()
        val session = openNewVault(repo)
        val editor = repo.editor(session) {}
        try {
            editor.create(draft("Too Big").withValue("username", "x".repeat(2_000_000)))
            fail("a 2 MB value must be refused")
        } catch (failure: EditException) {
            assertEquals(EditFailure.Rejected, failure.failure)
        }
        assertTrue(session.items(true).items.isEmpty())
        assertNotNull(editor.create(draft("Fine After")))
    }

    /** A store that can be told to fail writes, to prove nothing half done is left behind. */
    private class FailingStore(
        private val real: BlobStoreFfi,
    ) : BlobStoreFfi by real {
        var failWrites = false

        override fun putNew(
            path: String,
            bytes: ByteArray,
        ) {
            if (failWrites) throw IllegalStateException("disk full")
            real.putNew(path, bytes)
        }
    }

    @Test
    fun aDocumentFileOfTheLargestSizeSurvivesAReopenByteForByte() {
        val repo = repository()
        val session = openNewVault(repo)
        val bytes = ByteArray(ItemDraft.MAX_FILE_BYTES) { (it * 31).toByte() }
        val base = ItemDraft.new(ItemKind.Document).copy(title = "Big Scan")
        val picked = base.attach(DraftFile(base.newFileId(), "scan.bin", "application/octet-stream", bytes))
        assertEquals(null, picked.second)
        val id = repo.editor(session) {}.create(picked.first)
        val reopened = reopenSession(repo)
        val item =
            reopened
                .items(false)
                .items
                .map(VaultItem::of)
                .single { it.id == id }
        val file = item.files.single()
        assertEquals("scan.bin", file.name)
        assertEquals(listOf(file.dataField), item.secretFields)
        val back =
            java.util.Base64
                .getDecoder()
                .decode(reopened.revealField(id, file.dataField))
        assertTrue(bytes.contentEquals(back))
    }

    @Test
    fun removingAFileOfADocumentRemovesItsData() {
        val repo = repository()
        val session = openNewVault(repo)
        val editor = repo.editor(session) {}
        val base = ItemDraft.new(ItemKind.Document).copy(title = "Two Files")
        val a = base.attach(DraftFile("aaaaaaaa", "a.txt", "text/plain", byteArrayOf(1, 2, 3))).first
        val both = a.attach(DraftFile("bbbbbbbb", "b.txt", "text/plain", byteArrayOf(4, 5))).first
        val id = editor.create(both)
        val stored = VaultItem.of(session.items(false).items.single())
        assertEquals(listOf("aaaaaaaa", "bbbbbbbb"), stored.files.map { it.id })
        editor.update(ItemDraft.editing(stored).let { it.copy(files = it.files.filter { f -> f.id == "bbbbbbbb" }) })
        val after = reopen(repo).single { it.id == id }
        assertEquals(listOf("bbbbbbbb"), after.files.map { it.id })
        assertEquals(listOf("file/bbbbbbbb/data"), after.secretFields)
    }
}
