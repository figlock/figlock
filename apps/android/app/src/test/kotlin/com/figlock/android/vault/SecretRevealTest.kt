package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRevealTest {
    private val clock = FakeScheduler()
    private val reads = mutableListOf<String>()
    private val values = mutableMapOf("password" to "generated-one", "token" to "generated-two")

    private fun reveal() =
        SecretReveal(
            read = {
                reads += it
                values[it]
            },
            scheduler = clock,
        )

    @Test
    fun aSecretIsMaskedUntilShown() {
        val reveal = reveal()
        assertNull(reveal.valueOf("password"))
        assertTrue(reads.isEmpty())
        assertTrue(reveal.show("password"))
        assertEquals("generated-one", reveal.valueOf("password"))
    }

    @Test
    fun itIsMaskedAgainAfterTenSeconds() {
        val reveal = reveal()
        reveal.show("password")
        clock.advance(9_999)
        assertTrue(reveal.isShown("password"))
        clock.advance(1)
        assertFalse(reveal.isShown("password"))
        assertNull(reveal.valueOf("password"))
    }

    @Test
    fun showingAgainRestartsTheTenSeconds() {
        val reveal = reveal()
        reveal.show("password")
        clock.advance(8_000)
        reveal.show("password")
        clock.advance(8_000)
        assertTrue(reveal.isShown("password"))
        clock.advance(2_000)
        assertFalse(reveal.isShown("password"))
    }

    @Test
    fun hidingAllForgetsEveryValueAndCancelsTheTimers() {
        val reveal = reveal()
        reveal.show("password")
        reveal.show("token")
        reveal.hideAll()
        assertNull(reveal.valueOf("password"))
        assertNull(reveal.valueOf("token"))
        reveal.show("token")
        clock.advance(5_000)
        assertTrue("an old timer must not hide a newer reveal", reveal.isShown("token"))
    }

    @Test
    fun aFieldThatCannotBeReadIsMarkedFailedAndNeverShown() {
        val reveal = reveal()
        assertFalse(reveal.show("missing"))
        assertTrue("missing" in reveal.failed)
        assertFalse(reveal.isShown("missing"))
    }

    @Test
    fun copyReadsWithoutShowing() {
        val reveal = reveal()
        assertEquals("generated-one", reveal.valueForCopy("password"))
        assertFalse(reveal.isShown("password"))
    }
}
