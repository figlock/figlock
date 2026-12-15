package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.figlock_ffi.DeviceEntry

class DeviceListTest {
    private fun entry(
        id: String,
        name: String?,
        mine: Boolean = false,
        revoked: ULong? = null,
        replacedBy: String? = null,
    ) = DeviceEntry(id, name, "fp-$id", 1_700_000_000_000UL, revoked, mine, replacedBy)

    @Test
    fun `lists live devices with this phone first then by name`() {
        val rows =
            DeviceList.rows(
                listOf(entry("b", "Zed Laptop"), entry("a", "alpha tablet"), entry("m", "Pixel", mine = true)),
                emptyMap(),
            )
        assertEquals(listOf("m", "a", "b"), rows.map { it.id })
    }

    @Test
    fun `leaves out revoked devices and the ones a later device replaces`() {
        val rows =
            DeviceList.rows(
                listOf(
                    entry("a", "Phone", mine = true),
                    entry("r", null, revoked = 5UL),
                    entry("old", "Old laptop", replacedBy = "new"),
                    entry("new", "New laptop"),
                ),
                emptyMap(),
            )
        assertEquals(listOf("a", "new"), rows.map { it.id })
    }

    @Test
    fun `a nickname wins over the vault name and an empty one is ignored`() {
        val rows =
            DeviceList.rows(
                listOf(entry("a", "Pixel 9"), entry("b", "Mac")),
                mapOf(
                    "a" to "Work phone",
                    "b" to " ",
                ),
            )
        assertEquals("Work phone", rows.first { it.id == "a" }.displayName)
        assertEquals("Mac", rows.first { it.id == "b" }.displayName)
    }

    @Test
    fun `a device with no name still has one to show`() {
        assertEquals(DeviceRow.UNNAMED, DeviceList.rows(listOf(entry("a", null)), emptyMap()).single().displayName)
    }

    @Test
    fun `nicknames are trimmed and an empty name takes the nickname away`() {
        val names = DeviceNicknames.InMemory()
        names.set("a", "  Work phone ")
        assertEquals("Work phone", names.all()["a"])
        names.set("a", "   ")
        assertNull(names.all()["a"])
    }
}
