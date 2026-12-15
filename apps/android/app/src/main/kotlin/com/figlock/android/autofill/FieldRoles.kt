package com.figlock.android.autofill

import android.text.InputType
import android.view.View

/** What a field on screen is for, as far as a login form goes. */
enum class FieldRole { Username, Password, Other }

/**
 * Everything the autofill framework tells about one field that decides what it is. Plain data, so the rule below runs
 * (and is tested) without a screen. Nothing here is read off the screen by an accessibility service (ADR-0055 decision 7):
 * these are the hints an app or a browser hands the autofill framework on purpose.
 */
data class FieldInfo(
    val hints: List<String> = emptyList(),
    val inputType: Int = 0,
    /** The `type` attribute of a web `<input>`, when the field is one. */
    val htmlType: String? = null,
    val htmlName: String? = null,
    val htmlAutocomplete: String? = null,
    val idEntry: String? = null,
    val hint: String? = null,
)

/** Tells a password field from a username field from anything else. A field that is none of them is left alone. */
fun classify(field: FieldInfo): FieldRole {
    val hints = field.hints.map { it.lowercase() }
    if (View.AUTOFILL_HINT_PASSWORD.lowercase() in hints) return FieldRole.Password
    if (hints.any { it in USERNAME_HINTS }) return FieldRole.Username
    when (field.htmlAutocomplete?.lowercase()?.trim()) {
        "current-password", "new-password" -> return FieldRole.Password
        "username", "email" -> return FieldRole.Username
    }
    if (field.htmlType.equals("password", ignoreCase = true)) return FieldRole.Password
    if (isPasswordInput(field.inputType)) return FieldRole.Password
    if (field.htmlType.equals("email", ignoreCase = true) || isEmailInput(field.inputType)) return FieldRole.Username
    if (isTextInput(field.inputType) || field.htmlType != null) {
        val words = listOfNotNull(field.htmlName, field.idEntry, field.hint).joinToString(" ").lowercase()
        if (USERNAME_WORDS.any { it in words }) return FieldRole.Username
    }
    return FieldRole.Other
}

private val USERNAME_HINTS =
    setOf(
        View.AUTOFILL_HINT_USERNAME.lowercase(),
        View.AUTOFILL_HINT_EMAIL_ADDRESS.lowercase(),
    )

private val USERNAME_WORDS = listOf("user", "login", "email", "e-mail", "account")

private fun isTextInput(inputType: Int): Boolean = inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT

private fun isPasswordInput(inputType: Int): Boolean {
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_TEXT -> {
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        }

        InputType.TYPE_CLASS_NUMBER -> {
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }

        else -> {
            false
        }
    }
}

private fun isEmailInput(inputType: Int): Boolean {
    if (!isTextInput(inputType)) return false
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
        variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
}
