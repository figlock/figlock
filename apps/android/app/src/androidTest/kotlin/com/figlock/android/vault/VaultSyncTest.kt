package com.figlock.android.vault

import com.figlock.android.FolderDrive
import com.figlock.android.auth.KeystoreSealer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.StoreFailure
import uniffi.figlock_ffi.deleteRemotePhrase
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File

/** Two phones and one Drive (a folder): what one writes the other reads, and the failures are told apart. */
class VaultSyncTest {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated-test-password"

    private class Phone(
        val repo: VaultRepository,
        val drive: FolderDrive,
        val sync: VaultSync,
    ) {
        /** The op files already in this phone's session, as the vault browser keeps them. */
        val applied = mutableMapOf<String, Long>()

        /** An editor whose own writes count as applied, so they are not read back in. */
        fun editor(session: uniffi.figlock_ffi.VaultSession) =
            repo.editor(session) { path ->
                VaultLog.parse(path)?.let { (device, seq) -> if (seq > (applied[device] ?: 0L)) applied[device] = seq }
            }
    }

    private fun phone(name: String): Phone {
        val repo =
            VaultRepository(
                File(temp.root, "$name/vault"),
                KeyKeeper(File(temp.root, "$name/keys")) { KeystoreSealer("figlock-test-sealer", it) },
                "Phone $name",
                kdf = ::minimumKdfSettings,
            )
        val drive = FolderDrive(File(temp.root, "drive"), File(temp.root, "$name/state.properties"))
        val settings = SyncSettings(File(temp.root, "$name/settings.properties")).also { it.driveEnabled = true }
        return Phone(repo, drive, VaultSync(repo, { drive }, settings))
    }

    private fun titles(
        phone: Phone,
        session: uniffi.figlock_ffi.VaultSession,
    ): List<String> {
        val log = VaultLog(phone.repo.openStore())
        log.learnDevices(session)
        val report = log.apply(session, phone.applied)
        assertEquals("op files that failed to apply", emptyList<String>(), report.failed)
        return session
            .items(false)
            .items
            .map { VaultItem.of(it).title }
            .sorted()
    }

    private fun note(title: String) = ItemDraft.new(ItemKind.Note).copy(title = title).withValue("body", "x")

    @Test
    fun aNewVaultIsUploadedAndAnotherPhoneOpensItWithItsItems() {
        val a = phone("a")
        val pending = a.repo.startCreation(password)
        val secretKey = pending.secretKeyText()
        val sessionA = a.repo.commit(pending)
        a.editor(sessionA).create(note("From A"))
        val first = a.sync.run() as SyncResult.Done
        assertTrue("the first sync uploads", first.pushed > 0)
        assertTrue(File(temp.root, "drive/vault.json").exists())

        val b = phone("b")
        b.repo.openFromRemote(b.drive.remote(), b.drive.syncState())
        val sessionB = b.repo.unlock(password, secretKey)
        assertEquals(listOf("From A"), titles(b, sessionB))
    }

    @Test
    fun changesOnEitherPhoneMeetOnTheOther() {
        val a = phone("a")
        val pending = a.repo.startCreation(password)
        val secretKey = pending.secretKeyText()
        val sessionA = a.repo.commit(pending)
        a.editor(sessionA).create(note("From A"))
        a.sync.run()
        val b = phone("b")
        b.repo.openFromRemote(b.drive.remote(), b.drive.syncState())
        val sessionB = b.repo.unlock(password, secretKey)
        titles(b, sessionB)

        // Both change at the same time, before either has synced.
        a.editor(sessionA).create(note("Second from A"))
        b.editor(sessionB).create(note("From B"))
        assertTrue(b.sync.run() is SyncResult.Done)
        val back = a.sync.run() as SyncResult.Done
        assertTrue("A received B's change", back.pulled > 0)
        assertTrue(b.sync.run() is SyncResult.Done)

        val expected = listOf("From A", "From B", "Second from A")
        assertEquals(expected, titles(a, sessionA))
        assertEquals(expected, titles(b, sessionB))
    }

    @Test
    fun failuresAreToldApart() {
        val a = phone("a")
        a.repo.commit(a.repo.startCreation(password))
        a.drive.signedIn = false
        assertEquals(SyncResult.Problem(SyncProblem.SignIn), a.sync.run())
        a.drive.signedIn = true
        a.drive.failWith = StoreFailure.Unavailable()
        assertEquals(SyncResult.Problem(SyncProblem.Offline), a.sync.run())
        a.drive.failWith = StoreFailure.Unauthorized()
        assertEquals(SyncResult.Problem(SyncProblem.SignIn), a.sync.run())
    }

    @Test
    fun aDriveThatLostTheVaultNeedsAYesBeforeUploadingAgain() {
        val a = phone("a")
        a.repo.commit(a.repo.startCreation(password))
        assertTrue(a.sync.run() is SyncResult.Done)
        File(temp.root, "drive").deleteRecursively()
        assertEquals(SyncResult.Problem(SyncProblem.RemoteLost), a.sync.run())
        assertFalse("nothing was uploaded without the yes", File(temp.root, "drive/vault.json").exists())
        assertTrue(a.sync.run(confirmReupload = true) is SyncResult.Done)
        assertTrue(File(temp.root, "drive/vault.json").exists())
    }

