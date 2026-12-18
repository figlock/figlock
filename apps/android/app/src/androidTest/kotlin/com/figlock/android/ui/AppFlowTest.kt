package com.figlock.android.ui

import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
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
        app.sync.enabled = false
        app.throttleStore.save(PasswordThrottle())
    }

    @After
    fun tidy() {
        scenario?.close()
        app.vault.remove()
        app.sync.enabled = false
        app.throttleStore.save(PasswordThrottle())
    }

    protected fun launch() {
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    protected fun waitForText(
        text: String,
        timeoutMs: Long = 90_000,
    ) {
        try {
            compose.waitUntil(
                timeoutMs,
            ) {
                compose
                    .onAllNodes(
                        hasText(text, substring = true) or hasContentDescription(text, substring = true),
                    ).fetchSemanticsNodes()
                    .isNotEmpty()
            }
        } catch (timeout: ComposeTimeoutException) {
            // Say what the screen showed, so a failure on a build machine can be read without a device.
            val screen = runCatching { compose.onRoot().printToString(maxDepth = 12) }.getOrDefault("(no screen)")
            throw AssertionError("Waited for \"$text\" but the screen shows:\n$screen", timeout)
        }
    }

    protected fun typeInto(
        index: Int,
        text: String,
    ) = compose.onAllNodes(hasSetTextAction())[index].performTextInput(text)

    /** Click the control with [text]; a control further down a scrolling page is scrolled into view first. */
    protected fun click(text: String) {
        val node = compose.onNode(hasText(text) or hasContentDescription(text))
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    /** Click the first control whose content description starts with [prefix] (the icon buttons: Show, Hide). */
    protected fun clickCd(prefix: String) =
        compose.onAllNodes(hasContentDescription(prefix, substring = true))[0].performClick()

    /** Choose [item] from the vault list's "More" menu. */
    protected fun openMore(item: String) {
        click("More")
        click(item)
    }

    /** Lock the app from the Settings tab (the vault list's menu no longer has Lock). */
    protected fun lockFromSettings() {
        click("Settings")
        click("Lock")
    }

    /** Choose [item] from an open item's actions menu. */
    protected fun openItemActions(item: String) {
        click("Item actions")
        click(item)
    }

    /** Scroll to the control when it sits in a scrolling page; click it where it is when it does not. */
    protected fun clickMaybeScrolling(text: String) {
        val node = compose.onNodeWithText(text)
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    /** The Secret Key on the "Your Secret Key" step, once shown. */
    protected fun shownSecretKey(): String = describedText("Secret Key")

    /** The text of the node whose content description is [description]. */
    protected fun describedText(description: String): String =
        compose
            .onNode(hasContentDescription(description))
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Text)!!
            .joinToString("")

    /** Create a vault through the screens and return its Secret Key. Ends on the "vault is open" screen. */
    protected fun createVault(password: String): String {
        waitForText("Create a new vault")
        click("Create a new vault")
        return finishCreation(password)
    }

    /** From the password screen of onboarding to the open vault; returns the Secret Key. */
    protected fun finishCreation(password: String): String {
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
        // The eighth character moves on by itself (FIG-397); the Recovery Key step follows (FIG-396).
        waitForText("Set up a Recovery Key")
        click("Skip for now")
        waitForText("Your vault is empty")
        return key
    }

    protected fun secureFlag(): Boolean {
        var set = false
        scenario!!.onActivity { set = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
        return set
    }
}
