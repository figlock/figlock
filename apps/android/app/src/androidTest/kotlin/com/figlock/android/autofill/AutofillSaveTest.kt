package com.figlock.android.autofill

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.service.credentials.BeginGetCredentialOption
import android.service.credentials.BeginGetCredentialRequest
import android.service.credentials.CredentialProviderService
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import com.figlock.android.FigLockApp
import com.figlock.android.vault.ItemDraft
import com.figlock.android.vault.ItemKind
import com.figlock.android.vault.PasswordThrottle
import com.figlock.android.vault.VaultBrowser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import uniffi.figlock_ffi.VaultSession

/**
 * Saving a login after a form (FIG-375) and answering the Android 14 credential sheet (FIG-383), through the real
 * screen, the real core and the real Keystore. The system's autofill and credential frameworks are not driven: the
 * screen is launched the way the system launches it, with the login held the way the service holds it.
 */
class AutofillSaveTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<FigLockApp>()
    private val password = "generated password autofill save"
    private var session: VaultSession? = null
    private var scenario: ActivityScenario<AutofillAuthActivity>? = null
    private val site = FillTarget.Web("example.com")

    @Before
    fun setUp() {
        app.vault.remove()
        app.throttleStore.save(PasswordThrottle())
        app.liveVault.browser = null
        app.liveVault.editor = null
        app.liveVault.takeSave()
        app.liveVault.takeHandoff()
        val opened = app.vault.commit(app.vault.startCreation(password))
        session = opened
        app.vault
            .editor(opened) {}
            .create(login("Example", "https://example.com", "mira@example.test", "generated-secret-one"))
    }

    @After
    fun tearDown() {
        scenario?.close()
        app.liveVault.browser = null
        app.liveVault.editor = null
        app.liveVault.takeSave()
        app.liveVault
            .takeHandoff()
            ?.session
            ?.close()
        session?.close()
        app.vault.remove()
        app.throttleStore.save(PasswordThrottle())
    }

    private fun login(
        title: String,
        url: String,
        user: String,
        secret: String,
    ): ItemDraft {
        val base =
            ItemDraft
                .new(
                    ItemKind.Login,
                ).copy(title = title)
                .withValue("username", user)
                .withValue("password", secret)
        return base.addUrl().let { it.copy(urls = it.urls.map { entry -> entry.copy(value = url) }) }
    }

    /** The app has the vault open, as after the person unlocked it. */
    private fun openInApp(): VaultBrowser {
        val loaded = VaultBrowser(session!!, app.vault.log())
        runBlocking { loaded.reload() }
        app.liveVault.browser = loaded
        app.liveVault.editor = app.vault.editor(session!!) { loaded.didWrite(it) }
        return loaded
    }

    private fun launch(request: android.content.Intent) {
        scenario = ActivityScenario.launchActivityForResult(request)
    }

    private fun waitForText(text: String) {
        compose.waitUntil(
            60_000,
        ) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun shown(text: String) =
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun click(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private fun waitForClose() = compose.waitUntil(90_000) { scenario!!.state == Lifecycle.State.DESTROYED }

    private fun items(browser: VaultBrowser) = runBlocking { browser.refresh() }.let { browser.liveItems }

    private fun passwordOf(
        browser: VaultBrowser,
        title: String,
    ) = session!!.revealField(browser.liveItems.single { it.title == title }.id, "password")

    @Test
    fun aNewLoginIsAskedAboutAndSavedWithItsSiteAndUser() {
        val live = openInApp()
        app.liveVault.offerSave(
            PendingSave(FillTarget.Web("newsite.test"), "ada", "generated-new-password", "newsite.test"),
        )
        launch(AutofillAuthActivity.saveRequest(app))
        waitForText("Save this login?")
        // The screen names the site and the user, and never the password.
        assertTrue(shown("newsite.test"))
        assertTrue(shown("ada"))
        assertFalse(shown("generated-new-password"))
        click("Save")
        waitForClose()
        assertEquals(Activity.RESULT_CANCELED, scenario!!.result.resultCode)
        items(live)
        val saved = live.liveItems.single { it.title == "newsite.test" }
        assertEquals("ada", saved.fields["username"])
        assertEquals(listOf("https://newsite.test"), saved.websites)
        assertEquals("generated-new-password", passwordOf(live, "newsite.test"))
        assertEquals("the other login is untouched", 2, live.liveItems.size)
    }

    @Test
    fun anAppLoginIsSavedWithItsPackage() {
        val live = openInApp()
        app.liveVault.offerSave(
            PendingSave(FillTarget.App("com.example.app"), "ada", "generated-app-password", "Example app"),
        )
        launch(AutofillAuthActivity.saveRequest(app))
        waitForText("Save this login?")
        click("Save")
        waitForClose()
        items(live)
        assertEquals(
            listOf("androidapp://com.example.app"),
            live.liveItems.single { it.title == "Example app" }.websites,
        )
    }

    @Test
    fun theNameCanBeChangedBeforeSaving() {
        val live = openInApp()
        app.liveVault.offerSave(
            PendingSave(FillTarget.Web("newsite.test"), "ada", "generated-new-password", "newsite.test"),
        )
        launch(AutofillAuthActivity.saveRequest(app))
        waitForText("Save this login?")
        scenario!!.onActivity { it.nameForTest("My new site") }
        click("Save")
        waitForClose()
        items(live)
        assertEquals(1, live.liveItems.count { it.title == "My new site" })
    }

    @Test
    fun aChangedPasswordUpdatesTheLoginOfTheSameUser() {
        val live = openInApp()
        app.liveVault.offerSave(PendingSave(site, "mira@example.test", "generated-changed-password", "example.com"))
        launch(AutofillAuthActivity.saveRequest(app))
        waitForText("Update this login?")
        assertFalse(shown("generated-changed-password"))
        click("Update password")
        waitForClose()
        items(live)
        assertEquals("no new item", 1, live.liveItems.size)
        assertEquals("generated-changed-password", passwordOf(live, "Example"))
    }

    @Test
    fun theSameLoginIsNotAskedAbout() {
        openInApp()
        app.liveVault.offerSave(PendingSave(site, "mira@example.test", "generated-secret-one", "example.com"))
        launch(AutofillAuthActivity.saveRequest(app))
        waitForClose()
        assertEquals(Activity.RESULT_CANCELED, scenario!!.result.resultCode)
    }

    @Test
    fun nothingIsWrittenWhenThePersonSaysNotNow() {
        val live = openInApp()
        app.liveVault.offerSave(
            PendingSave(FillTarget.Web("newsite.test"), "ada", "generated-new-password", "newsite.test"),
        )
        launch(AutofillAuthActivity.saveRequest(app))
        waitForText("Save this login?")
        click("Not now")
        waitForClose()
        items(live)
        assertEquals(1, live.liveItems.size)
    }

    @Test
    fun withNothingHeldTheScreenClosesAtOnce() {
        launch(AutofillAuthActivity.saveRequest(app))
        waitForClose()
        assertEquals(Activity.RESULT_CANCELED, scenario!!.result.resultCode)
    }

    @Test
    fun aLockedVaultIsUnlockedWithThePasswordBeforeAsking() {
        app.liveVault.offerSave(
            PendingSave(FillTarget.Web("newsite.test"), "ada", "generated-new-password", "newsite.test"),
        )
        launch(AutofillAuthActivity.saveRequest(app))
        waitForText("Unlock FigLock")
        scenario!!.onActivity { it.typeForTest(password) }
        click("Unlock")
        waitForText("Save this login?")
        click("Save")
        waitForClose()
        assertNull("the vault the screen opened is closed again", app.liveVault.browser)
        // The login is in the vault folder: opening the vault again shows it.
        val reopened = app.vault.unlock(password, null)
        val loaded = VaultBrowser(reopened, app.vault.log())
        runBlocking { loaded.reload() }
        assertEquals(1, loaded.liveItems.count { it.title == "newsite.test" })
        reopened.close()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun theCredentialSheetGetsOneEntryPerLoginAndTheTappedLoginIsReturned() {
        val live = openInApp()
        val option = BeginGetCredentialOption("o1", "android.credentials.TYPE_PASSWORD_CREDENTIAL", Bundle())
        val request = BeginGetCredentialRequest.Builder().setBeginGetCredentialOptions(listOf(option)).build()
        launch(
            AutofillAuthActivity
                .credentialUnlockRequest(app, site)
                .putExtra(CredentialProviderService.EXTRA_BEGIN_GET_CREDENTIAL_REQUEST, request),
        )
        waitForClose()
        assertEquals(Activity.RESULT_OK, scenario!!.result.resultCode)
        assertNotNull(
            scenario!!.result.resultData.getParcelableExtra(
                CredentialProviderService.EXTRA_BEGIN_GET_CREDENTIAL_RESPONSE,
                android.service.credentials.BeginGetCredentialResponse::class.java,
            ),
        )
        val wanted = live.liveItems.single { it.title == "Example" }
        scenario!!.close()
        launch(AutofillAuthActivity.credentialPickRequest(app, site, wanted.id))
        waitForClose()
        assertEquals(Activity.RESULT_OK, scenario!!.result.resultCode)
        assertNotNull(
            scenario!!.result.resultData.getParcelableExtra(
                CredentialProviderService.EXTRA_GET_CREDENTIAL_RESPONSE,
                android.credentials.GetCredentialResponse::class.java,
            ),
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun aLockedVaultIsUnlockedOnceForTheCredentialSheetAndTheTapNeedsNoSecondUnlock() {
        val option = BeginGetCredentialOption("o1", "android.credentials.TYPE_PASSWORD_CREDENTIAL", Bundle())
        val request = BeginGetCredentialRequest.Builder().setBeginGetCredentialOptions(listOf(option)).build()
        launch(
            AutofillAuthActivity
                .credentialUnlockRequest(app, site)
                .putExtra(CredentialProviderService.EXTRA_BEGIN_GET_CREDENTIAL_REQUEST, request),
        )
        waitForText("Unlock FigLock to fill")
        scenario!!.onActivity { it.typeForTest(password) }
        click("Unlock")
        waitForClose()
        assertEquals(Activity.RESULT_OK, scenario!!.result.resultCode)
        assertNull("the app itself stays locked", app.liveVault.browser)
        // The unlock left the open vault for the tap; the picked login is answered without asking again.
        val handed = app.liveVault.takeHandoff()
        assertNotNull(handed)
        val wanted = handed!!.browser.liveItems.single { it.title == "Example" }
        app.liveVault.hand(handed)
        launch(AutofillAuthActivity.credentialPickRequest(app, site, wanted.id))
        waitForClose()
        assertEquals(Activity.RESULT_OK, scenario!!.result.resultCode)
        assertNull("nothing is left handed over", app.liveVault.takeHandoff())
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun aLoginOfAnotherSiteIsNotOfferedToTheCredentialSheet() {
        openInApp()
        val option = BeginGetCredentialOption("o1", "android.credentials.TYPE_PASSWORD_CREDENTIAL", Bundle())
        val request = BeginGetCredentialRequest.Builder().setBeginGetCredentialOptions(listOf(option)).build()
        launch(
            AutofillAuthActivity
                .credentialUnlockRequest(app, FillTarget.Web("elsewhere.test"))
                .putExtra(CredentialProviderService.EXTRA_BEGIN_GET_CREDENTIAL_REQUEST, request),
        )
        waitForText("No login for this site")
    }
}
