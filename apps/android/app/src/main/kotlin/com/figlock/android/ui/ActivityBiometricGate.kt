package com.figlock.android.ui

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import com.figlock.android.R
import com.figlock.android.vault.BiometricGate
import com.figlock.android.vault.GateResult
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.crypto.Cipher
import kotlin.coroutines.resume

/**
 * The system fingerprint prompt through the platform `BiometricPrompt` (API 30 and up has `CryptoObject` with Class 3
 * authenticators, and the app's minSdk is 33). Strong biometrics only: there is no device credential button, so a PIN
 * can never open the vault (ADR-0046, ADR-0055 decision 6).
 */
class ActivityBiometricGate(
    private val activity: Activity,
) : BiometricGate {
    override fun available(): Boolean =
        activity
            .getSystemService(BiometricManager::class.java)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    override suspend fun authenticate(cipher: Cipher): GateResult =
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }

            fun finish(result: GateResult) {
                if (continuation.isActive) continuation.resume(result)
            }
            val executor = activity.mainExecutor
            val prompt =
                BiometricPrompt
                    .Builder(activity)
                    .setTitle(activity.getString(R.string.quick_prompt_title))
                    .setSubtitle(activity.getString(R.string.quick_prompt_subtitle))
                    .setNegativeButton(activity.getString(R.string.quick_prompt_password), executor) { _, _ ->
                        finish(GateResult.Cancelled)
                    }.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .build()
            prompt.authenticate(
                BiometricPrompt.CryptoObject(cipher),
                signal,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val used = result.cryptoObject?.cipher
                        finish(if (used != null) GateResult.Passed(used) else GateResult.Failed)
                    }

                    override fun onAuthenticationError(
                        errorCode: Int,
                        errString: CharSequence?,
                    ) {
                        finish(
                            when (errorCode) {
                                BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT,
                                BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT,
                                -> GateResult.LockedOut

                                BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                                BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                                -> GateResult.Cancelled

                                else -> GateResult.Failed
                            },
                        )
                    }
                },
            )
        }
}
