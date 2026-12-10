package com.figlock.android.ui

import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.figlock.android.FigLockApp
import com.figlock.android.MainActivity
import com.figlock.android.vault.PasswordThrottle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * The create, check, lock and unlock flow driven through the real activity, with the real Rust core and the real
 * Keystore. Argon2id runs at the app's real cost, so every wait is generous.
 */
class OnboardingFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<FigLockApp>()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun cleanPhone() {
        app.vault.remove()
        app.throttleStore.save(PasswordThrottle())
    }

    @After
    fun tidy() {
        scenario?.close()
        app.vault.remove()
        app.throttleStore.save(PasswordThrottle())
    }

    private fun launch() {
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun waitForText(
        text: String,
        timeoutMs: Long = 90_000,
    ) = compose.waitUntil(timeoutMs) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun typeInto(
        index: Int,
        text: String,
    ) = compose.onAllNodes(hasSetTextAction())[index].performTextInput(text)

    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    /** Create a vault through the screens and return its Secret Key. Ends on the "vault is open" screen. */
    private fun createVault(password: String): String {
        waitForText("Create a vault")
        click("Create a vault")
        typeInto(0, password)
        typeInto(1, password)
        click("Continue")
        waitForText("Your Secret Key")
        click("Show Secret Key")
        val key =
            compose
                .onNode(hasContentDescription("Secret Key"))
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.Text)!!
                .joinToString("")
        assertTrue("a Secret Key starts with FL1-: $key".take(40), key.startsWith("FL1-"))
        click("I wrote it down")
        waitForText("Check that you saved it")
        typeInto(0, key.takeLast(9))
        click("Continue")
        waitForText("Your vault is open")
        return key
    }

    private fun secureFlag(): Boolean {
        var set = false
        scenario!!.onActivity { set = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
        return set
    }

    @Test
    fun createsAVaultOpensItAndLocksIt() {
        launch()
        createVault("generated password one")
        click("Lock")
        waitForText("Unlock FigLock")
        typeInto(0, "generated password one")
        click("Unlock")
        waitForText("Your vault is open")
    }

    @Test
    fun aWrongSecretKeyCheckStopsBeforeAnythingIsStored() {
        launch()
        waitForText("Create a vault")
        click("Create a vault")
        typeInto(0, "generated password two")
        typeInto(1, "generated password two")
        click("Continue")
        waitForText("Your Secret Key")
        click("I wrote it down")
        waitForText("Check that you saved it")
        typeInto(0, "AAAA-BBBB")
        click("Continue")
        waitForText("That does not match your Secret Key. Check your copy and try again.")
        assertEquals(
            "nothing is stored until the check passes",
            false,
            java.io.File(app.filesDir, "vault/vault.json").exists(),
        )
    }

    @Test
    fun passwordsThatDifferDoNotContinue() {
        launch()
        waitForText("Create a vault")
        click("Create a vault")
        typeInto(0, "generated password three")
        typeInto(1, "something else entirely")
        waitForText("The passwords don't match.")
        compose.onNode(hasText("Continue")).assertIsNotEnabled()
    }

    @Test
    fun threeWrongPasswordsPauseEntryAndThePauseSurvivesARestart() {
        launch()
        createVault("generated password four")
        click("Lock")
        waitForText("Unlock FigLock")
        repeat(2) {
            typeInto(0, "wrong password $it")
            click("Unlock")
            waitForText("That password or Secret Key is not right.")
            compose.onAllNodes(hasSetTextAction())[0].performTextClearance()
        }
        typeInto(0, "wrong password 2")
        click("Unlock")
        waitForText("Too many wrong passwords. Try again in")
        // The app is killed and started again: the pause is kept.
        launch()
        waitForText("Too many wrong passwords. Try again in")
        assertFalse(
            "entry is paused, so no password gets through",
            compose.onAllNodesWithText("Your vault is open").fetchSemanticsNodes().isNotEmpty(),
        )
    }

    @Test
    fun screensWithSecretsBlockScreenshotsAndTheWelcomeDoesNot() {
        launch()
        waitForText("Create a vault")
        assertFalse(secureFlag())
        click("Create a vault")
        waitForText("Choose a password")
        assertTrue(secureFlag())
        typeInto(0, "generated password five")
        typeInto(1, "generated password five")
        click("Continue")
        waitForText("Your Secret Key")
        assertTrue(secureFlag())
    }
}
