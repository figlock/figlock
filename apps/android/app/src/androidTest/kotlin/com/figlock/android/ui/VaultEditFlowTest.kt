package com.figlock.android.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Add, edit, delete and restore through the screens, and that the change is still there after a restart. */
class VaultEditFlowTest : AppFlowTest() {
    private val password = "generated password edit"

    private fun clickScrolling(text: String) = clickMaybeScrolling(text)

    private fun shown(text: String) =
        compose
            .onAllNodes(
                hasText(text, substring = true) or hasContentDescription(text, substring = true),
            ).fetchSemanticsNodes()
            .isNotEmpty()

    private fun addLogin(
        title: String,
        username: String,
        secret: String,
    ) {
        click("New secret")
        waitForText("A login for a site or app")
        click("Password")
        waitForText("New Password")
        typeInto(0, title)
        typeInto(1, username)
        typeInto(2, secret)
        clickScrolling("Save")
        waitForText(title)
    }

    private fun restart() {
        launch()
        waitForText("Enter your password")
        typeInto(0, password)
        click("Unlock")
        waitForText("More")
    }

    @Test
    fun anAddedItemIsListedAndStillThereAfterARestart() {
        launch()
        createVault(password)
        addLogin("Form Example", "ada", "generated-form-secret")
        assertTrue(shown("ada"))
        restart()
        waitForText("Form Example")
        click("Form Example")
        waitForText("Back to the list")
        clickCd("Show")
        waitForText("generated-form-secret")
    }

    @Test
    fun anEmptyNameCannotBeSaved() {
        launch()
        createVault(password)
        click("New secret")
        waitForText("A login for a site or app")
        click("Secure note")
        waitForText("New Note")
        typeInto(1, "text without a name")
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun closingAFormWithUnsavedEditsAsksFirst() {
        launch()
        createVault(password)
        addLogin("Keep Me", "ada", "generated-discard-secret")
        click("Keep Me")
        waitForText("Back to the list")
        openItemActions("Edit")
        waitForText("Edit Password")
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("Changed Name")
        // The close button asks, and Keep editing leaves the typed text where it was.
        clickCd("Cancel")
        waitForText("Discard your changes?")
        click("Keep editing")
        waitForText("Edit Password")
        assertTrue(shown("Changed Name"))
        // System Back asks too, and Discard changes drops the edit.
        androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation()
            .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        waitForText("Discard your changes?")
        click("Discard changes")
        waitForText("Keep Me")
        assertFalse(shown("Changed Name"))
    }

    @Test
    fun closingAFormWithNoEditsDoesNotAsk() {
        launch()
        createVault(password)
        click("New secret")
        waitForText("A login for a site or app")
        click("Secure note")
        waitForText("New Note")
        clickCd("Cancel")
        assertFalse(shown("Discard your changes?"))
    }

    @Test
    fun editRenamesTheItemAndKeepsItsStoredSecret() {
        launch()
        createVault(password)
        addLogin("Before Rename", "ada", "generated-keep-secret")
        click("Before Rename")
        waitForText("Back to the list")
        openItemActions("Edit")
        waitForText("Edit Password")
        waitForText("Unchanged")
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("After Rename")
        clickScrolling("Save")
        waitForText("After Rename")
        restart()
        waitForText("After Rename")
        click("After Rename")
        waitForText("Back to the list")
        clickCd("Show")
        waitForText("generated-keep-secret")
    }

    @Test
    fun deleteMovesTheItemToRecentlyDeletedAndRestoreBringsItBack() {
        launch()
        createVault(password)
        addLogin("Soon Deleted", "ada", "generated-delete-secret")
        click("Soon Deleted")
        waitForText("Back to the list")
        openItemActions("Delete")
        waitForText("Delete this item?")
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        waitForText("Your vault is empty")
        openMore("Recently deleted")
        waitForText("Soon Deleted")
        click("Restore")
        compose.waitUntil(15_000) { !shown("Restore") }
        click("Back to the list")
        waitForText("Soon Deleted")
        assertFalse(shown("Your vault is empty"))
    }

    @Test
    fun aFailedDeleteStaysOnTheItemAndSaysSo() {
        launch()
        createVault(password)
        addLogin("Stays Put", "ada", "generated-stay-secret")
        click("Stays Put")
        waitForText("Back to the list")
        val folders =
            java.io
                .File(app.filesDir, "vault")
                .walkTopDown()
                .filter { it.isDirectory }
                .toList()
        try {
            folders.forEach { it.setWritable(false) }
            openItemActions("Delete")
            waitForText("Delete this item?")
            compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
            waitForText("could not write to its storage")
            assertTrue(shown("Back to the list"))
        } finally {
            folders.forEach { it.setWritable(true) }
        }
        click("Back to the list")
        waitForText("Stays Put")
    }

    @Test
    fun aGeneratedPasswordFillsTheFieldAndIsSaved() {
        launch()
        createVault(password)
        click("New secret")
        waitForText("A login for a site or app")
        click("Password")
        waitForText("New Password")
        typeInto(0, "Generated Login")
        click("Generate a password")
        waitForText("Use this password")
        click("Regenerate")
        click("Use this password")
        compose.waitUntil(15_000) { !shown("Use this password") }
        waitForText("Strong")
        clickScrolling("Save")
        waitForText("Generated Login")
        click("Generated Login")
        waitForText("Back to the list")
        clickCd("Show")
        compose.waitUntil(15_000) { !shown("hidden") }
        assertFalse(shown("could not read"))
    }

    @Test
    fun tagsBecomeChipsAfterACommaOrASpaceAndCanBeRemoved() {
        launch()
        createVault(password)
        click("New secret")
        waitForText("A login for a site or app")
        click("Password")
        waitForText("New Password")
        typeInto(0, "Tagged Login")
        val tags = compose.onNode(hasContentDescription("Tags") and hasSetTextAction())
        runCatching { tags.performScrollTo() }
        tags.performTextInput("work, mail ")
        waitForText("Remove tag work")
        waitForText("Remove tag mail")
        // Half a word stays in the field until a separator, Done or leaving the field finishes it.
        tags.performTextInput("ho")
        assertFalse(shown("Remove tag ho"))
        click("Remove tag work")
        assertFalse(shown("Remove tag work"))
        assertTrue(shown("Remove tag mail"))
    }

    @Test
    fun theListOffersTheGeneratorToCopyOnly() {
        launch()
        createVault(password)
        openMore("Password generator")
        waitForText("Regenerate")
        assertFalse(shown("Use this"))
        // The resting label is Copy; Copied is only feedback for a moment after the tap (FIG-402).
        assertFalse(shown("Copied"))
        click("Copy")
        waitForText("Copied")
        compose.waitUntil(10_000) { !shown("Copied") }
        assertTrue(shown("Copy"))
    }
}