    @Test
    fun aDriveWithAnotherVaultIsNeverMerged() {
        val a = phone("a")
        a.repo.commit(a.repo.startCreation(password))
        val other = phone("other")
        other.repo.commit(other.repo.startCreation(password))
        assertTrue(other.sync.run() is SyncResult.Done)
        assertEquals(SyncResult.Problem(SyncProblem.ForeignVault), a.sync.run())
        assertFalse("sync is off after a different vault was found", a.sync.enabled)
        assertFalse("and Google is signed out", a.drive.signedIn)
    }

    private fun driveFiles() = File(temp.root, "drive").walkTopDown().filter { it.isFile }.toList()

    @Test
    fun deletingTheDriveCopyNeedsThePhraseAndKeepsThePhonesVault() {
        val a = phone("a")
        a.repo.commit(a.repo.startCreation(password))
        assertTrue(a.sync.run() is SyncResult.Done)
        val before = driveFiles().size
        assertTrue(before > 0)

        assertEquals(DeleteResult.Problem(DeleteProblem.Failed), a.sync.deleteDriveCopy("delete everything"))
        assertEquals("nothing went without the phrase", before, driveFiles().size)
        assertTrue("sync is still on", a.sync.enabled)

        val deleted = a.sync.deleteDriveCopy(deleteRemotePhrase()) as DeleteResult.Deleted
        assertEquals(before, deleted.files)
        assertEquals("Drive holds nothing of the vault", emptyList<File>(), driveFiles())
        assertFalse("sync is off afterwards", a.sync.enabled)
        assertFalse("the sync state is forgotten", a.drive.syncState().syncedBefore())
        assertTrue("the phone keeps its vault", a.repo.status() is VaultStatus.Ready)
        assertTrue(a.drive.signedIn)
        assertEquals(SyncResult.Problem(SyncProblem.Failed), a.sync.run())
    }

    @Test
    fun theDriveCopyCanBeDeletedWithSyncAlreadyOffAndTheTypedPhraseIgnoresCaseAndSpaces() {
        val a = phone("a")
        a.repo.commit(a.repo.startCreation(password))
        assertTrue(a.sync.run() is SyncResult.Done)
        a.sync.enabled = false
        assertTrue(a.sync.deleteDriveCopy("  " + deleteRemotePhrase().uppercase() + " ") is DeleteResult.Deleted)
        assertEquals(emptyList<File>(), driveFiles())
    }

    @Test
    fun anotherVaultInDriveIsNeverDeleted() {
        val a = phone("a")
        a.repo.commit(a.repo.startCreation(password))
        val other = phone("other")
        other.repo.commit(other.repo.startCreation(password))
        assertTrue(other.sync.run() is SyncResult.Done)
        val before = driveFiles().map { "${it.name}:${it.length()}" }.sorted()
        assertEquals(
            DeleteResult.Problem(DeleteProblem.ForeignVault),
            a.sync.deleteDriveCopy(deleteRemotePhrase()),
        )
        assertEquals(before, driveFiles().map { "${it.name}:${it.length()}" }.sorted())
        assertTrue("sync stays on", a.sync.enabled)
    }

    @Test
    fun deletingFailuresAreToldApartAndDeleteNothing() {
        val a = phone("a")
        a.repo.commit(a.repo.startCreation(password))
        assertTrue(a.sync.run() is SyncResult.Done)
        val before = driveFiles().size
        a.drive.signedIn = false
        assertEquals(DeleteResult.Problem(DeleteProblem.SignIn), a.sync.deleteDriveCopy(deleteRemotePhrase()))
        a.drive.signedIn = true
        a.drive.failWith = StoreFailure.Unavailable()
        assertEquals(DeleteResult.Problem(DeleteProblem.Offline), a.sync.deleteDriveCopy(deleteRemotePhrase()))
        a.drive.failWith = StoreFailure.Unauthorized()
        assertEquals(DeleteResult.Problem(DeleteProblem.SignIn), a.sync.deleteDriveCopy(deleteRemotePhrase()))
        a.drive.failWith = null
        assertEquals(before, driveFiles().size)
        assertTrue(a.sync.enabled)
    }

    @Test
    fun anotherPhoneThatStillSyncsFindsTheVaultGoneAndMustAskBeforeUploadingAgain() {
        val a = phone("a")
        val pending = a.repo.startCreation(password)
        a.repo.commit(pending)
        assertTrue(a.sync.run() is SyncResult.Done)
        val b = phone("b")
        b.repo.openFromRemote(b.drive.remote(), b.drive.syncState())
        assertTrue(b.sync.run() is SyncResult.Done)
        assertTrue(a.sync.deleteDriveCopy(deleteRemotePhrase()) is DeleteResult.Deleted)
        assertEquals(SyncResult.Problem(SyncProblem.RemoteLost), b.sync.run())
        assertEquals("nothing was uploaded without the yes", emptyList<File>(), driveFiles())
    }

    @Test
    fun theBrowserShowsAPhoneThatJoinedElsewhereOnTheFirstReload() {
        val a = phone("a")
        val pending = a.repo.startCreation(password)
        val secretKey = pending.secretKeyText()
        val sessionA = a.repo.commit(pending)
        val browserA = VaultBrowser(sessionA, a.repo.log())
        a.sync.run()
        val b = phone("b")
        b.repo.openFromRemote(b.drive.remote(), b.drive.syncState())
        val sessionB = b.repo.unlock(password, secretKey)
        b.editor(sessionB).create(note("From B"))
        b.sync.run()
        a.sync.run()
        // A never saw phone B's device record before this pull: one reload has to be enough.
        kotlinx.coroutines.runBlocking { browserA.reload() }
        assertEquals(listOf("From B"), browserA.visible.map { it.title })
        assertTrue(browserA.loadFailures.isEmpty())
    }
}
