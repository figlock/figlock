package com.figlock.android.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The Secret Key and Recovery Key fields group what is typed or pasted through the Rust core, like the iPhone. */
@RunWith(AndroidJUnit4::class)
class KeyFieldFormatTest {
    private fun typed(text: String) = formatKeyField(TextFieldValue(text, TextRange(text.length)))

    @Test
    fun aDashFollowsEveryFourCharactersAsTheKeyIsTyped() {
        var shown = TextFieldValue("")
        for (c in "fl1abcdefgh") {
            shown =
                formatKeyField(TextFieldValue(shown.text + c, TextRange(shown.text.length + 1)))
        }
        assertEquals("FL1-ABCD-EFGH", shown.text)
        assertEquals(shown.text.length, shown.selection.end)
    }

    @Test
    fun aPastedKeyWithoutDashesOrWithSpacesGetsItsDashes() {
        assertEquals("FL1-ABCD-EFGH-JKMN", typed("fl1abcdefghjkmn").text)
        assertEquals("FL1-ABCD-EFGH-JKMN", typed("FL1 ABCD EFGH JKMN").text)
        assertEquals("FL1-ABCD-EFGH-JKMN", typed("FL1-ABCD-EFGH-JKMN").text)
    }

    @Test
    fun aRecoveryKeyIsGroupedToo() {
        assertEquals("FLR1-ABCD-EFGH", typed("flr1abcdefgh").text)
    }

    @Test
    fun theCaretStaysBesideTheCharacterItWasBeside() {
        val typedInTheMiddle = formatKeyField(TextFieldValue("FL1-ABCXD-EFGH", TextRange(8)))
        assertEquals("FL1-ABCX-DEFG-H", typedInTheMiddle.text)
        assertEquals(8, typedInTheMiddle.selection.end)
    }
}

/** The pairing code field groups what is typed, pasted or scanned through the Rust core. */
@RunWith(AndroidJUnit4::class)
class CodeFieldFormatTest {
    private fun typed(text: String) = formatCodeField(TextFieldValue(text, TextRange(text.length)))

    @Test
    fun aDashFollowsEveryFourCharactersAsTheCodeIsTyped() {
        var shown = TextFieldValue("")
        for (c in "abcdefgh") {
            shown = formatCodeField(TextFieldValue(shown.text + c, TextRange(shown.text.length + 1)))
        }
        assertEquals("ABCD-EFGH", shown.text)
        assertEquals(shown.text.length, shown.selection.end)
    }

    @Test
    fun aPastedCodeWithoutDashesOrWithSpacesGetsItsDashes() {
        assertEquals("ABCD-EFGH-JKMN-PQRS-TVWX", typed("abcdefghjkmnpqrstvwx").text)
        assertEquals("ABCD-EFGH-JKMN", typed("abcd efgh jkmn").text)
    }
}
