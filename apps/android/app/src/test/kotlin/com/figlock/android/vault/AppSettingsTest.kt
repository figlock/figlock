package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    @Test
    fun anUnknownOrMissingValueFallsBackToTheDefaults() {
        assertEquals(Appearance.System, Appearance.of(null))
        assertEquals(Appearance.System, Appearance.of("sepia"))
        assertEquals(AutoLock.FiveMinutes, AutoLock.of(null))
        assertEquals(AutoLock.FiveMinutes, AutoLock.of("forever"))
    }

    @Test
    fun everyChoiceReadsBackFromItsStoredName() {
        Appearance.entries.forEach { assertEquals(it, Appearance.of(it.stored)) }
        AutoLock.entries.forEach { assertEquals(it, AutoLock.of(it.stored)) }
    }

    @Test
    fun theStoredNamesAreUnique() {
        assertEquals(
            Appearance.entries.size,
            Appearance.entries
                .map { it.stored }
                .toSet()
                .size,
        )
        assertEquals(
            AutoLock.entries.size,
            AutoLock.entries
                .map { it.stored }
                .toSet()
                .size,
        )
    }

    @Test
    fun immediatelyLocksOnAnyReturn() {
        assertTrue(AutoLock.Immediately.locksAfter(leftAtMs = 1_000, nowMs = 1_000))
        assertTrue(AutoLock.Immediately.locksAfter(leftAtMs = 1_000, nowMs = 1_001))
    }

    @Test
    fun aTimedSettingLocksOnlyOnceThatTimeHasPassed() {
        val left = 10_000L
        assertFalse(AutoLock.OneMinute.locksAfter(left, left + 59_999))
        assertTrue(AutoLock.OneMinute.locksAfter(left, left + 60_000))
        assertFalse(AutoLock.FiveMinutes.locksAfter(left, left + 299_999))
        assertTrue(AutoLock.FiveMinutes.locksAfter(left, left + 300_000))
        assertFalse(AutoLock.FifteenMinutes.locksAfter(left, left + 899_999))
        assertTrue(AutoLock.FifteenMinutes.locksAfter(left, left + 900_000))
    }

    @Test
    fun aClockThatWentBackwardsLocks() {
        assertTrue(AutoLock.FifteenMinutes.locksAfter(leftAtMs = 50_000, nowMs = 10_000))
    }

    @Test
    fun theInMemoryStoreKeepsWhatWasSet() {
        val settings = AppSettings.InMemory()
        assertEquals(Appearance.System, settings.appearance)
        assertEquals(AutoLock.DEFAULT, settings.autoLock)
        settings.appearance = Appearance.Dark
        settings.autoLock = AutoLock.Immediately
        assertEquals(Appearance.Dark, settings.appearance)
        assertEquals(AutoLock.Immediately, settings.autoLock)
    }
}
