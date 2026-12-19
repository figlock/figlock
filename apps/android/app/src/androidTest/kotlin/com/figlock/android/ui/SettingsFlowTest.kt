package com.figlock.android.ui

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.figlock.android.FolderDrive
import com.figlock.android.auth.KeystoreSealer
import com.figlock.android.vault.BiometricGate
import com.figlock.android.vault.GateResult
import com.figlock.android.vault.KeyKeeper
import com.figlock.android.vault.QuickUnlock
import com.figlock.android.vault.SyncSettings
import com.figlock.android.vault.VaultRepository
import com.figlock.android.vault.VaultStatus
import com.figlock.android.vault.VaultSync
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.deleteRemotePhrase
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File
import javax.crypto.Cipher

/** The Settings tab, the Security and Sync pages, through the real activity and the real core. */
class SettingsFlowTest : AppFlowTest() {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated password settings"
    private val driveFolder by lazy { File(temp.root, "drive") }

    @After
    fun dropTheStandIn() {
        app.overrideDrive(null)
        app.overrideQuickUnlock(null)
    }

    /** Fingerprint unlock with a key that needs no sensor, and a prompt that approves unless told otherwise. */
    private class FakeGate(
        var next: () -> GateResult? = { null },
    ) : BiometricGate {
        var enrolled = true

        override fun available() = enrolled

        override suspend fun authenticate(cipher: Cipher): GateResult = next() ?: GateResult.Passed(cipher)
    }

    private fun standInForSensor(gate: FakeGate = FakeGate()): FakeGate {
        app.overrideQuickUnlock(QuickUnlock(File(temp.root, "quick"), "figlock-quick-ui-test", authRequired = false))
        return gate
    }

    private fun typePassword(text: String) =
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput(text)

    private fun standInForDrive(signedIn: Boolean = true) =
        FolderDrive(
            driveFolder,
            File(temp.root, "state.properties"),
            signedIn,
            accountEmail = "reader@example.test".takeIf { signedIn },
        ).also { app.overrideDrive(it) }

    private fun model(): AppViewModel {
        var found: AppViewModel? = null
        scenario!!.onActivity { found = it.model }
        return found!!
    }

    private fun shown(text: String) =
        compose
            .onAllNodes(
                hasText(text, substring = true) or hasContentDescription(text, substring = true),
            ).fetchSemanticsNodes()
            .isNotEmpty()

    private fun driveListing() = driveFiles().map { "${it.relativeTo(driveFolder).path}:${it.length()}" }.sorted()

    private fun driveFiles() = driveFolder.walkTopDown().filter { it.isFile }.toList()

    private fun openSettings() {
        waitForText("Settings")
        click("Settings")
        waitForText("This vault")
    }

    private fun back() = scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun theTabsMoveBetweenTheVaultAndSettingsAndBackGoesUpOneStep() {
        launch()
        createVault(password)
        openSettings()
        assertEquals(SettingsPage.Main, model().settingsPage)
        click("Vault")
        waitForText("Your vault is empty")
        assertNull(model().settingsPage)
        openSettings()
        click("Security")
        waitForText("Secret Key")
        back()
        waitForText("This vault")
        back()
        waitForText("Your vault is empty")
        assertNull(model().settingsPage)
    }

    @Test
    fun lockingFromSettingsClosesTheVaultAndSettings() {
        launch()
        createVault(password)
        openSettings()
        compose.onNode(hasText("Lock") and hasClickAction()).performScrollTo().performClick()
        compose.waitUntil(15_000) { model().screen == Screen.Unlock }
        assertNull(model().settingsPage)
        assertNull(model().openSession)
    }

