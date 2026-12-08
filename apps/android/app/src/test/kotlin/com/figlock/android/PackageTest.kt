package com.figlock.android

import org.junit.Assert.assertEquals
import org.junit.Test

class PackageTest {
    @Test
    fun applicationIdMatchesTheNamespace() {
        assertEquals(BuildConfig::class.java.packageName, BuildConfig.APPLICATION_ID)
    }
}
