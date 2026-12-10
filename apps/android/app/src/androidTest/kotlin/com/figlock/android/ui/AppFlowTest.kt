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
 * Shared setup for the flows driven through the real activity, with the real Rust core and the real Keystore.
 * Argon2id runs at the app's real cost, so every wait is generous.
 */
open class AppFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    protected val app = ApplicationProvider.getApplicationContext<FigLockApp>()
    protected var scenario: ActivityScenario<MainActivity>? = null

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

    protected fun launch() {
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    protected fun waitForText(
        text: String,
        timeoutMs: Long = 90_000,
    ) = compose.waitUntil(timeoutMs) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    protected fun typeInto(
        index: Int,
        text: String,
    ) = compose.onAllNodes(hasSetTextAction())[index].performTextInput(text)

    protected fun click(text: String) = compose.onNodeWithText(text).performClick()

    /** Create a vault through the screens and return its Secret Key. Ends on the "vault is open" screen. */
    protected fun createVault(password: String): String {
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
        waitForText("No items yet")
        return key
    }

    protected fun secureFlag(): Boolean {
        var set = false
        scenario!!.onActivity { set = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
        return set
    }
}
