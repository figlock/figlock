package com.figlock.android.vault

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The Rust generator through the real bindings: what the sheet shows is what these return. */
@RunWith(AndroidJUnit4::class)
class GeneratorTest {
    @Test
    fun aPasswordHasTheLengthAndEveryChosenClass() {
        val value = GeneratorSettings(length = 24).generate()!!
        assertEquals(24, value.length)
        assertTrue(value.any { it.isLowerCase() })
        assertTrue(value.any { it.isUpperCase() })
        assertTrue(value.any { it.isDigit() })
        assertTrue(value.any { !it.isLetterOrDigit() })
    }

    @Test
    fun aClassThatIsOffNeverAppears() {
        repeat(20) {
            val value = GeneratorSettings(length = 40, symbols = false, digits = false).generate()!!
            assertTrue(value.all { it.isLetter() })
        }
    }

    @Test
    fun lookalikesAreLeftOutWhenAsked() {
        repeat(20) {
            val value = GeneratorSettings(length = 64, avoidLookalikes = true).generate()!!
            assertFalse(value.any { it in "l1IO0o" })
        }
    }

    @Test
    fun twoPasswordsDiffer() {
        val s = GeneratorSettings()
        assertNotEquals(s.generate(), s.generate())
    }

    @Test
    fun aPassphraseHasTheWordsAndSeparator() {
        val value =
            GeneratorSettings(
                mode = GeneratorMode.Passphrase,
                words = 5,
                separator = GeneratorSeparator.Dot,
            ).generate()!!
        assertEquals(5, value.split('.').size)
    }

    @Test
    fun settingsThatCannotProduceAnythingGiveNothing() {
        assertNull(GeneratorSettings(lower = false, upper = false, digits = false, symbols = false).generate())
        assertNull(GeneratorSettings(length = 7).generate())
    }

    @Test
    fun aShortSimplePasswordIsWeakAndALongRandomOneIsStrong() {
        assertEquals(Rating.Weak, GeneratorSettings.rating("password"))
        assertEquals(Rating.Strong, GeneratorSettings.rating(GeneratorSettings(length = 24).generate()!!))
        assertNull(GeneratorSettings.rating(""))
    }
}
