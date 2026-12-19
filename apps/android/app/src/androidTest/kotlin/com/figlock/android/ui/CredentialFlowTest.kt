package com.figlock.android.ui

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.figlock.android.vault.RecoveryStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings > Security: change password and the Recovery Key, and Forgot password > Use Recovery Key (FIG-371 to FIG-373),
 * through the real activity and the real core. Fields are filled through the models, the buttons are tapped.
 */
class CredentialFlowTest : AppFlowTest() {
    private val password = "generated password credential one"
    private val newPassword = "generated password credential two"

    private fun model(): AppViewModel {
        var found: AppViewModel? = null
        scenario!!.onActivity { found = it.model }
        return found!!
    }

    private fun onUi(block: () -> Unit) = scenario!!.onActivity { block() }

    private fun openSecurity() {
        waitForText("Settings")
        click("Settings")
        waitForText("This vault")
        click("Security")
        waitForText("Vault password")
    }

    private fun tap(text: String) {
        val node = compose.onNode(hasText(text) and hasClickAction())
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun lastTwoGroups(code: String): String = code.split('-').takeLast(2).joinToString("-")

    private fun unlockWith(text: String) {
        waitForText("Unlock")
        onUi { model().passwordInput.setTextAndPlaceCursorAtEnd(text) }
        tap("Unlock")
    }

    @Test
    fun theSecurityPageOffersThePasswordAndTheRecoveryKey() {
        launch()
        createVault(password)
        openSecurity()
        waitForText("Change password")
        waitForText("Recovery Key")
        waitForText("Set up a Recovery Key")
        waitForText("can't be recovered")
    }

    @Test
    fun changingThePasswordMakesOnlyTheNewOneOpenTheVault() {
        launch()
        createVault(password)
        openSecurity()
        click("Change password")
        waitForText("Current password")
        compose.waitUntil(15_000) { model().passwordChange != null }
        val form = model().passwordChange!!
        // A wrong current password changes nothing and says so.
        onUi {
            form.current.setTextAndPlaceCursorAtEnd("generated wrong password")
            form.newPassword.setTextAndPlaceCursorAtEnd(newPassword)
            form.confirmation.setTextAndPlaceCursorAtEnd(newPassword)
        }
        tap("Change password")
        waitForText("That password or Secret Key is not right")
        assertFalse(form.changed)
        // The right one does.
        onUi { form.current.setTextAndPlaceCursorAtEnd(password) }
        tap("Change password")
        waitForText("Your password is changed")
        assertTrue(form.changed)
        click("OK")
        waitForText("Vault password")
        onUi { model().lock() }
        compose.waitUntil(15_000) { model().screen == Screen.Unlock }
        // The old password no longer opens it.
        unlockWith(password)
        waitForText("That password or Secret Key is not right")
        onUi { model().passwordInput.setTextAndPlaceCursorAtEnd(newPassword) }
        tap("Unlock")
        compose.waitUntil(60_000) { model().screen == Screen.Home }
    }

    @Test
    fun aTooShortNewPasswordIsNotAccepted() {
        launch()
        createVault(password)
        openSecurity()
        click("Change password")
        compose.waitUntil(15_000) { model().passwordChange != null }
        val form = model().passwordChange!!
        onUi {
            form.current.setTextAndPlaceCursorAtEnd(password)
            form.newPassword.setTextAndPlaceCursorAtEnd("short")
            form.confirmation.setTextAndPlaceCursorAtEnd("short")
        }
        assertFalse(form.canSubmit)
    }

    @Test
    fun aNewPasswordEqualToTheCurrentOneIsNotAccepted() {
        launch()
        createVault(password)
        openSecurity()
        click("Change password")
        compose.waitUntil(15_000) { model().passwordChange != null }
        val form = model().passwordChange!!
        onUi {
            form.current.setTextAndPlaceCursorAtEnd(password)
            form.newPassword.setTextAndPlaceCursorAtEnd(password)
            form.confirmation.setTextAndPlaceCursorAtEnd(password)
        }
        assertTrue(form.sameAsCurrent)
        assertFalse(form.canSubmit)
        waitForText("must be different from the current one")
    }

    @Test
    fun theRecoveryKeyIsMadeShownCheckedAndTurnedOnThenOff() {
        launch()
        createVault(password)
        openSecurity()
        click("Set up a Recovery Key")
        compose.waitUntil(15_000) { model().recoveryKeySettings != null }
        val flow = model().recoveryKeySettings!!
        waitForText("Set up a Recovery Key")
        tap("Set up a Recovery Key")
        waitForText("Your Recovery Key. It opens your vault")
        val code = flow.code()!!
        assertTrue(code.startsWith("FLR1-"))
        tap("I saved it, continue")
        waitForText("Last two groups of the Recovery Key")
        // A wrong check does not go on.
        onUi { flow.typedTail = "AAAA-AAAA" }
        tap("Continue")
        waitForText("does not match your Recovery Key")
        assertEquals(RecoveryStep.Verify, flow.step)
        onUi { flow.typedTail = lastTwoGroups(code) }
        tap("Continue")
        waitForText("Type your password to turn the Recovery Key on")
        // Nothing is turned on until the password is right.
        assertFalse(app.vault.hasRecoveryKey())
        onUi { flow.password.setTextAndPlaceCursorAtEnd("generated wrong password") }
        tap("Turn on Recovery Key")
        waitForText("That password or Secret Key is not right")
        assertFalse(app.vault.hasRecoveryKey())
        onUi { flow.password.setTextAndPlaceCursorAtEnd(password) }
        tap("Turn on Recovery Key")
        waitForText("The Recovery Key is on")
        assertTrue(app.vault.hasRecoveryKey())

        tap("Turn off Recovery Key")
        waitForText("Turn off the Recovery Key?")
        onUi { flow.password.setTextAndPlaceCursorAtEnd(password) }
        tap("Turn off")
        waitForText("The Recovery Key is off")
        assertFalse(app.vault.hasRecoveryKey())
    }

    @Test
    fun theRecoveryKeyOpensTheVaultWithANewPasswordAndANewSecretKey() {
        launch()
        createVault(password)
        val session = model().openSession!!
        val draft = app.vault.newRecoveryDraft()
        val code = draft.code()
        app.vault.setRecoveryKey(session, draft, password, null)
        assertTrue(app.vault.hasRecoveryKey())
        val oldSecretKey = app.vault.keptSecretKey()
        assertNotNull(oldSecretKey)

        onUi { model().lock() }
        compose.waitUntil(15_000) { model().screen == Screen.Unlock }
        click("Forgot password?")
        waitForText("On for this vault")
        // The way out for someone who lost the key, as on iOS.
        waitForText("I lost my Recovery Key")
        waitForText("Remove this vault from this phone")
        tap("Use Recovery Key")
        waitForText("Enter your Recovery Key")
        val flow = model().forgot!!
        // A key of another vault is refused with the same words as a typo in the vault.
        val stranger = app.vault.newRecoveryDraft().code()
        onUi { flow.recoveryKey = stranger }
        tap("Continue")
        waitForText("does not open this vault")
        onUi { flow.recoveryKey = "not a key" }
        tap("Continue")
        waitForText("is not a Recovery Key")
        onUi { flow.recoveryKey = code }
        tap("Continue")
        waitForText("Choose a new password")
        onUi {
            flow.newPassword.setTextAndPlaceCursorAtEnd(newPassword)
            flow.confirmation.setTextAndPlaceCursorAtEnd(newPassword)
        }
        tap("Continue")
        waitForText("Your Secret Key")
        // Until the new Secret Key is saved and checked, the stored vault is unchanged.
        assertEquals(oldSecretKey, app.vault.keptSecretKey())
        val newSecretKey = flow.secretKeyText()
        assertTrue(newSecretKey.startsWith("FL1-"))
        assertTrue(newSecretKey != oldSecretKey)
        tap("I wrote it down")
        waitForText("Check that you saved it")
        onUi { flow.verification = "AAAA-AAAA" }
        tap("Open my vault")
        waitForText("does not match your Secret Key")
        assertEquals(oldSecretKey, app.vault.keptSecretKey())
        onUi { flow.verification = lastTwoGroups(newSecretKey) }
        tap("Open my vault")
        compose.waitUntil(60_000) { model().screen == Screen.Home }
        assertEquals(newSecretKey, app.vault.keptSecretKey())
        assertNull(model().forgot)

        // From now on only the new password opens it.
        onUi { model().lock() }
        compose.waitUntil(15_000) { model().screen == Screen.Unlock }
        unlockWith(password)
        waitForText("That password or Secret Key is not right")
        onUi { model().passwordInput.setTextAndPlaceCursorAtEnd(newPassword) }
        tap("Unlock")
        compose.waitUntil(60_000) { model().screen == Screen.Home }
    }

    @Test
    fun backingOutOfTheRecoveryLeavesTheVaultAsItWas() {
        launch()
        createVault(password)
        val before = app.vault.keptSecretKey()
        onUi { model().lock() }
        compose.waitUntil(15_000) { model().screen == Screen.Unlock }
        click("Forgot password?")
        waitForText("Off on this vault")
        click("Back to unlock")
        compose.waitUntil(15_000) { model().screen == Screen.Unlock }
        assertEquals(before, app.vault.keptSecretKey())
    }
}
