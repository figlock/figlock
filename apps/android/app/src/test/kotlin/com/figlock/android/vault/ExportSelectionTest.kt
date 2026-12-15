package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportSelectionTest {
    private fun item(
        id: String,
        title: String,
        username: String = "",
    ) = VaultItem(id.padEnd(32, '0'), ItemKind.Login, 0L, mapOf("title" to title, "username" to username), emptyList())

    private val fastmail = item("a", "Fastmail", "mira@example.com")
    private val github = item("b", "GitHub token")
    private val apple = item("c", "apple id", "mira@example.com")
    private val numeric = item("d", "1Password")
    private val all = listOf(github, numeric, fastmail, apple)

    @Test
    fun toggleAddsThenRemoves() {
        val once = ExportSelection().toggled(fastmail.id)
        assertEquals(1, once.count)
        assertTrue(fastmail.id in once.ids)
        assertEquals(0, once.toggled(fastmail.id).count)
    }

    @Test
    fun allOfSelectsEveryItemGivenAndIsAllSaysSo() {
        val everything = ExportSelection().allOf(all)
        assertEquals(4, everything.count)
        assertTrue(everything.isAll(all))
        assertFalse(everything.toggled(github.id).isAll(all))
    }

    @Test
    fun noItemsIsNeverAll() {
        assertFalse(ExportSelection().isAll(emptyList()))
    }

    @Test
    fun matchingIgnoresCaseAndLooksAtTheSubtitleToo() {
        assertEquals(all, ExportSelection.matching(all, "  "))
        assertEquals(listOf(fastmail), ExportSelection.matching(all, "FASTMAIL"))
        assertEquals(listOf(fastmail, apple), ExportSelection.matching(all, "mira@"))
        assertEquals(emptyList<VaultItem>(), ExportSelection.matching(all, "zzz"))
    }

    @Test
    fun groupedPutsTitlesUnderTheirFirstLetterAndNonLettersLast() {
        val groups = ExportSelection.grouped(all)
        assertEquals(listOf("A", "F", "G", "#"), groups.map { it.first })
        assertEquals(listOf(apple), groups[0].second)
        assertEquals(listOf(numeric), groups.last().second)
    }
}
