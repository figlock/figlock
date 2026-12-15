package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.figlock_ffi.BreachHit
import uniffi.figlock_ffi.HealthFinding

class HealthRowsTest {
    private fun finding(
        id: String,
        weak: UInt? = null,
        reused: UInt = 0u,
        old: ULong? = null,
    ) = HealthFinding(id, weak, reused, old)

    @Test
    fun `puts breached first then weak then reused then old`() {
        val rows =
            HealthRows.merge(
                listOf(
                    finding("old", old = 800UL),
                    finding("reused", reused = 2u),
                    finding("weak", weak = 20u),
                    finding("b"),
                ),
                listOf(BreachHit("b", 5UL)),
            )
        assertEquals(listOf("b", "weak", "reused", "old"), rows.map { it.id })
    }

    @Test
    fun `a breach alone makes a row`() {
        val row = HealthRows.merge(emptyList(), listOf(BreachHit("x", 3UL))).single()
        assertEquals(3L, row.breached)
        assertNull(row.weakBits)
        assertTrue(row.severe)
    }

    @Test
    fun `reused and old alone are not severe`() {
        val rows = HealthRows.merge(listOf(finding("a", reused = 1u), finding("b", old = 400UL)), emptyList())
        assertTrue(rows.none { it.severe })
    }

    @Test
    fun `a breach joins the finding of the same item`() {
        val row = HealthRows.merge(listOf(finding("a", weak = 12u, reused = 1u)), listOf(BreachHit("a", 9UL))).single()
        assertEquals(9L, row.breached)
        assertEquals(12, row.weakBits)
        assertEquals(1, row.reusedWith)
    }
}
