package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VaultItemTest {
    private fun item(
        vararg fields: Pair<String, String>,
        secrets: List<String> = emptyList(),
        kind: ItemKind = ItemKind.Login,
    ) = VaultItem("0".repeat(32), kind, 0L, mapOf(*fields), secrets)

    @Test
    fun anItemWithoutATitleIsUntitled() {
        assertEquals("Untitled", item().title)
        assertEquals("Example", item("title" to "Example").title)
    }

    @Test
    fun theSubtitleIsTheUsernameThenTheProviderThenTheWebsiteThenTheKind() {
        assertEquals("ada", item("username" to "ada", "provider" to "host.example", "url/1" to "example.test").subtitle)
        assertEquals("host.example", item("provider" to "host.example", "url/1" to "example.test").subtitle)
        assertEquals("example.test", item("url/2" to "later.test", "url/1" to "example.test").subtitle)
        assertEquals("API token", item(kind = ItemKind.Token).subtitle)
    }

    @Test
    fun anUnknownTypeIsShownAsADocument() {
        assertEquals(ItemKind.Document, ItemKind.ofWire("something-new"))
        assertEquals(ItemKind.Login, ItemKind.ofWire("login"))
    }

    @Test
    fun detailRowsFollowAFixedOrderAndSkipEmptyValues() {
        val rows =
            item(
                "notes" to "remember",
                "username" to "ada",
                "url/2" to "two.test",
                "url/1" to "one.test",
                "provider" to "",
                "allowed_hosts/b" to "b.test",
                "allowed_hosts/a" to "a.test",
            ).detailRows
        assertEquals(
            listOf(
                "Username" to "ada",
                "Website" to "one.test",
                "Website 2" to "two.test",
                "Allowed host" to "a.test",
                "Allowed host" to "b.test",
                "Notes" to "remember",
            ),
            rows,
        )
    }

    @Test
    fun theCopyShortcutPrefersThePasswordAndFilesAreNotTextSecrets() {
        val login = item(secrets = listOf("password", "totp", "file/x/data"))
        assertEquals("password", login.copyableSecretField)
        assertEquals(listOf("password", "totp"), login.textSecretFields)
        assertEquals("token", item(secrets = listOf("token"), kind = ItemKind.Token).copyableSecretField)
        assertNull(item().copyableSecretField)
    }

    @Test
    fun secretsAreNamedForPeople() {
        val custom = item("custom/a1/name" to "Recovery code", secrets = listOf("custom/a1/value"))
        assertEquals("Recovery code", custom.labelForSecret("custom/a1/value"))
        assertEquals("Secret", item().labelForSecret("custom/zz/value"))
        assertEquals("API_KEY", item().labelForSecret("env/API_KEY"))
        assertEquals("Private key", item().labelForSecret("private_key"))
    }

    @Test
    fun tagsAreSorted() {
        assertEquals(listOf("a", "b"), item("tags/b" to "", "tags/a" to "").tags)
    }
}
