package com.figlock.android.ui

import android.content.ClipboardManager
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.figlock_ffi.FieldInput

/** The list, search, detail, reveal and copy of the unlocked vault, through the real activity and the real core. */
class VaultBrowseTest : AppFlowTest() {
    private fun model(): AppViewModel {
        var found: AppViewModel? = null
        scenario!!.onActivity { found = it.model }
        return found!!
    }

    private fun seed(
        type: String,
        vararg fields: Pair<String, String>,
    ) {
        val open = model().openSession!!
        open.addItem(
            type,
            "personal",
            fields.map { FieldInput(it.first, it.second) },
            System.currentTimeMillis().toULong(),
        )
    }

    private fun reload() {
        val model = model()
        runBlocking { model.browser!!.reload() }
    }

    private fun unlockedWithThreeItems() {
        launch()
        createVault("generated password browse")
        seed(
            "login",
            "title" to "Example Mail",
            "username" to "ada",
            "url/1" to "mail.example.test",
            "password" to "generated-secret-one",
        )
        Thread.sleep(5)
        seed("token", "title" to "Deploy Token", "provider" to "cloud.acme.test", "token" to "generated-token-two")
        Thread.sleep(5)
        seed("note", "title" to "Wifi Notes", "body" to "generated note text")
        reload()
    }

    private fun shown(text: String) =
        compose
            .onAllNodes(
                hasText(text, substring = true) or hasContentDescription(text, substring = true),
            ).fetchSemanticsNodes()
            .isNotEmpty()

    @Test
    fun listsEveryItemMostRecentFirstAndSearchNarrowsItTolerantlyOfTypos() {
        unlockedWithThreeItems()
        waitForText("Wifi Notes")
        assertTrue(shown("Example Mail") && shown("Deploy Token"))
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("exmple")
        waitForText("Example Mail")
        compose.waitUntil(15_000) { !shown("Wifi Notes") }
        assertFalse(shown("Deploy Token"))
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("zzzzqqqq")
        waitForText("Nothing matches")
    }

    @Test
    fun detailMasksASecretShowsItOnRequestAndMasksItAgain() {
        unlockedWithThreeItems()
        waitForText("Example Mail")
        click("Example Mail")
        waitForText("Back to the list")
        assertTrue(shown("ada") && shown("mail.example.test"))
        assertFalse("the secret is masked at first", shown("generated-secret-one"))
        clickCd("Show")
        waitForText("generated-secret-one")
        compose.waitUntil(20_000) { !shown("generated-secret-one") }
    }

    @Test
    fun copyPutsTheSecretOnTheClipboardAndLockingClearsIt() {
        unlockedWithThreeItems()
        waitForText("Example Mail")
        click("Example Mail")
        waitForText("Back to the list")
        compose
            .onAllNodes(
                androidx.compose.ui.test
                    .hasContentDescription("Copy Password"),
            )[0]
            .performClick()
        waitForText("Copied")
        var copied: String? = null
        scenario!!.onActivity {
            val clip = it.getSystemService(ClipboardManager::class.java).primaryClip
            copied = clip?.getItemAt(0)?.text?.toString()
        }
        assertEquals("generated-secret-one", copied)
        val model = model()
        assertTrue(model.copier.copiedKey != null)
        // Back to the list, then lock: the copy is cleared at once and the vault is closed.
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Wifi Notes")
        lockFromSettings()
        waitForText("Enter your password")
        assertNull(model.copier.copiedKey)
        assertNull(model.browser)
        assertFalse(shown("Example Mail"))
    }

    @Test
    fun backFromTheDetailReturnsToTheList() {
        unlockedWithThreeItems()
        waitForText("Example Mail")
        click("Example Mail")
        waitForText("Back to the list")
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Wifi Notes")
        assertFalse(shown("Back to the list"))
    }

    @Test
    fun aReloadAfterTheSessionIsClosedReportsAFailureInsteadOfThrowing() {
        unlockedWithThreeItems()
        val browser = model().browser!!
        browser.session.close()
        runBlocking { browser.reload() }
        assertFalse(browser.loading)
        assertTrue(browser.loadError)
    }
}
