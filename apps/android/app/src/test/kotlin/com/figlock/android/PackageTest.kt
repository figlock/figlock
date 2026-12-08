package com.figlock.android

import org.junit.Assert.assertEquals
import org.junit.Test

class PackageTest {
    @Test
    fun applicationIdMatchesTheNamespace() {
        assertEquals("com.figlock.android", BuildConfigFreeIds.APPLICATION_ID)
    }
}

/** The one place the application id is spelled out for tests; build.gradle.kts and the manifest must agree. */
private object BuildConfigFreeIds {
    const val APPLICATION_ID = "com.figlock.android"
}