    @Test
    fun securityOffersTheSecretKeyPdfWhileThePhoneKeepsTheKeyAndSaysSoWhenItDoesNot() {
        launch()
        createVault(password)
        openSettings()
        click("Security")
        waitForText("Download a new copy")
        assertTrue(shown("Print"))
        assertFalse("the key is never offered for copying", shown("Copy"))
        val vault = app.vault
        val id = (vault.status() as VaultStatus.Ready).vaultId
        back()
        waitForText("This vault")
        KeyKeeper(File(app.noBackupFilesDir, "keys")) { KeystoreSealer("figlock-secret-wrap", it) }.forgetSecretKey(id)
        click("Security")
        waitForText("does not keep your Secret Key")
        assertFalse(shown("Download a new copy"))
    }

    @Test
    fun syncShowsThatTheVaultIsOnlyOnThePhoneAndTurnsOnAndStopsWithoutDeletingAnything() {
        standInForDrive()
        launch()
        createVault(password)
        openSettings()
        assertTrue(shown("This phone only"))
        click("Sync")
        waitForText("only on this phone")
        click("Sync to Google Drive")
        waitForText("Stop syncing here")
        assertTrue(app.sync.enabled)
        compose.waitUntil(60_000) { File(driveFolder, "vault.json").exists() }
        val uploaded = driveFiles().size
        click("Stop syncing here")
        waitForText("Stopped syncing")
        assertFalse(app.sync.enabled)
        assertEquals("the Drive copy stays", uploaded, driveFiles().size)
        waitForText("only on this phone")
    }

    /** FIG-404: another phone's vault is already in the Drive this phone turns sync on for. */
    private fun putAnotherVaultInDrive() {
        val repo =
            VaultRepository(
                File(temp.root, "other/vault"),
                KeyKeeper(File(temp.root, "other/keys")) { KeystoreSealer("figlock-test-sealer-other", it) },
                "Other phone",
                kdf = ::minimumKdfSettings,
            )
        repo.commit(repo.startCreation("another generated password"))
        val drive = FolderDrive(driveFolder, File(temp.root, "other/state.properties"))
        val settings = SyncSettings(File(temp.root, "other/settings.properties")).also { it.driveEnabled = true }
        VaultSync(repo, { drive }, settings).run()
        assertTrue(File(driveFolder, "vault.json").exists())
    }

    @Test
    fun turningOnSyncForADriveWithAnotherVaultSaysSoAndKeepsBothVaultsUntouched() {
        standInForDrive()
        putAnotherVaultInDrive()
        val before = driveListing()
        launch()
        createVault(password)
        openSettings()
        click("Sync")
        waitForText("only on this phone")
        click("Sync to Google Drive")
        waitForText("so sync is off")
        assertFalse("sync was turned off", app.sync.enabled)
        assertFalse("and Google is signed out", app.drive.signedIn)
        assertFalse(shown("Stop syncing here"))
        assertFalse(shown("Sync now"))
        assertFalse("the other vault in Drive is never offered for deletion", shown("Delete from Google Drive"))
        assertEquals("nothing was merged into Drive", before, driveListing())
        back()
        click("Vault")
        waitForText("Sync to Google Drive")
        assertFalse("the vault list does not repeat it", shown("holds a different vault"))
        click("Settings")
        click("Sync")
        waitForText("only on this phone")
        assertFalse("the Sync page says it once", shown("holds a different vault"))
        assertEquals("still nothing merged", before, driveListing())
    }

    @Test
    fun aVaultOnlyOnThePhoneOffersNoDeleteFromGoogleDrive() {
        standInForDrive(signedIn = false)
        launch()
        createVault(password)
        openSettings()
        click("Sync")
        waitForText("only on this phone")
        assertFalse(shown("Delete from Google Drive"))
    }

