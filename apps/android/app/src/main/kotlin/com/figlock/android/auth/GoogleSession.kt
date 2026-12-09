package com.figlock.android.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.core.net.toUri
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import org.json.JSONException
import uniffi.figlock_ffi.AccessTokens
import uniffi.figlock_ffi.StoreFailure
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The phone's Google sign-in and the access tokens the Rust Drive store asks for (ADR-0055 decision 4). Kotlin holds
 * the refresh token, sealed by the Keystore (see [AuthStateStore]); Rust only ever sees a short-lived access token
 * through [AccessTokens].
 */
class GoogleSession(
    context: Context,
    private val config: GoogleOAuthConfig,
    private val store: AuthStateStore,
) : AccessTokens {
    private val service = AuthorizationService(context.applicationContext)
    private val lock = Any()
    private var state: AuthState? = store.load()?.let(::parse)

    val signedIn: Boolean get() = synchronized(lock) { state?.refreshToken != null }

    /** The intent that opens Google's consent page in a Custom Tab. Start it for a result and pass that to [complete]. */
    fun authorizationIntent(): Intent = service.getAuthorizationRequestIntent(authorizationRequest())

    /** The page the Custom Tab opens, for tests to inspect without touching AppAuth's own classes. */
    internal fun authorizationUri(): Uri = authorizationRequest().toUri()

    /** The authorization request: code flow, PKCE S256 (AppAuth adds the challenge), drive.appdata only. */
    internal fun authorizationRequest(): AuthorizationRequest {
        val endpoints =
            AuthorizationServiceConfiguration(
                GoogleOAuthConfig.AUTH_URL.toUri(),
                GoogleOAuthConfig.TOKEN_URL.toUri(),
            )
        return AuthorizationRequest
            .Builder(
                endpoints,
                config.clientId,
                ResponseTypeValues.CODE,
                config.redirectUri.toUri(),
            ).setScope(GoogleOAuthConfig.SCOPE)
            // offline + consent make Google hand out a refresh token every time, not only on the first grant.
            .setPrompt(AuthorizationRequest.Prompt.CONSENT)
            .setAdditionalParameters(mapOf("access_type" to "offline"))
            .build()
    }

    /** Finishes a sign-in from the result of [authorizationIntent]. [onDone] runs on the main thread. */
    fun complete(
        result: Intent?,
        onDone: (SignInFailure?) -> Unit,
    ) {
        val response = result?.let(AuthorizationResponse::fromIntent)
        val error = result?.let(AuthorizationException::fromIntent)
        if (response == null) {
            onDone(error?.let(::failureOf) ?: SignInFailure.Cancelled)
            return
        }
        service.performTokenRequest(response.createTokenExchangeRequest()) { tokens, exchangeError ->
            val fresh = AuthState(response, tokens, exchangeError)
            when {
                tokens == null -> {
                    onDone(exchangeError?.let(::failureOf) ?: SignInFailure.Unavailable)
                }

                !grantsOnlyAppData(tokens.scope ?: response.scope) -> {
                    onDone(SignInFailure.BroaderScope)
                }

                tokens.refreshToken == null -> {
                    onDone(SignInFailure.NoRefreshToken)
                }

                else -> {
                    synchronized(lock) {
                        state = fresh
                        store.save(fresh.jsonSerializeString())
                    }
                    onDone(null)
                }
            }
        }
    }

    fun signOut() {
        synchronized(lock) {
            state = null
            store.clear()
        }
    }

    /** Blocks until Google answers, so call it from a background thread, as the sync engine does. */
    override fun accessToken(): String {
        check(Looper.myLooper() != Looper.getMainLooper()) { "accessToken() waits on the network" }
        val current = synchronized(lock) { state } ?: throw StoreFailure.Unauthorized()
        val done = CountDownLatch(1)
        var token: String? = null
        var failure: AuthorizationException? = null
        current.performActionWithFreshTokens(service) { access, _, error ->
            token = access
            failure = error
            done.countDown()
        }
        if (!done.await(REFRESH_TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw StoreFailure.Unavailable()
        val granted = token
        if (granted == null) {
            if (failure.refused()) {
                signOut()
                throw StoreFailure.Unauthorized()
            }
            throw StoreFailure.Unavailable()
        }
        synchronized(lock) { if (state === current) store.save(current.jsonSerializeString()) }
        return granted
    }

    /** The last token was refused with 401: the next [accessToken] refreshes. */
    override fun invalidate() {
        synchronized(lock) { state?.needsTokenRefresh = true }
    }

    private fun parse(json: String): AuthState? =
        try {
            AuthState.jsonDeserialize(json)
        } catch (_: JSONException) {
            null
        }

    private fun failureOf(error: AuthorizationException): SignInFailure =
        when {
            error.type == AuthorizationException.TYPE_GENERAL_ERROR &&
                error.code == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW.code -> {
                SignInFailure.Cancelled
            }

            error.error == "access_denied" -> {
                SignInFailure.AccessDenied
            }

            error.error == "invalid_client" || error.error == "invalid_request" ||
                error.error == "redirect_uri_mismatch" -> {
                SignInFailure.ClientRejected
            }

            else -> {
                SignInFailure.Unavailable
            }
        }

    /** Google says the refresh token is dead (revoked, expired or for another client), not that it was unreachable. */
    private fun AuthorizationException?.refused(): Boolean =
        this != null && type == AuthorizationException.TYPE_OAUTH_TOKEN_ERROR &&
            (error == "invalid_grant" || error == "invalid_client")

    private companion object {
        const val REFRESH_TIMEOUT_SECONDS = 30L
    }
}
