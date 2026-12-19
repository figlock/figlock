package com.figlock.android.autofill

import android.app.PendingIntent
import android.content.Context
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.provider.AuthenticationAction
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPasswordOption
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.PasswordCredentialEntry
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import com.figlock.android.FigLockApp
import com.figlock.android.R
import com.figlock.android.vault.VaultItem
import com.figlock.android.vault.VaultStatus

/**
 * FigLock in the Android 14 credential sheet (ADR-0055 decision 7, FIG-383), next to the autofill service and with the
 * same rules: the vault the app has open is shared, a locked vault gets one "Unlock FigLock" entry that opens the
 * unlock screen (fingerprint, then password), only the login the person picked is returned, and matching is by website
 * or by app, never a package to a domain. The service runs in the app's process and keeps nothing after the answer.
 * Passwords only: no passkeys yet, and no saving through this sheet (FIG-375 saves from the autofill callback).
 */
@RequiresApi(34)
class FigLockCredentialService : CredentialProviderService() {
    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>,
    ) {
        val options = request.beginGetCredentialOptions.filterIsInstance<BeginGetPasswordOption>()
        val target = request.callingAppInfo?.let(::targetOf)
        if (options.isEmpty() || target == null || (target as? FillTarget.App)?.packageName == packageName) {
            callback.onResult(BeginGetCredentialResponse())
            return
        }
        val app = application as FigLockApp
        val open = app.liveVault.browser
        val response =
            when {
                open != null -> {
                    BeginGetCredentialResponse(
                        credentialEntries = entriesFor(this, candidates(open.liveItems, target), target, options),
                    )
                }

                app.vault.status() is VaultStatus.Ready -> {
                    val unlock =
                        AuthenticationAction(
                            getString(R.string.autofill_unlock_entry),
                            AutofillAuthActivity.credentialUnlock(this, target),
                        )
                    BeginGetCredentialResponse(authenticationActions = listOf(unlock))
                }

                else -> {
                    BeginGetCredentialResponse()
                }
            }
        if (!cancellationSignal.isCanceled) callback.onResult(response)
    }

    /** Saving through the credential sheet is not offered: an empty answer, so the sheet lists no FigLock entry. */
    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>,
    ) {
        callback.onResult(BeginCreateCredentialResponse())
    }

    /** FigLock keeps no sign-in state for apps, so there is nothing to clear. */
    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>,
    ) {
        callback.onResult(null)
    }

    private fun targetOf(info: CallingAppInfo): FillTarget? {
        // A browser the platform trusts (Google's list of privileged apps) reports the page it is signing in to.
        val origin =
            runCatching { info.getOrigin(assets.open(PRIVILEGED_BROWSERS).bufferedReader().use { it.readText() }) }
                .getOrNull()
        return targetFor(info.packageName, origin)
    }

    private companion object {
        const val PRIVILEGED_BROWSERS = "privileged_browsers.json"
    }
}

/** One entry per login, each opening the answer for that login only. */
@RequiresApi(34)
internal fun entriesFor(
    context: Context,
    items: List<VaultItem>,
    target: FillTarget,
    options: List<BeginGetPasswordOption>,
): List<PasswordCredentialEntry> {
    val option = options.firstOrNull() ?: return emptyList()
    return items.map { item ->
        val pending: PendingIntent = AutofillAuthActivity.credentialPick(context, target, item.id)
        val username = item.fields["username"].orEmpty().ifEmpty { item.title }
        PasswordCredentialEntry
            .Builder(context, username, pending, option)
            .setDisplayName(item.title)
            .build()
    }
}