    @Test
    fun deletingTheDriveCopyWaitsForThePhraseThenEmptiesDriveAndTurnsSyncOff() {
        standInForDrive()
        launch()
        createVault(password)
        app.sync.enabled = true
        model().requestSync()
        compose.waitUntil(60_000) { File(driveFolder, "vault.json").exists() }
        openSettings()
        click("Sync")
        waitForText("The copy in Google Drive")
        compose
            .onNode(
                hasText("Delete from Google Drive") and hasClickAction() and !hasAnyAncestor(isDialog()),
            ).performClick()
        waitForText("Your other devices keep their copies")
        val delete =
            compose.onNode(hasText("Delete from Google Drive") and hasClickAction() and hasAnyAncestor(isDialog()))
        delete.assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("delete my vault")
        delete.assertIsNotEnabled()
        assertTrue(driveFiles().isNotEmpty())
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput(deleteRemotePhrase().uppercase())
        compose.waitUntil(10_000) { model().deleteDriveConfirmed }
        delete.assertIsEnabled()
        delete.performClick()
        waitForText("Deleted from Google Drive. Sync is off")
        assertEquals(emptyList<File>(), driveFiles())
        assertFalse(app.sync.enabled)
        assertTrue("the vault stays on the phone", app.vault.status() is VaultStatus.Ready)
        assertTrue(app.drive.signedIn)
    }

    @Test
    fun aDriveThatCannotBeReachedKeepsTheQuestionOpenWithAReason() {
        val drive = standInForDrive()
        launch()
        createVault(password)
        app.sync.enabled = true
        model().requestSync()
        compose.waitUntil(60_000) { File(driveFolder, "vault.json").exists() }
        drive.failWith = uniffi.figlock_ffi.StoreFailure.Unavailable()
        openSettings()
        click("Sync")
        waitForText("The copy in Google Drive")
        compose
            .onNode(
                hasText("Delete from Google Drive") and hasClickAction() and !hasAnyAncestor(isDialog()),
            ).performClick()
        waitForText("Your other devices keep their copies")
        compose.onNode(hasSetTextAction()).performTextInput(deleteRemotePhrase())
        compose.waitUntil(10_000) { model().deleteDriveConfirmed }
        compose
            .onNode(
                hasText("Delete from Google Drive") and hasClickAction() and hasAnyAncestor(isDialog()),
            ).performClick()
        waitForText("could not reach Google Drive")
        assertTrue(app.sync.enabled)
        drive.failWith = null
        assertTrue(driveFiles().isNotEmpty())
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(10_000) { model().deleteDriveTyped == null }
    }

