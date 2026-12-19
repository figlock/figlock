package com.figlock.android.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import com.figlock.android.FolderDrive
import com.figlock.android.auth.KeystoreSealer
import com.figlock.android.vault.FileSyncState
import com.figlock.android.vault.KeyKeeper
import com.figlock.android.vault.PresenceCheck
import com.figlock.android.vault.VaultRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File

/** FIG-403: Settings > Devices > Add device, through the real activity and the real core. */
class AddDeviceFlowTest : AppFlowTest() {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated password add device"
    private val driveFolder by lazy { File(temp.root, "drive") }

    @After
    fun dropTheStandIn() {
        app.overrideDrive(null)
    }

    private fun model(): AppViewModel {
        var found: AppViewModel? = null
        scenario!!.onActivity { found = it.model }
        return found!!
    }

    private fun shown(text: String) =
        compose
            .onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true))
            .fetchSemanticsNodes()
            .isNotEmpty()

    private fun openDevices() {
        click("Settings")
        waitForText("This vault")
        click("Devices")
        waitForText("Your devices")
    }

    private fun standInForDrive() =
        FolderDrive(
            driveFolder,
            File(temp.root, "state.properties"),
            signedIn = true,
            accountEmail = "reader@example.test",
        ).also { app.overrideDrive(it) }

    @Test
    fun withoutSyncTheAddDeviceButtonIsOffAndSaysWhy() {
        standInForDrive()
        launch()
        createVault(password)
        openDevices()
        compose.onNodeWithText("Add device").assertIsNotEnabled()
        assertTrue(shown("Turn on Sync in Settings first"))
    }

    @Test
    fun theCodeIsShownTheRequestApprovedAndTheDeviceAddedAfterTheSystemPrompt() {
        val drive = standInForDrive()
        launch()
        createVault(password)
        assertTrue(model().resumeDriveSync())
        compose.waitUntil(60_000) { File(driveFolder, "vault.json").exists() && model().syncEnabled }
        model().presence = PresenceCheck { true }
        openDevices()
        click("Add device")
        waitForText("Waiting for the new device")
        assertTrue(shown("Join my vault by pairing"))
        val code = model().addDevice!!.invite!!.code
        val second =
            VaultRepository(
                File(temp.root, "second/vault"),
                KeyKeeper(File(temp.root, "second/keys")) { KeystoreSealer("figlock-test-sealer", it) },
                "Second phone",
                kdf = ::minimumKdfSettings,
            )
        val pairing =
            second.beginPairing(
                code,
                drive.remote(),
                FileSyncState(File(temp.root, "second/state.properties")),
            )
        waitForText("Check that this fingerprint")
        assertTrue("the fingerprint is on screen", shown(pairing.fingerprint))
        click("Add this device")
        waitForText("was added")
        assertEquals(true, pairing.answered())
        click("Done")
        waitForText("Your devices")
    }

    @Test
    fun aRefusedSystemPromptKeepsTheRequestOpen() {
        val drive = standInForDrive()
        launch()
        createVault(password)
        assertTrue(model().resumeDriveSync())
        compose.waitUntil(60_000) { File(driveFolder, "vault.json").exists() && model().syncEnabled }
        model().presence = PresenceCheck { false }
        openDevices()
        click("Add device")
        waitForText("Waiting for the new device")
        val second =
            VaultRepository(
                File(temp.root, "second/vault"),
                KeyKeeper(File(temp.root, "second/keys")) { KeystoreSealer("figlock-test-sealer", it) },
                "Second phone",
                kdf = ::minimumKdfSettings,
            )
        second.beginPairing(
            model().addDevice!!.invite!!.code,
            drive.remote(),
            FileSyncState(File(temp.root, "second/state.properties")),
        )
        waitForText("Check that this fingerprint")
        click("Add this device")
        waitForText("could not confirm it is you")
        click("Not now")
        waitForText("Your devices")
    }
}
