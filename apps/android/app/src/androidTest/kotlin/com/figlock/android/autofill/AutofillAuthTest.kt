package com.figlock.android.autofill

import android.app.Activity
import android.service.autofill.Dataset
import android.service.autofill.FillResponse
import android.view.View
import android.view.autofill.AutofillManager
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.figlock.android.FigLockApp
import com.figlock.android.vault.ItemDraft
import com.figlock.android.vault.ItemKind
import com.figlock.android.vault.PasswordThrottle
import com.figlock.android.vault.VaultBrowser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import uniffi.figlock_ffi.VaultSession

/**
 * The screen an autofill suggestion opens (FIG-185), with the real core and the real Keystore. The system's autofill
 * framework is not driven: the screen is launched the way a suggestion launches it, with ids of fields made on a view.
 */
class AutofillAuthTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<FigLockApp>()
    private val password = "generated password autofill one"
    private var session: VaultSession? = null
    private var browser: VaultBrowser? = null
    private var scenario: ActivityScenario<AutofillAuthActivity>? = null

    private val form: LoginForm by lazy {
        val username = View(app).autofillId
        val secret = View(app).autofillId
        LoginForm(username, secret, FillTarget.Web("example.com"))
    }

    @Before
    fun setUp() {
        app.vault.remove()
        app.throttleStore.save(PasswordThrottle())
        app.liveVault.browser = null
        val pending = app.vault.startCreation(password)
        val opened = app.vault.commit(pending)
        session = opened
        val editor = app.vault.editor(opened) {}
        editor.create(login("Example", "https://example.com", "mira@example.test", "generated-secret-one"))
        editor.create(login("Elsewhere", "https://elsewhere.test", "mira@elsewhere.test", "generated-secret-two"))
    }

    @After
    fun tearDown() {
        scenario?.close()
        app.liveVault.browser = null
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

    private fun open(): VaultBrowser {
        val loaded = VaultBrowser(session!!, app.vault.log())
        runBlocking { loaded.reload() }
        browser = loaded
        return loaded
    }

    private fun launch(
        target: FillTarget = FillTarget.Web("example.com"),
        itemId: String? = null,
    ) {
        scenario = ActivityScenario.launchActivityForResult(AutofillAuthActivity.intentFor(app, form, target, itemId))
    }

    private fun waitForText(text: String) {
        compose.waitUntil(
            60_000,
        ) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun answer() = scenario!!.result

    @Test
    fun anOpenVaultAnswersTheTappedLoginAndNothingElse() {
        val live = open()
        app.liveVault.browser = live
        val wanted = live.liveItems.single { it.title == "Example" }
        launch(itemId = wanted.id)
        compose.waitUntil(30_000) { scenario!!.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        val result = answer()
        assertEquals(Activity.RESULT_OK, result.resultCode)
        val reply =
            result.resultData.getParcelableExtra(
                AutofillManager.EXTRA_AUTHENTICATION_RESULT,
                Dataset::class.java,
            )
        assertNotNull("one dataset for the one login", reply)
    }

    @Test
    fun aLoginOfAnotherSiteIsNeverReturned() {
        val live = open()
        app.liveVault.browser = live
        val other = live.liveItems.single { it.title == "Elsewhere" }
        launch(itemId = other.id)
        waitForText("No login for this site")
        compose.onNode(hasText("Close") and hasClickAction()).performClick()
        compose.waitUntil(30_000) { scenario!!.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        assertEquals(Activity.RESULT_CANCELED, answer().resultCode)
        assertNull(
            answer().resultData?.getParcelableExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, Dataset::class.java),
        )
    }

    @Test
    fun aLockedVaultAsksForThePasswordThenAnswersWithOneFillResponse() {
        launch()
        waitForText("Unlock FigLock to fill")
        // A wrong password opens nothing.
        scenario!!.onActivity { it.typeForTest("generated wrong password") }
        compose.onNode(hasText("Unlock") and hasClickAction()).performClick()
        waitForText("is not right")
        scenario!!.onActivity { it.typeForTest(password) }
        compose.onNode(hasText("Unlock") and hasClickAction()).performClick()
        compose.waitUntil(90_000) { scenario!!.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        val result = answer()
        assertEquals(Activity.RESULT_OK, result.resultCode)
        val reply =
            result.resultData.getParcelableExtra(
                AutofillManager.EXTRA_AUTHENTICATION_RESULT,
                FillResponse::class.java,
            )
        assertNotNull(reply)
        assertTrue(app.liveVault.browser == null)
    }
}
