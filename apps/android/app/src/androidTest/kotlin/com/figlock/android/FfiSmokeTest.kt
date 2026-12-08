package com.figlock.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Calls the real Rust core through the app's own code on a device. A release build runs this once (ADR-0055
 * decision 10) so a missing R8 or JNA keep rule fails CI instead of the first customer.
 */
@RunWith(AndroidJUnit4::class)
class FfiSmokeTest {
    @Test
    fun theCoreGeneratesAPasswordOfTheRequestedLength() {
        val first = CoreCheck.password(24)
        val second = CoreCheck.password(24)
        assertNotNull(first)
        assertEquals(24, first?.length)
        assertNotEquals(first, second)
    }

    @Test
    fun badInputFailsInsteadOfCrashing() {
        // A length the core refuses: the error crosses the boundary as an exception and the app handles it.
        assertEquals(null, CoreCheck.password(2))
    }
}
