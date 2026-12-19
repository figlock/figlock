package com.figlock.android.ui

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import com.figlock.android.R
import com.figlock.android.vault.PresenceCheck
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Proves it is the person who holds the phone before another device is let into the vault: the system prompt with a
 * strong biometric or the screen lock. It is not tied to a key (it guards a decision, not a secret), so the screen lock
 * is accepted here, unlike unlocking the vault. A phone with neither answers false.
 */
class ActivityPresenceCheck(
    private val activity: Activity,
) : PresenceCheck {
    override suspend fun confirm(deviceName: String): Boolean {
        val allowed =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (activity.getSystemService(BiometricManager::class.java).canAuthenticate(allowed) !=
            BiometricManager.BIOMETRIC_SUCCESS
        ) {
            return false
        }
        return suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }

            fun finish(passed: Boolean) {
                if (continuation.isActive) continuation.resume(passed)
            }
            BiometricPrompt
                .Builder(activity)
                .setTitle(activity.getString(R.string.devices_add_title))
                .setSubtitle(activity.getString(R.string.devices_add_prompt, deviceName))
                .setAllowedAuthenticators(allowed)
                .build()
                .authenticate(
                    signal,
                    activity.mainExecutor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) =
                            finish(true)

                        override fun onAuthenticationError(
                            errorCode: Int,
                            errString: CharSequence?,
                        ) = finish(false)
                    },
                )
        }
    }
}
