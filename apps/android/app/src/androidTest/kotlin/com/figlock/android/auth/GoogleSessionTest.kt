package com.figlock.android.auth

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The sign-in request, built by the real AppAuth on a device, and the signed-out state. No network. */
class GoogleSessionTest {
    @get:Rule val folder = TemporaryFolder()

    private val config = GoogleOAuthConfig("1234-generated.apps.googleusercontent.com")

    private fun session() =
        GoogleSession(
            InstrumentationRegistry.getInstrumentation().targetContext,
            config,
            AuthStateStore(File(folder.root, "google.auth"), KeystoreSealer("figlock-test-sealer", "google-auth-test")),
        )

    @Test
    fun theRequestIsACodeFlowWithPkceForTheAppDataScopeOnly() {
        val uri = session().authorizationUri()
        assertEquals("accounts.google.com", uri.host)
        assertEquals("code", uri.getQueryParameter("response_type"))
        assertEquals("1234-generated.apps.googleusercontent.com", uri.getQueryParameter("client_id"))
        assertEquals(config.redirectUri, uri.getQueryParameter("redirect_uri"))
        assertEquals(GoogleOAuthConfig.SCOPE, uri.getQueryParameter("scope"))
        assertEquals("S256", uri.getQueryParameter("code_challenge_method"))
        assertNotNull(uri.getQueryParameter("code_challenge"))
        assertEquals("offline", uri.getQueryParameter("access_type"))
        assertEquals("consent", uri.getQueryParameter("prompt"))
        assertNull(uri.getQueryParameter("client_secret"))
    }

    @Test
    fun theIntentThatOpensTheCustomTabBuilds() {
        assertNotNull(session().authorizationIntent())
    }

    @Test
    fun aFreshInstallIsSignedOut() {
        assertFalse(session().signedIn)
    }

    @Test
    fun theAccountEmailComesFromADriveAboutReplyOnly() {
        assertEquals("ada@example.test", accountEmailFromAbout("""{"user":{"emailAddress":" ada@example.test "}}"""))
        assertNull(accountEmailFromAbout("""{"user":{}}"""))
        assertNull(accountEmailFromAbout("""{"user":{"emailAddress":"not an address"}}"""))
        assertNull(accountEmailFromAbout("not json"))
    }

    @Test
    fun aSignedOutSessionKnowsNoAccount() {
        val session = session()
        assertNull(session.accountEmail)
        assertNull(session.refreshAccountEmail { _, _ -> error("signed out: no request") })
    }
}
