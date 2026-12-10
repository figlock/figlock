package com.figlock.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CountdownTest {
    @Test
    fun showsMinutesAndSeconds() {
        assertEquals("1:00", formatCountdown(60_000))
        assertEquals("0:59", formatCountdown(59_000))
        assertEquals("59:30", formatCountdown(3_570_000))
    }

    @Test
    fun roundsUpSoAPausedEntryNeverShowsZero() {
        assertEquals("0:01", formatCountdown(1))
        assertEquals("0:01", formatCountdown(999))
        assertEquals("0:00", formatCountdown(0))
        assertEquals("0:00", formatCountdown(-5))
    }

    @Test
    fun secretKeyShowsInRowsOfThreeGroups() {
        assertEquals(
            "FL1-AAAA-BBBB\nCCCC-DDDD-EEEE\nFFFF-GGGG",
            secretKeyRows("FL1-AAAA-BBBB-CCCC-DDDD-EEEE-FFFF-GGGG"),
        )
        assertEquals(
            "FL1-AAAA-BBBB\nCCCC-DDDD-EEEE\nFFFF-GGGG-HHHH",
            secretKeyRows("FL1-AAAA-BBBB-CCCC-DDDD-EEEE-FFFF-GGGG-HHHH"),
        )
    }
}
