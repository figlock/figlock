package com.figlock.android.ui

import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Test

/**
 * Walks the screens with the Android accessibility checks on (touch target size, labels, contrast, duplicate
 * descriptions). The checks run on the screen at every action, so a screen that fails them fails the test with the
 * check's own message.
 */
class AccessibilityTest : AppFlowTest() {
    private fun clickScrolling(text: String) = clickMaybeScrolling(text)

    @Test
    fun everyScreenPassesTheAccessibilityChecks() {
        launch()
        compose.enableAccessibilityChecks()
        waitForText("Create a new vault")
        createVault("generated password a11y")
        // The editor, with the generator.
        click("New secret")
        waitForText("A login for a site or app")
        click("Password")
        waitForText("New Password")
        typeInto(0, "Accessible Login")
        typeInto(1, "ada")
        typeInto(2, "generated-a11y-secret")
        click("Generate a password")
        waitForText("Use this password")
        click("Use this password")
        compose.waitUntil(15_000) {
            compose.onAllNodesWithText("Use this password").fetchSemanticsNodes().isEmpty()
        }
        clickScrolling("Save")
        waitForText("Accessible Login")
        // The detail and the deleted list.
        click("Accessible Login")
        waitForText("Back to the list")
        clickCd("Show")
        click("Back to the list")
        waitForText("Accessible Login")
        openMore("Recently deleted")
        waitForText("Nothing was deleted")
        click("Back to the list")
        waitForText("Accessible Login")
    }

    @Test
    fun theSettingsScreensPassTheAccessibilityChecks() {
        app.overrideDrive(
            com.figlock.android.FolderDrive(
                java.io.File(app.cacheDir, "a11y-drive"),
                java.io.File(app.cacheDir, "a11y-state.properties"),
            ),
        )
        try {
            launch()
            compose.enableAccessibilityChecks()
            createVault("generated password a11y settings")
            click("Settings")
            waitForText("This vault")
            click("Security")
            waitForText("Download a new copy")
            click("Back to Settings")
            waitForText("This vault")
            click("Sync")
            waitForText("only on this phone")
            click("Sync to Google Drive")
            waitForText("Stop syncing here")
            click("Delete from Google Drive")
            waitForText("Your other devices keep their copies")
            click("Cancel")
        } finally {
            app.overrideDrive(null)
            java.io.File(app.cacheDir, "a11y-drive").deleteRecursively()
        }
    }

    @Test
    fun theDevicesAndPasswordHealthPagesPassTheAccessibilityChecks() {
        launch()
        compose.enableAccessibilityChecks()
        createVault("generated password a11y devices")
        click("Settings")
        waitForText("This vault")
        click("Devices")
        waitForText("Your devices")
        clickCd("More about")
        waitForText("Details")
        click("Rename")
        waitForText("Rename device")
        click("Cancel")
        click("Back to Settings")
        waitForText("This vault")
        click("Password health")
        waitForText("Known breaches")
        waitForText("No passwords to check yet")
    }

    @Test
    fun theGeneratorScreenPassesTheAccessibilityChecks() {
        launch()
        compose.enableAccessibilityChecks()
        createVault("generated password a11y generator")
        openMore("Password generator")
        waitForText("Regenerate")
        click("Passphrase")
        waitForText("Words")
    }

    @Test
    fun theDocumentFormPassesTheAccessibilityChecks() {
        launch()
        compose.enableAccessibilityChecks()
        createVault("generated password a11y doc")
        click("New secret")
        waitForText("A login for a site or app")
        click("Document")
        waitForText("Add file")
        typeInto(0, "Scanned Passport")
        click("Cancel")
        // Something was typed, so closing asks first (FIG-424); the dialog is checked too.
        waitForText("Discard your changes?")
        click("Discard changes")
        waitForText("Your vault is empty")
    }
}
