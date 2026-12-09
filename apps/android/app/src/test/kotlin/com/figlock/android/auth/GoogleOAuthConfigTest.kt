package com.figlock.android.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleOAuthConfigTest {
    private val config = GoogleOAuthConfig("1234-generated.apps.googleusercontent.com")

    @Test
    fun redirectIsTheClientIdReversed() {
        assertEquals("com.googleusercontent.apps.1234-generated", config.redirectScheme)
        assertEquals("com.googleusercontent.apps.1234-generated:/oauth2redirect", config.redirectUri)
    }

    @Test
    fun onlyTheAppDataScopeIsAccepted() {
        assertTrue(grantsOnlyAppData(GoogleOAuthConfig.SCOPE))
        assertTrue(grantsOnlyAppData(" ${GoogleOAuthConfig.SCOPE} "))
    }

    @Test
    fun anythingBroaderOrMissingIsRefused() {
        assertFalse(grantsOnlyAppData(null))
        assertFalse(grantsOnlyAppData(""))
        assertFalse(grantsOnlyAppData("${GoogleOAuthConfig.SCOPE} https://www.googleapis.com/auth/drive"))
        assertFalse(grantsOnlyAppData("https://www.googleapis.com/auth/drive"))
    }
}
