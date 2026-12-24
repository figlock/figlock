package com.figlock.android.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextInput
import com.figlock.android.vault.BreachRangeFetcher
import com.figlock.android.vault.BreachState
import com.figlock.android.vault.PasswordHealthModel
import com.figlock.android.vault.RevokeFailure
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.figlock_ffi.FieldInput

/** Settings > Devices and Settings > Password health, through the real activity and the real core. */
class DevicesHealthFlowTest : AppFlowTest() {
    private val password = "generated password devices health"

    private fun model(): AppViewModel {
        var found: AppViewModel? = null
        scenario!!.onActivity { found = it.model }
        return found!!
    }

    private fun shown(text: String) =
        compose
            .onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true))
            .fetchSemanticsNodes()
            .isNotEmpty()

    private fun seedLogin(
        title: String,
        secret: String,
    ) {
        model().openSession!!.addItem(
            "login",
            "personal",
            listOf(FieldInput("title", title), FieldInput("username", "ada"), FieldInput("password", secret)),
            System.currentTimeMillis().toULong(),
        )
        runBlocking { model().browser!!.reload() }
    }

    private fun openSettingsPage(page: String) {
        click("Settings")
        waitForText("This vault")
        click(page)
    }

    @Test
    fun devicesListsThisPhoneAndANicknameShowsOnThisPhoneOnly() {
        launch()
        createVault(password)
        openSettingsPage("Devices")
        waitForText("Your devices")
        waitForText("This phone")
        assertFalse("no revoke for the phone in hand", shown("Revoke access"))
        clickCd("More about")
        click("Rename")
        waitForText("Rename device")
        compose.onNode(hasText("Device name") or hasContentDescription("Device name")).performTextInput(" Work")
        click("Save")
        compose.waitUntil(15_000) {
            model()
                .devices!!
                .rows
                .single()
                .nickname != null
        }
        val row = model().devices!!.rows.single()
        assertTrue(row.displayName.contains("Work"))
        assertTrue("the vault name is unchanged", row.vaultName != null && row.vaultName != row.displayName)
    }

    @Test
    fun theDeviceSheetShowsTheFingerprintAndNoRevokeForThisPhone() {
        launch()
        createVault(password)
        openSettingsPage("Devices")
        waitForText("Your devices")
        waitForText("This phone")
        model().devices!!.open(
            model()
                .devices!!
                .rows
                .single()
                .id,
        )
        waitForText("Fingerprint")
        assertTrue(shown("To take it off your vault"))
        assertFalse(shown("Revoke access"))
    }

    @Test
    fun thisPhoneCannotBeRevokedFromTheList() {
        launch()
        createVault(password)
        openSettingsPage("Devices")
        waitForText("This phone")
        val devices = model().devices!!
        val own = devices.rows.single().id
        val done = runBlocking { devices.revoke(own, password, null) }
        assertFalse(done)
        assertEquals(RevokeFailure.NotAllowed, devices.failure)
        assertEquals("nothing changed", 1, devices.rows.size)
    }

    @Test
    fun healthFindsAReusedPasswordAndOpensTheItem() {
        launch()
        createVault(password)
        seedLogin("Alpha Account", "generated-shared-secret-1")
        seedLogin("Beta Account", "generated-shared-secret-1")
        openSettingsPage("Password health")
        waitForText("Needs attention")
        assertTrue(shown("Reused with 1 other item"))
        assertTrue(shown("2 of 2 passwords need attention."))
        clickCd("Alpha Account")
        waitForText("Back to the list")
        androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation()
            .runOnMainSync { model().closeItem() }
        waitForText("Needs attention")
        assertEquals(0, compose.onAllNodesWithText("No problems found").fetchSemanticsNodes().size)
    }

    @Test
    fun healthSaysNoProblemsForAStrongUniquePassword() {
        launch()
        createVault(password)
        seedLogin("Gamma Account", "generated-Strong-unique-4f8d9c2e1b7a-Zq")
        openSettingsPage("Password health")
        waitForText("No problems found")
        assertTrue(shown("Checked 1 password"))
    }

    private fun healthWith(fetcher: BreachRangeFetcher): PasswordHealthModel {
        seedLogin("Delta Account", "generated-Strong-unique-7c1e5a9b3d-Rt")
        return PasswordHealthModel(model().openSession!!, fetcher)
    }

    /** FIG-440: a failing range service ends the check in Unreachable, never in a silent Checking. */
    @Test
    fun aBreachCheckThatCannotReachTheServiceEndsInAnError() {
        launch()
        createVault(password)
        val health =
            healthWith(
                object : BreachRangeFetcher {
                    override suspend fun range(prefix: String): String = error("offline")
                },
            )
        runBlocking { health.load() }
        runBlocking { health.checkBreaches() }
        assertEquals(BreachState.Unreachable, health.breaches)
    }

    /** FIG-440: leaving the screen mid-check cancels it; the button must work again afterwards. */
    @Test
    fun aBreachCheckThatIsCancelledGoesBackToNotChecked() {
        launch()
        createVault(password)
        val health =
            healthWith(
                object : BreachRangeFetcher {
                    override suspend fun range(prefix: String): String = awaitCancellation()
                },
            )
        runBlocking { health.load() }
        runBlocking {
            val job = launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { health.checkBreaches() }
            while (health.breaches != BreachState.Checking) kotlinx.coroutines.yield()
            job.cancel()
            job.join()
        }
        assertEquals(BreachState.NotChecked, health.breaches)
    }
}
