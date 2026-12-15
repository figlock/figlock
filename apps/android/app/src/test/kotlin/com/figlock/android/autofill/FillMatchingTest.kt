package com.figlock.android.autofill

import com.figlock.android.vault.ItemKind
import com.figlock.android.vault.VaultItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FillMatchingTest {
    private fun login(
        id: String,
        vararg websites: String,
        kind: ItemKind = ItemKind.Login,
        updated: Long = 0L,
        deleted: Boolean = false,
    ) = VaultItem(
        id.padEnd(32, '0'),
        kind,
        updated,
        mapOf("title" to id) + websites.mapIndexed { i, url -> "url/$i" to url },
        listOf("password"),
        deleted,
    )

    @Test
    fun aHostIsReadFromAUrlWithOrWithoutAScheme() {
        assertEquals("example.com", hostOf("https://www.example.com/login?x=1"))
        assertEquals("example.com", hostOf("Example.com"))
        assertEquals("accounts.example.com", hostOf("http://accounts.example.com:8080/"))
        assertNull(hostOf(""))
        assertNull(hostOf("androidapp://com.example.app"))
    }

    @Test
    fun anAppIsReadFromItsScheme() {
        assertEquals("com.example.app", appOf("androidapp://com.example.app"))
        assertNull(appOf("https://example.com"))
    }

    @Test
    fun aSiteMatchesItsOwnHostAndItsSubdomainsButNotALookAlike() {
        val item = login("a", "https://example.com")
        assertTrue(matches(item, FillTarget.Web("example.com")))
        assertTrue(matches(item, FillTarget.Web("www.example.com")))
        assertTrue(matches(item, FillTarget.Web("login.example.com")))
        assertFalse(matches(item, FillTarget.Web("example.com.evil.test")))
        assertFalse(matches(item, FillTarget.Web("notexample.com")))
        assertFalse(matches(item, FillTarget.Web("com")))
    }

    @Test
    fun aSubdomainLoginDoesNotAnswerForItsParent() {
        val item = login("a", "https://login.example.com")
        assertFalse(matches(item, FillTarget.Web("example.com")))
        assertTrue(matches(item, FillTarget.Web("login.example.com")))
    }

    @Test
    fun anAppIsMatchedOnlyByItsPackageNeverByAWebsite() {
        val web = login("a", "https://example.com")
        val app = login("b", "androidapp://com.example.app")
        assertFalse(matches(web, FillTarget.App("com.example.app")))
        assertTrue(matches(app, FillTarget.App("com.example.app")))
        assertFalse(matches(app, FillTarget.App("com.example.other")))
        // A package name is never a host.
        assertFalse(matches(app, FillTarget.Web("com.example.app")))
    }

    @Test
    fun onlyLiveLoginsAreOffered() {
        assertFalse(matches(login("a", "https://example.com", kind = ItemKind.Note), FillTarget.Web("example.com")))
        assertFalse(matches(login("a", "https://example.com", deleted = true), FillTarget.Web("example.com")))
        assertFalse(matches(login("a"), FillTarget.Web("example.com")))
    }

    @Test
    fun candidatesAreNewestFirstAndCapped() {
        val items = (1..8).map { login("item$it", "https://example.com", updated = it.toLong()) }
        val offered = candidates(items + login("other", "https://elsewhere.test"), FillTarget.Web("example.com"))
        assertEquals(MAX_OFFERED, offered.size)
        assertEquals(listOf(8L, 7L, 6L, 5L, 4L), offered.map { it.updatedMs })
    }

    @Test
    fun aTargetIsTheWebDomainOfTheFilledFields() {
        assertEquals(FillTarget.Web("bank.com"), targetOf(listOf("www.bank.com", "bank.com"), "org.chrome"))
        assertEquals(FillTarget.Web("bank.com"), targetOf(listOf("bank.com"), "org.chrome"))
        assertEquals(FillTarget.App("com.example.app"), targetOf(listOf(null, null), "com.example.app"))
    }

    @Test
    fun fieldsFromDifferentOriginsAreNeverFilled() {
        assertNull(targetOf(listOf("bank.com", "evil.example"), "org.chrome"))
        assertNull(targetOf(listOf(null, "evil.example"), "org.chrome"))
        assertNull(targetOf(listOf("evil.example", null), "org.chrome"))
    }
}
