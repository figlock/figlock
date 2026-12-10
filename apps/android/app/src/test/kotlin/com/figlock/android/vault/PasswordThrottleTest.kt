package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordThrottleTest {
    private val t0 = 1_000_000L

    @Test
    fun theFirstTwoWrongPasswordsAreFree() {
        var throttle = PasswordThrottle()
        assertEquals(3, throttle.triesLeft(t0))
        throttle = throttle.recordFailure(t0)
        assertEquals(2, throttle.triesLeft(t0))
        throttle = throttle.recordFailure(t0)
        assertEquals(1, throttle.triesLeft(t0))
        assertFalse(throttle.isPaused(t0))
    }

    @Test
    fun theThirdWrongPasswordPausesForAMinute() {
        val throttle = (1..3).fold(PasswordThrottle()) { it, _ -> it.recordFailure(t0) }
        assertTrue(throttle.isPaused(t0 + 59_999))
        assertNull(throttle.triesLeft(t0 + 59_999))
        assertFalse(throttle.isPaused(t0 + 60_000))
    }

    @Test
    fun afterAPauseOneMoreTryIsAllowedAndAWrongOneDoublesThePause() {
        var throttle = (1..3).fold(PasswordThrottle()) { it, _ -> it.recordFailure(t0) }
        val later = t0 + 60_000
        assertEquals(1, throttle.triesLeft(later))
        throttle = throttle.recordFailure(later)
        assertTrue(throttle.isPaused(later + 119_999))
        assertFalse(throttle.isPaused(later + 120_000))
    }

    @Test
    fun thePauseNeverPassesAnHour() {
        val throttle = (1..40).fold(PasswordThrottle()) { it, _ -> it.recordFailure(t0) }
        assertEquals(t0 + PasswordThrottle.LONGEST_PAUSE_MS, throttle.pausedUntilMs)
    }

    @Test
    fun aRightPasswordClearsTheCount() {
        val throttle = (1..4).fold(PasswordThrottle()) { it, _ -> it.recordFailure(t0) }.recordSuccess()
        assertEquals(PasswordThrottle(), throttle)
    }

    @Test
    fun passwordsShorterThanEightCharactersAreRefused() {
        assertFalse(PasswordRule.isLongEnough("short"))
        assertTrue(PasswordRule.isLongEnough("long enough"))
        // Counted in characters, not UTF-16 units: eight emoji are eight characters.
        assertTrue(PasswordRule.isLongEnough("🔑".repeat(8)))
        assertFalse(PasswordRule.isLongEnough("🔑".repeat(7)))
    }
}
