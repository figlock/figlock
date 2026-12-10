package com.figlock.android.ui

import android.content.Intent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextClearance
import com.figlock.android.auth.DriveAccess
import com.figlock.android.auth.KeystoreSealer
import com.figlock.android.auth.SignInFailure
import com.figlock.android.vault.FileSyncState
import com.figlock.android.vault.ItemDraft
import com.figlock.android.vault.ItemKind
import com.figlock.android.vault.KeyKeeper
import com.figlock.android.vault.VaultRepository
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.FolderStore
import uniffi.figlock_ffi.SyncStateStore
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File

/** "Open an existing vault" through the screens, with a folder standing in for Google Drive. */
class OpenExistingFlowTest : AppFlowTest() {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated password drive"

    /** A Drive that is already signed in and holds [folder]. */
    private inner class FolderDrive(
        private val folder: File,
    ) : DriveAccess {
        override val configured = true
        override val signedIn = true

        override fun authorizationIntent() = Intent()

        override fun complete(
            result: Intent?,
            onDone: (SignInFailure?) -> Unit,
        ) = onDone(null)

        override fun remote(): BlobStoreFfi = FolderStore.open(folder.also { it.mkdirs() }.path)

        override fun syncState(): SyncStateStore = FileSyncState(File(temp.root, "state.properties"))

        override fun signOut() {}
    }

    @After
    fun backToGoogle() = app.overrideDrive(null)

    private fun vaultInDrive(): String {
        val source =
            VaultRepository(
                File(temp.root, "drive"),
                KeyKeeper(File(temp.root, "source-keys")) { KeystoreSealer("figlock-test-sealer", it) },
                "Source",
                kdf = ::minimumKdfSettings,
            )
        val pending = source.startCreation(password)
        val secretKey = pending.secretKeyText()
        val session = source.commit(pending)
        source.editor(session) {}.create(ItemDraft.new(ItemKind.Note).copy(title = "Drive Note").withValue("body", "x"))
        return secretKey
    }

    @Test
    fun aVaultInDriveIsFoundDownloadedAndUnlockedWithThePasswordAndSecretKey() {
        val secretKey = vaultInDrive()
        app.overrideDrive(FolderDrive(File(temp.root, "drive")))
        launch()
        waitForText("Open an existing vault")
        click("Open an existing vault")
        waitForText("FigLock found your vault in Google Drive.")
        click("Open this vault")
        waitForText("Unlock FigLock")
        typeInto(0, password)
        typeInto(1, secretKey)
        click("Unlock")
        waitForText("Drive Note")
    }

    @Test
    fun storageWithoutAVaultSaysSoAndGoesBack() {
        app.overrideDrive(FolderDrive(File(temp.root, "empty-drive")))
        launch()
        waitForText("Open an existing vault")
        click("Open an existing vault")
        waitForText("found no vault in that Google Drive")
        click("Back")
        waitForText("Create a vault")
        assertTrue(compose.onAllNodesWithText("Unlock FigLock").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aPhoneJoinsWithAPairingCodeAndOpensTheVault() = joinTyping(password)

    @Test
    fun aWrongPasswordCanBeRetriedWithTheSameCode() = joinTyping("not the password at all", retryWith = password)

    private fun joinTyping(
        typed: String,
        retryWith: String? = null,
    ) {
        val source =
            VaultRepository(
                File(temp.root, "drive"),
                KeyKeeper(File(temp.root, "source-keys")) { KeystoreSealer("figlock-test-sealer", it) },
                "Source",
                kdf = ::minimumKdfSettings,
            )
        val pending = source.startCreation(password)
        val secretKey = pending.secretKeyText()
        val session = source.commit(pending)
        source
            .editor(
                session,
            ) {}
            .create(ItemDraft.new(ItemKind.Note).copy(title = "Paired Note").withValue("body", "x"))
        val remote = source.openStore()
        val invite = session.createInvite(System.currentTimeMillis().toULong())
        remote.putNew(invite.inv.path, invite.inv.bytes)
        app.overrideDrive(FolderDrive(File(temp.root, "drive")))
        launch()
        waitForText("Open an existing vault")
        click("Open an existing vault")
        waitForText("FigLock found your vault in Google Drive.")
        click("Join with a pairing code")
        waitForText("Pairing code")
        typeInto(0, invite.code)
        typeInto(1, typed)
        click("Ask to join")
        waitForText("Waiting for approval")
        // The trusted phone sees the request and approves it.
        val request = remote.get(invite.handle.requestPath())
        invite.handle.openRequest(request, System.currentTimeMillis().toULong())!!
        val files = invite.handle.approve(session, secretKey, System.currentTimeMillis().toULong())
        remote.putReplace(files.record.path, files.record.bytes)
        remote.putNew(files.response.path, files.response.bytes)
        files.remove.forEach(remote::delete)
        if (retryWith != null) {
            waitForText("Could not join. The password may be wrong, or the answer is not valid.")
            compose.onAllNodes(hasSetTextAction())[1].performTextClearance()
            typeInto(1, retryWith)
            click("Ask to join")
        }
        waitForText("Paired Note")
    }
}
