package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeneratorSettingsTest {
    private class Recording(
        private val fail: Boolean = false,
    ) : SecretGenerator {
        var passwordCalls = 0
        var lastPassword: List<Any> = emptyList()
        var lastPassphrase: List<Any> = emptyList()

        override fun password(
            length: Int,
            lower: Boolean,
            upper: Boolean,
            digits: Boolean,
            symbols: Boolean,
            avoidLookalikes: Boolean,
        ): String {
            passwordCalls++
            lastPassword = listOf(length, lower, upper, digits, symbols, avoidLookalikes)
            if (fail) throw uniffi.figlock_ffi.FigLockException.InvalidInput("bad")
            return "pw"
        }

        override fun passphrase(
            words: Int,
            separator: GeneratorSeparator,
            capitalize: Boolean,
            addNumber: Boolean,
        ): String {
            lastPassphrase = listOf(words, separator, capitalize, addNumber)
            return "phrase"
        }

        override fun rating(value: String): Rating = if (value.length > 12) Rating.Strong else Rating.Weak
    }

    @Test
    fun `defaults are a 20 character password with every class`() {
        val s = GeneratorSettings()
        assertEquals(GeneratorMode.Password, s.mode)
        assertEquals(20, s.length)
        assertTrue(s.lower && s.upper && s.digits && s.symbols)
        assertFalse(s.avoidLookalikes)
        assertTrue(s.isValid)
    }

    @Test
    fun `a password needs a length in range and one class`() {
        assertFalse(GeneratorSettings(length = 7).isValid)
        assertFalse(GeneratorSettings(length = 129).isValid)
        assertTrue(GeneratorSettings(length = 8).isValid)
        assertTrue(GeneratorSettings(length = 128).isValid)
        assertFalse(GeneratorSettings(lower = false, upper = false, digits = false, symbols = false).isValid)
        assertTrue(GeneratorSettings(lower = false, upper = false, digits = true, symbols = false).isValid)
    }

    @Test
    fun `a passphrase needs three to sixteen words`() {
        val base = GeneratorSettings(mode = GeneratorMode.Passphrase)
        assertFalse(base.copy(words = 2).isValid)
        assertTrue(base.copy(words = 3).isValid)
        assertTrue(base.copy(words = 16).isValid)
        assertFalse(base.copy(words = 17).isValid)
        // The class toggles do not matter for a passphrase.
        assertTrue(base.copy(lower = false, upper = false, digits = false, symbols = false).isValid)
    }

    @Test
    fun `invalid settings make no call and give nothing`() {
        val g = Recording()
        assertNull(GeneratorSettings(lower = false, upper = false, digits = false, symbols = false).generate(g))
        assertEquals(0, g.passwordCalls)
    }

    @Test
    fun `password settings are passed through unchanged`() {
        val g = Recording()
        val out =
            GeneratorSettings(length = 33, lower = false, symbols = false, avoidLookalikes = true).generate(g)
        assertEquals("pw", out)
        assertEquals(listOf<Any>(33, false, true, true, false, true), g.lastPassword)
    }

    @Test
    fun `passphrase settings are passed through unchanged`() {
        val g = Recording()
        val out =
            GeneratorSettings(
                mode = GeneratorMode.Passphrase,
                words = 4,
                separator = GeneratorSeparator.Dot,
                capitalize = true,
                addNumber = true,
            ).generate(g)
        assertEquals("phrase", out)
        assertEquals(listOf<Any>(4, GeneratorSeparator.Dot, true, true), g.lastPassphrase)
    }

    @Test
    fun `a generator failure gives nothing instead of crashing`() {
        assertNull(GeneratorSettings().generate(Recording(fail = true)))
    }

    @Test
    fun `an empty value has no rating`() {
        val g = Recording()
        assertNull(GeneratorSettings.rating("", g))
        assertEquals(Rating.Weak, GeneratorSettings.rating("short", g))
        assertEquals(Rating.Strong, GeneratorSettings.rating("a-much-longer-value", g))
    }
}
