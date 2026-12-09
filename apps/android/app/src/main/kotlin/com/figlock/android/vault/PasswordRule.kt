package com.figlock.android.vault

/**
 * The one rule for a new vault password, the same as iOS and the desktop app: at least 8 characters. The Secret Key
 * carries the entropy the password does not, so the minimum is a typo guard, not a strength claim.
 */
object PasswordRule {
    const val MINIMUM_LENGTH = 8

    fun isLongEnough(password: String): Boolean = password.codePointCount(0, password.length) >= MINIMUM_LENGTH
}