    @Test
    fun theSecretKeyIsMaskedUntilShownMasksAgainOnRequestAndWhenLeavingThePage() {
        launch()
        val key = createVault(password)
        openSettings()
        click("Security")
        waitForText("Download a new copy")

        fun keyText(description: String) =
            compose
                .onNode(
                    androidx.compose.ui.test
                        .hasContentDescription(description),
                ).fetchSemanticsNode()
                .config
                .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)!!
                .joinToString("")
        assertFalse("masked at first", keyText("Secret Key, hidden").contains(key.takeLast(4)))
        clickCd("Show")
        waitForText("Hide")
        assertEquals("the key as drawn when it was created", key, keyText("Secret Key"))
        clickCd("Hide")
        compose.waitUntil(10_000) { !model().keyReveal.isShown(SECRET_KEY_FIELD) }
        clickCd("Show")
        waitForText("Hide")
        back()
        waitForText("This vault")
        click("Security")
        waitForText("Download a new copy")
        assertFalse("leaving the page masks it", model().keyReveal.isShown(SECRET_KEY_FIELD))
        clickCd("Show")
        compose.waitUntil(20_000) { !model().keyReveal.isShown(SECRET_KEY_FIELD) }
    }

    @Test
    fun theSyncPageNamesTheGoogleAccountWhetherOrNotSyncIsOn() {
        standInForDrive().accountEmail = "ada@example.test"
        launch()
        createVault(password)
        openSettings()
        click("Sync")
        waitForText("Signed in as ada@example.test.")
        click("Sync to Google Drive")
        waitForText("ada@example.test - ")
        assertFalse(shown("Signed in as"))
    }

    @Test
    fun fingerprintUnlockTurnsOnFromSecurityAfterThePasswordAndOpensTheVaultAfterALock() {
        val gate = standInForSensor()
        launch()
        createVault(password)
        scenario!!.onActivity { it.model.gate = gate }
        openSettings()
        click("Biometric unlock")
        waitForText("Unlock with fingerprint")
        click("Unlock with fingerprint")
        waitForText("Enter your password once")
        typePassword("not the password")
        compose.onNode(hasText("Continue") and hasClickAction()).performClick()
        waitForText("is not right")
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextClearance()
        typePassword(password)
        compose.onNode(hasText("Continue") and hasClickAction()).performClick()
        waitForText("Fingerprint unlock is on.")
        assertTrue(model().quickOn)

        back()
        waitForText("This vault")
        compose.onNode(hasText("Lock") and hasClickAction()).performScrollTo().performClick()
        compose.waitUntil(15_000) { model().screen == Screen.Unlock }
        // No password typed: the prompt starts by itself and opens the vault.
        compose.waitUntil(30_000) { model().screen == Screen.Home }
        assertTrue(model().openSession != null)
    }

    @Test
    fun aSensorLockoutEndsFingerprintUnlockSaysWhyAndThePasswordStillOpens() {
        val gate = standInForSensor()
        launch()
        createVault(password)
        scenario!!.onActivity { it.model.gate = gate }
        openSettings()
        click("Biometric unlock")
        click("Unlock with fingerprint")
        typePassword(password)
        compose.onNode(hasText("Continue") and hasClickAction()).performClick()
        waitForText("Fingerprint unlock is on.")
        back()
        waitForText("This vault")
        gate.next = { GateResult.LockedOut }
        compose.onNode(hasText("Lock") and hasClickAction()).performScrollTo().performClick()
        waitForText("Fingerprint failed too often")
        assertFalse(model().quickOn)
        compose.onNode(hasSetTextAction()).performTextInput(password)
        click("Unlock")
        compose.waitUntil(30_000) { model().screen == Screen.Home }
    }

    @Test
    fun anUnreadableVaultDuringFingerprintUnlockKeepsItOnSoTheNextTryCanWork() {
        val gate = standInForSensor()
        launch()
        createVault(password)
        scenario!!.onActivity { it.model.gate = gate }
        openSettings()
        click("Biometric unlock")
        click("Unlock with fingerprint")
        typePassword(password)
        compose.onNode(hasText("Continue") and hasClickAction()).performClick()
        waitForText("Fingerprint unlock is on.")
        back()
        waitForText("This vault")
        val vaultJson = File(app.filesDir, "vault/vault.json")
        val aside = File(temp.root, "vault.json.aside")
        gate.next = {
            vaultJson.renameTo(aside)
            gate.next = { null }
            null
        }
        compose.onNode(hasText("Lock") and hasClickAction()).performScrollTo().performClick()
        compose.waitUntil(30_000) { model().problem == Problem.Unreadable }
        assertTrue(model().quickOn)
        assertNull(model().quickEnded)
        aside.renameTo(vaultJson)
        scenario!!.onActivity { it.model.quickUnlock() }
        compose.waitUntil(30_000) { model().screen == Screen.Home }
    }

    @Test
    fun aLaterPasswordUnlockNeverOffersTheFingerprint() {
        val gate = standInForSensor()
        launch()
        createVault(password)
        scenario!!.onActivity { it.model.gate = gate }
        scenario!!.onActivity { it.model.lock() }
        compose.waitUntil(15_000) { model().screen == Screen.Unlock }
        compose.onNode(hasSetTextAction()).performTextInput(password)
        click("Unlock")
        compose.waitUntil(30_000) { model().screen == Screen.Home }
        assertFalse("no offer on a later password login", shown("Unlock with your fingerprint?"))
        assertFalse(model().quickOn)
    }

    @Test
    fun withNoStrongFingerprintThePageSaysSoAndHasNoSwitch() {
        val gate = standInForSensor(FakeGate().also { it.enrolled = false })
        launch()
        createVault(password)
        scenario!!.onActivity { it.model.gate = gate }
        openSettings()
        click("Biometric unlock")
        waitForText("Biometric unlock is unavailable")
        waitForText("Set up a fingerprint in Android Settings")
    }
}
