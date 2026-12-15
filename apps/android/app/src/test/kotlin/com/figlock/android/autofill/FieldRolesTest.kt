package com.figlock.android.autofill

import android.text.InputType
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test

class FieldRolesTest {
    private val text = InputType.TYPE_CLASS_TEXT

    @Test
    fun theAutofillHintsDecideFirst() {
        assertEquals(FieldRole.Password, classify(FieldInfo(hints = listOf(View.AUTOFILL_HINT_PASSWORD))))
        assertEquals(FieldRole.Username, classify(FieldInfo(hints = listOf(View.AUTOFILL_HINT_USERNAME))))
        assertEquals(FieldRole.Username, classify(FieldInfo(hints = listOf(View.AUTOFILL_HINT_EMAIL_ADDRESS))))
        // A hint wins over an input type that says otherwise.
        val both =
            FieldInfo(
                hints = listOf(View.AUTOFILL_HINT_USERNAME),
                inputType =
                    text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            )
        assertEquals(FieldRole.Username, classify(both))
    }

    @Test
    fun aWebFormIsReadFromItsInputAttributes() {
        assertEquals(FieldRole.Password, classify(FieldInfo(htmlType = "password")))
        assertEquals(FieldRole.Password, classify(FieldInfo(htmlType = "text", htmlAutocomplete = "current-password")))
        assertEquals(FieldRole.Username, classify(FieldInfo(htmlType = "email")))
        assertEquals(FieldRole.Username, classify(FieldInfo(htmlType = "text", htmlAutocomplete = "username")))
        assertEquals(FieldRole.Username, classify(FieldInfo(htmlType = "text", htmlName = "user_login")))
        assertEquals(FieldRole.Other, classify(FieldInfo(htmlType = "text", htmlName = "search")))
    }

    @Test
    fun anAppFormIsReadFromItsInputType() {
        assertEquals(
            FieldRole.Password,
            classify(FieldInfo(inputType = text or InputType.TYPE_TEXT_VARIATION_PASSWORD)),
        )
        assertEquals(
            FieldRole.Password,
            classify(FieldInfo(inputType = text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)),
        )
        assertEquals(
            FieldRole.Password,
            classify(FieldInfo(inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)),
        )
        assertEquals(
            FieldRole.Username,
            classify(FieldInfo(inputType = text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)),
        )
        assertEquals(FieldRole.Username, classify(FieldInfo(inputType = text, idEntry = "login_username")))
    }

    @Test
    fun aFieldThatIsNeitherIsLeftAlone() {
        assertEquals(FieldRole.Other, classify(FieldInfo(inputType = text, idEntry = "search_box")))
        assertEquals(FieldRole.Other, classify(FieldInfo(inputType = InputType.TYPE_CLASS_NUMBER, idEntry = "age")))
        assertEquals(FieldRole.Other, classify(FieldInfo()))
    }
}
