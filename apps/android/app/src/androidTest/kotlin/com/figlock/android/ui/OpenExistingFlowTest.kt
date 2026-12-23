package com.figlock.android.ui

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextClearance
import com.figlock.android.FolderDrive
import com.figlock.android.auth.KeystoreSealer
import com.figlock.android.vault.ItemDraft
import com.figlock.android.vault.ItemKind
import com.figlock.android.vault.KeyKeeper
import com.figlock.android.vault.VaultRepository
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File

/** "Open an existing vault" through the screens, with a folder standing in for Google Drive. */
class OpenExistingFlowTest : AppFlowTest() {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated password drive"

    private fun folderDrive(name: String) = FolderDrive(File(temp.root, name), File(temp.root, "state.properties"))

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
        app.overrideDrive(folderDrive("drive"))
        launch()
        waitForText("Open an existing vault")
        click("Open an existing vault")
        waitForText("FigLock found your vault in Google Drive.")
        click("Open this vault")
        waitForText("Enter your password")
        typeInto(0, secretKey)
        typeInto(1, password)
        click("Unlock")
        waitForText("Drive Note")
        assertSyncIsOn()
    }

    @Test
    fun storageWithoutAVaultSaysSoAndGoesBack() {
        app.overrideDrive(folderDrive("empty-drive"))
        launch()
        waitForText("Open an existing vault")
        click("Open an existing vault")
        waitForText("found no vault in that Google Drive")
        click("Back")
        waitForText("Create a new vault")
        assertTrue(compose.onAllNodesWithText("Enter your password").fetchSemanticsNodes().isEmpty())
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
        app.overrideDrive(folderDrive("drive"))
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
            waitForText("That password is not right. Try again.")
            compose.onAllNodes(hasSetTextAction())[1].performTextClearance()
            typeInto(1, retryWith)
            click("Ask to join")
        }
        waitForText("Paired Note")
        assertSyncIsOn()
    }

    /** Joining or opening from Drive is the person's choice of Drive, so sync is on without a trip to Settings. */
    private fun assertSyncIsOn() {
        var found: AppViewModel? = null
        scenario!!.onActivity { found = it.model }
        assertTrue(app.syncSettings.driveEnabled)
        assertTrue("the screens still show sync as off", found!!.syncEnabled)
    }

    @Test
    fun aNewVaultCreatedFromAnEmptyDriveIsUploadedThere() {
        app.overrideDrive(folderDrive("new-drive"))
        launch()
        waitForText("Open an existing vault")
        click("Open an existing vault")
        waitForText("found no vault in that Google Drive")
        click("Create a new vault and keep it in this Drive")
        waitForText("Choose a password")
        finishCreation(password)
        compose.waitUntil(60_000) { File(temp.root, "new-drive/vault.json").exists() }
        assertTrue(app.syncSettings.driveEnabled)
    }
}
