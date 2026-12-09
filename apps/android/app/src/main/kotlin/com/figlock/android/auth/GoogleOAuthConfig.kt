package com.figlock.android.auth

/**
 * Google sign-in for the phone: authorization code with PKCE S256 and the custom scheme redirect of an Android OAuth
 * client (ADR-0055 decision 4). The client has no secret. Only `drive.appdata` is asked for, and a grant of anything
 * broader is refused, as on the desktop and the iPhone.
 */
data class GoogleOAuthConfig(
    val clientId: String,
) {
    /** The scheme Google derives from a client id: its reverse DNS form. */
    val redirectScheme: String get() = "com.googleusercontent.apps." + clientId.removeSuffix(CLIENT_ID_SUFFIX)

    val redirectUri: String get() = "$redirectScheme:/oauth2redirect"

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
        const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        private const val CLIENT_ID_SUFFIX = ".apps.googleusercontent.com"
    }
}

/** Why a sign-in step failed. No text: the screen words each case. */
enum class SignInFailure {
    /** The person closed the Custom Tab or pressed Cancel. */
    Cancelled,

    /** The person pressed Deny on Google's consent screen. */
    AccessDenied,

    /** Google does not accept this build's client: wrong package or signing key, or a redirect it does not know. */
    ClientRejected,

    /** Google finished the sign-in but gave no refresh token, so the phone could not stay signed in. */
    NoRefreshToken,

    /** Google granted more than the one scope that was asked for. */
    BroaderScope,

    /** Could not reach Google, or it answered with something this app cannot name. */
    Unavailable,
}

/** True when [granted] (Google's space separated scope list) is exactly the drive.appdata scope. */
fun grantsOnlyAppData(granted: String?): Boolean =
    granted?.split(' ')?.filter { it.isNotEmpty() }?.toSet() == setOf(GoogleOAuthConfig.SCOPE)
