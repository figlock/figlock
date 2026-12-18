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
        waitForText("That does not match your Secret Key. Check your copy and try again.")
        assertEquals(
            "nothing is stored until the check passes",
            false,
            java.io.File(app.filesDir, "vault/vault.json").exists(),
        )
    }

    @Test
    fun theSecretKeyCheckMovesOnByItselfAfterTheLastCharacter() {
        launch()
        waitForText("Create a new vault")
        click("Create a new vault")
        typeInto(0, "generated password six")
        typeInto(1, "generated password six")
        click("Continue")
        waitForText("Your Secret Key")
        click("Show Secret Key")
        val key = shownSecretKey()
        click("I wrote it down")
        waitForText("Check that you saved it")
        // Typed without a dash and in lower case: it is grouped and upper cased, and no Continue tap is needed.
        typeInto(0, key.takeLast(9).replace("-", "").lowercase())
        waitForText("Set up a Recovery Key")
    }

    @Test
    fun aWrongCheckStaysOnTheStepAndCapsTheFieldAtTwoGroups() {
        launch()
        waitForText("Create a new vault")
        click("Create a new vault")
        typeInto(0, "generated password seven")
        typeInto(1, "generated password seven")
        click("Continue")
        waitForText("Your Secret Key")
        click("I wrote it down")
        waitForText("Check that you saved it")
        typeInto(0, "aaaabbbbcccc")
        waitForText("That does not match your Secret Key.")
        waitForText("AAAA-BBBB")
        assertFalse(compose.onAllNodesWithText("Set up a Recovery Key").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun theSecretKeyStepOffersADownloadAndKeepsTheKeyHiddenUntilShown() {
        launch()
        waitForText("Create a new vault")
        click("Create a new vault")
        typeInto(0, "generated password eight")
        typeInto(1, "generated password eight")
        click("Continue")
        waitForText("Your Secret Key")
        waitForText("Download Secret Key")
        waitForText("Print Secret Key")
        waitForText("Secret Key, hidden")
        assertFalse(compose.onAllNodesWithText("Hide Secret Key").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun theCreateButtonSaysCreatingWhileTheVaultIsMade() {
        launch()
        waitForText("Create a new vault")
        click("Create a new vault")
        typeInto(0, "generated password nine")
        typeInto(1, "generated password nine")
        click("Continue")
        waitForText("Creating")
        assertFalse(compose.onAllNodesWithText("Making your vault").fetchSemanticsNodes().isNotEmpty())
        waitForText("Your Secret Key")
    }

    @Test
    fun theRecoveryKeyStepCanBeSkippedAndLeavesTheVaultWithoutOne() {
        launch()
        waitForText("Create a new vault")
        click("Create a new vault")
        typeInto(0, "generated password ten")
        typeInto(1, "generated password ten")
        click("Continue")
        waitForText("Your Secret Key")
        click("Show Secret Key")
        val key = shownSecretKey()
        click("I wrote it down")
        waitForText("Check that you saved it")
        typeInto(0, key.takeLast(9))
        waitForText("Set up a Recovery Key")
        waitForText("You can turn it on later in Settings.")
        click("Skip for now")
        waitForText("Your vault is empty")
        assertFalse("skipping leaves no Recovery Key", app.vault.hasRecoveryKey())
    }

    @Test
    fun theRecoveryKeyStepTurnsItOnAfterTheCheck() {
        launch()
        waitForText("Create a new vault")
        click("Create a new vault")
        typeInto(0, "generated password eleven")
        typeInto(1, "generated password eleven")
        click("Continue")
        waitForText("Your Secret Key")
        click("Show Secret Key")
        val key = shownSecretKey()
        click("I wrote it down")
        waitForText("Check that you saved it")
        typeInto(0, key.takeLast(9))
        waitForText("Set up a Recovery Key")
        click("Create Recovery Key")
        waitForText("Your Recovery Key.")
        val code = describedText("Recovery Key")
        assertTrue("a Recovery Key starts with FLR1-", code.startsWith("FLR1-"))
        click("I saved it, continue")
        waitForText("Last two groups of the Recovery Key")
        typeInto(
            0,
            code
                .replace("\n", "-")
                .split("-")
                .takeLast(2)
                .joinToString(""),
        )
        waitForText("Your vault is empty")
        assertTrue("the Recovery Key is on", app.vault.hasRecoveryKey())
    }

    @Test
    fun aLaterPasswordLoginDoesNotOfferFingerprintUnlock() {
        launch()
        createVault("generated password twelve")
        lockFromSettings()
        waitForText("Enter your password")
        typeInto(0, "generated password twelve")
        click("Unlock")
        waitForText("Your vault is empty")
        assertFalse(compose.onAllNodesWithText("Unlock with your fingerprint?").fetchSemanticsNodes().isNotEmpty())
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
        waitForText("Too many tries. Try again in")
        // The app is killed and started again: the pause is kept.
        launch()
        waitForText("Too many tries. Try again in")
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
