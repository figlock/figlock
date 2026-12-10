package com.figlock.android.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Add, edit, delete and restore through the screens, and that the change is still there after a restart. */
class VaultEditFlowTest : AppFlowTest() {
    private val password = "generated password edit"

    private fun clickScrolling(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun shown(text: String) =
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun addLogin(
        title: String,
        username: String,
        secret: String,
    ) {
        click("Add item")
        waitForText("What do you want to add?")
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
        waitForText("Unlock FigLock")
        typeInto(0, password)
        click("Unlock")
        waitForText("Lock")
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
        click("Show")
        waitForText("generated-form-secret")
    }

    @Test
    fun anEmptyNameCannotBeSaved() {
        launch()
        createVault(password)
        click("Add item")
        waitForText("What do you want to add?")
        click("Note")
        waitForText("New Note")
        typeInto(1, "text without a name")
        compose.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun editRenamesTheItemAndKeepsItsStoredSecret() {
        launch()
        createVault(password)
        addLogin("Before Rename", "ada", "generated-keep-secret")
        click("Before Rename")
        waitForText("Back to the list")
        click("Edit")
        waitForText("Edit Password")
        waitForText("Unchanged. Type to replace it.")
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("After Rename")
        clickScrolling("Save")
        waitForText("After Rename")
        restart()
        waitForText("After Rename")
        click("After Rename")
        waitForText("Back to the list")
        click("Show")
        waitForText("generated-keep-secret")
    }

    @Test
    fun deleteMovesTheItemToRecentlyDeletedAndRestoreBringsItBack() {
        launch()
        createVault(password)
        addLogin("Soon Deleted", "ada", "generated-delete-secret")
        click("Soon Deleted")
        waitForText("Back to the list")
        click("Delete")
        waitForText("Delete this item?")
        compose.onAllNodesWithText("Delete")[1].performClick()
        waitForText("No items yet")
        click("Recently deleted")
        waitForText("Soon Deleted")
        click("Restore")
        compose.waitUntil(15_000) { !shown("Restore") }
        click("Back to the list")
        waitForText("Soon Deleted")
        assertFalse(shown("No items yet"))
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
            click("Delete")
            waitForText("Delete this item?")
            compose.onAllNodesWithText("Delete")[1].performClick()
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
        click("Add item")
        waitForText("What do you want to add?")
        click("Password")
        waitForText("New Password")
        typeInto(0, "Generated Login")
        clickScrolling("Generate a password")
        waitForText("Use this password")
        click("Regenerate")
        click("Use this password")
        compose.waitUntil(15_000) { !shown("Use this password") }
        waitForText("Strong")
        clickScrolling("Save")
        waitForText("Generated Login")
        click("Generated Login")
        waitForText("Back to the list")
        click("Show")
        compose.waitUntil(15_000) { !shown("hidden") }
        assertFalse(shown("could not read"))
    }

    @Test
    fun theListOffersTheGeneratorToCopyOnly() {
        launch()
        createVault(password)
        click("Generator")
        waitForText("Regenerate")
        assertFalse(shown("Use this"))
        click("Copy")
        waitForText("Copied")
    }
}
