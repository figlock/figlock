package com.figlock.android.autofill

import com.figlock.android.vault.ItemKind
import com.figlock.android.vault.VaultItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveMatchingTest {
    private val site = FillTarget.Web("example.com")
    private val passwords = mutableMapOf<String, String>()

    private fun login(
        id: String,
        username: String,
        url: String = "https://example.com",
        updated: Long = 0L,
    ) = VaultItem(
        id,
        ItemKind.Login,
        updated,
        mapOf("title" to id, "username" to username, "url/a" to url),
        listOf("password"),
    )

    private fun decide(
        items: List<VaultItem>,
        username: String = "ada",
        password: String = "generated-one",
        target: FillTarget = site,
    ) = decideSave(items, target, username, password) { passwords[it] }

    @Test
    fun aLoginForANewUserIsNew() {
        assertEquals(SaveDecision.New, decide(emptyList()))
        assertEquals(SaveDecision.New, decide(listOf(login("a", "grace"))))
    }

    @Test
    fun theSameLoginIsNotAskedAbout() {
        passwords["a"] = "generated-one"
        assertEquals(SaveDecision.Same, decide(listOf(login("a", "ada"))))
        // A username matches without regard to case or spaces.
        assertEquals(SaveDecision.Same, decide(listOf(login("a", "Ada ")), username = " ada"))
    }

    @Test
    fun aChangedPasswordUpdatesTheNewestLoginOfTheUser() {
        passwords["old"] = "x"
        passwords["new"] = "y"
        val decision = decide(listOf(login("old", "ada", updated = 1), login("new", "ada", updated = 2)))
        assertEquals("new", (decision as SaveDecision.Update).item.id)
    }

    @Test
    fun aLoginMatchingAnyStoredCopyIsTheSame() {
        passwords["old"] = "generated-one"
        passwords["new"] = "y"
        assertEquals(
            SaveDecision.Same,
            decide(listOf(login("old", "ada", updated = 1), login("new", "ada", updated = 2))),
        )
    }

    @Test
    fun anItemForAnotherSiteOrAnAppIsNotTheSameLogin() {
        passwords["a"] = "generated-one"
        assertEquals(SaveDecision.New, decide(listOf(login("a", "ada", url = "https://other.test"))))
        assertEquals(SaveDecision.New, decide(listOf(login("a", "ada")), target = FillTarget.App("com.example.app")))
    }

    @Test
    fun anAppLoginMatchesItsPackage() {
        passwords["a"] = "other"
        val app = FillTarget.App("com.example.app")
        val item = login("a", "ada", url = "androidapp://com.example.app")
        assertTrue(decide(listOf(item), target = app) is SaveDecision.Update)
    }

    @Test
    fun theWebsiteOfASavedLoginNamesTheSiteOrTheApp() {
        assertEquals("https://example.com", websiteFor(site))
        assertEquals("androidapp://com.example.app", websiteFor(FillTarget.App("com.example.app")))
        // What is saved is what matching finds again.
        assertEquals(site, FillTarget.Web(hostOf(websiteFor(site))!!))
        assertEquals("com.example.app", appOf(websiteFor(FillTarget.App("com.example.app"))))
    }

    @Test
    fun aSubmittedLoginIsHeldOnceAndOnlyForAWhile() {
        var now = 1_000L
        val live = LiveVault(clock = { now })
        assertNull(live.takeSave())
        live.offerSave(PendingSave(site, "ada", "pw", "example.com"))
        assertNotNull(live.takeSave())
        assertNull("taken once", live.takeSave())
        live.offerSave(PendingSave(site, "ada", "pw", "example.com"))
        now += LiveVault.SAVE_WINDOW_MS + 1
        assertNull("expired", live.takeSave())
    }

    @Test
    fun aCredentialRequestIsAnAppUnlessATrustedBrowserNamesTheOrigin() {
        assertEquals(FillTarget.App("com.example.app"), targetFor("com.example.app", null))
        assertEquals(FillTarget.Web("example.com"), targetFor("com.android.chrome", "https://www.example.com"))
        assertNull(
            "an origin that is not a web address offers nothing",
            targetFor("com.android.chrome", "android:apk-key-hash:abc"),
        )
    }
}
