package com.figlock.android.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextClearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The create, check, lock and unlock flow through the real activity. */
class OnboardingFlowTest : AppFlowTest() {
    @Test
    fun createsAVaultOpensItAndLocksIt() {
        launch()
        createVault("generated password one")
        lockFromSettings()
        waitForText("Enter your password")
        typeInto(0, "generated password one")
        click("Unlock")
        waitForText("Your vault is empty")
    }

    @Test
    fun aWrongSecretKeyCheckStopsBeforeAnythingIsStored() {
        launch()
        waitForText("Create a new vault")
        click("Create a new vault")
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
        waitForText("Create a new vault")
        click("Create a new vault")
        typeInto(0, "generated password three")
        typeInto(1, "something else entirely")
        waitForText("The passwords don't match.")
        compose.onNode(hasText("Continue")).assertIsNotEnabled()
    }

    @Test
    fun threeWrongPasswordsPauseEntryAndThePauseSurvivesARestart() {
        launch()
        createVault("generated password four")
        lockFromSettings()
        waitForText("Enter your password")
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
            compose.onAllNodesWithText("Your vault is empty").fetchSemanticsNodes().isNotEmpty(),
        )
    }

    @Test
    fun screensWithSecretsBlockScreenshotsAndTheWelcomeDoesNot() {
        launch()
        waitForText("Create a new vault")
        assertFalse(secureFlag())
        click("Create a new vault")
        waitForText("Choose a password")
        assertTrue(secureFlag())
        typeInto(0, "generated password five")
        typeInto(1, "generated password five")
        click("Continue")
        waitForText("Your Secret Key")
        assertTrue(secureFlag())
    }
}
