package com.figlock.android.autofill

import android.app.assist.AssistStructure
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import com.figlock.android.FigLockApp
import com.figlock.android.R
import com.figlock.android.vault.VaultItem
import com.figlock.android.vault.VaultStatus

/** The login form found in a screen: its fields and who is asking. */
class LoginForm(
    val usernameId: AutofillId?,
    val passwordId: AutofillId?,
    val target: FillTarget?,
    /** What was typed, only when the form was read for a save; a fill never reads the values. */
    val username: String? = null,
    val password: String? = null,
) {
    val ids: List<AutofillId> get() = listOfNotNull(usernameId, passwordId)
}

/**
 * FigLock as an Android autofill service (ADR-0055 decision 7). It fills a username and a password in apps and in
 * browsers that support third party autofill. It runs in the app's own process and shares the open vault: with no open
 * vault the suggestion is an "Unlock FigLock" entry that opens a small unlock screen, never a password derivation here.
 * One secret is returned per fill, only for the login the person picked, and nothing is kept after the answer. Nothing is
 * read off the screen beyond what the framework hands over, and there is no accessibility service.
 */
class FigLockAutofillService : AutofillService() {
    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback,
    ) {
        val structure = request.fillContexts.lastOrNull()?.structure
        if (structure == null) {
            callback.onSuccess(null)
            return
        }
        val form = readForm(structure)
        val target = form.target
        // FigLock's own screens are never filled, and a form with neither field has nothing to fill.
        if (target == null || form.ids.isEmpty() || (target as? FillTarget.App)?.packageName == packageName) {
            callback.onSuccess(null)
            return
        }
        val app = application as FigLockApp
        val open = app.liveVault.browser
        val ready = open != null || app.vault.status() is VaultStatus.Ready
        // Nothing to fill from and nowhere to save to: no vault on this phone.
        val builder =
            when {
                open == null && ready -> lockedResponse(form, target)
                open != null -> openResponse(open.liveItems, form, target) ?: FillResponse.Builder()
                else -> null
            }
        if (cancellationSignal.isCanceled) return
        callback.onSuccess(builder?.let { finish(it, form) })
    }

    /**
     * Ask the system to call [onSaveRequest] when the person submits a form with a password field, so a new login can
     * be offered for saving (FIG-375). A form with no password field (the first step of a sign-in) is not offered. A
     * response with nothing to fill still carries it. Null when there is neither a dataset nor something to save.
     */
    private fun finish(
        builder: FillResponse.Builder,
        form: LoginForm,
    ): FillResponse? {
        val password = form.passwordId
        if (password != null) {
            val info = SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_PASSWORD, arrayOf(password))
            form.usernameId?.let { info.setOptionalIds(arrayOf(it)) }
            builder.setSaveInfo(info.build())
        }
        return runCatching { builder.build() }.getOrNull()
    }

    /**
     * The person submitted a form we offered to save. The login is held for the confirm screen, which asks first: the
     * vault may be locked, and nothing is written without a yes. When the open vault already holds exactly this login
     * there is nothing to ask. The password never goes through an intent.
     */
    override fun onSaveRequest(
        request: SaveRequest,
        callback: SaveCallback,
    ) {
        val structure = request.fillContexts.lastOrNull()?.structure
        val form = structure?.let { readForm(it, withValues = true) }
        val target = form?.target
        val password = form?.password.orEmpty()
        if (target == null || password.isBlank() || (target as? FillTarget.App)?.packageName == packageName) {
            callback.onSuccess()
            return
        }
        val username = form?.username.orEmpty().trim()
        val app = application as FigLockApp
        val open = app.liveVault.browser
        if (open != null) {
            val decision =
                decideSave(open.liveItems, target, username, password) { id ->
                    runCatching { open.session.revealField(id, "password") }.getOrNull()
                }
            if (decision == SaveDecision.Same) {
                callback.onSuccess()
                return
            }
        } else if (app.vault.status() !is VaultStatus.Ready) {
            callback.onSuccess()
            return
        }
        app.liveVault.offerSave(PendingSave(target, username, password, titleFor(target)))
        callback.onSuccess(AutofillAuthActivity.saveIntent(this).intentSender)
    }

    /** The name a new login starts with: the site, or the app's name when the phone tells it. */
    private fun titleFor(target: FillTarget): String =
        when (target) {
            is FillTarget.Web -> {
                target.host
            }

            is FillTarget.App -> {
                runCatching {
                    packageManager.getApplicationLabel(
                        packageManager.getApplicationInfo(target.packageName, 0),
                    )
                }.getOrNull()
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: target.packageName
            }
        }

    /**
     * The vault is locked: one entry that opens the unlock screen, which fills and returns the answer. It is a dataset
     * with its own authentication, not a response-level one: the system fills the dataset the screen returns at once,
     * where a returned response would only list datasets again and show nothing when they carry no presentation.
     */
    private fun lockedResponse(
        form: LoginForm,
        target: FillTarget,
    ): FillResponse.Builder {
        val view = RemoteViews(packageName, R.layout.autofill_item)
        view.setTextViewText(R.id.autofill_title, getString(R.string.autofill_unlock_entry))
        view.setTextViewText(R.id.autofill_subtitle, getString(R.string.autofill_unlock_entry_note))
        val dataset = Dataset.Builder(view)
        // The values are not the real ones: the unlock screen returns the login that replaces them.
        for (id in form.ids) dataset.setValue(id, null)
        dataset.setAuthentication(AutofillAuthActivity.pending(this, form, target, itemId = null).intentSender)
        return FillResponse.Builder().addDataset(dataset.build())
    }

    /** The vault is open: one entry per matching login, each opening the fill for that login only. */
    private fun openResponse(
        items: List<VaultItem>,
        form: LoginForm,
        target: FillTarget,
    ): FillResponse.Builder? {
        val found = candidates(items, target)
        if (found.isEmpty()) return null
        val response = FillResponse.Builder()
        for (item in found) {
            val view = RemoteViews(packageName, R.layout.autofill_item)
            view.setTextViewText(R.id.autofill_title, item.title)
            view.setTextViewText(R.id.autofill_subtitle, item.fields["username"].orEmpty())
            val dataset = Dataset.Builder(view)
            // The values are not the real ones: the dataset needs the person's tap, which fetches the one login.
            for (id in form.ids) dataset.setValue(id, null)
            dataset.setAuthentication(AutofillAuthActivity.pending(this, form, target, item.id).intentSender)
            response.addDataset(dataset.build())
        }
        return response
    }
}

/** Find the username and password fields in [structure], and who is asking. */
internal fun readForm(
    structure: AssistStructure,
    withValues: Boolean = false,
): LoginForm {
    val fields = mutableListOf<FormField>()
    var focusedPassword: FormField? = null
    for (index in 0 until structure.windowNodeCount) {
        walk(structure.getWindowNodeAt(index).rootViewNode) { node ->
            val id = node.autofillId
            if (id != null && node.autofillType == View.AUTOFILL_TYPE_TEXT) {
                val role = classify(infoOf(node))
                if (role != FieldRole.Other) {
                    val typed =
                        if (withValues) {
                            node.autofillValue
                                ?.takeIf { it.isText }
                                ?.textValue
                                ?.toString()
                        } else {
                            null
                        }
                    val field = FormField(id, role, node.webDomain?.takeIf { it.isNotBlank() }, typed)
                    fields += field
                    if (role == FieldRole.Password && node.isFocused) focusedPassword = field
                }
            }
        }
    }
    val password = focusedPassword ?: fields.firstOrNull { it.role == FieldRole.Password }
    val username =
        if (password != null) {
            // The login field is the last one before the password; a form without one is a password-only form.
            fields.takeWhile { it !== password }.lastOrNull { it.role == FieldRole.Username }
        } else {
            fields.firstOrNull { it.role == FieldRole.Username }
        }
    val target =
        targetOf(listOfNotNull(username, password).map { it.webDomain }, structure.activityComponent?.packageName)
    return LoginForm(username?.id, password?.id, target, username?.value, password?.value)
}

/** A classified field and the web origin its own node reports. */
internal class FormField(
    val id: AutofillId,
    val role: FieldRole,
    val webDomain: String?,
    val value: String? = null,
)

/**
 * Who is asking, from the web domains of the fields that would be filled. Fields that report different domains (a
 * frame from another origin inside a page) get no target, so nothing is filled. No domain at all means the app.
 */
internal fun targetOf(
    fieldDomains: List<String?>,
    appPackage: String?,
): FillTarget? {
    val distinct = fieldDomains.map { it?.let(::hostOf) }.distinct()
    if (distinct.size > 1) return null
    val host = distinct.singleOrNull()
    if (host != null) return FillTarget.Web(host)
    if (fieldDomains.any { it != null }) return null
    return appPackage?.let(FillTarget::App)
}

private fun walk(
    node: AssistStructure.ViewNode,
    visit: (AssistStructure.ViewNode) -> Unit,
) {
    visit(node)
    for (child in 0 until node.childCount) walk(node.getChildAt(child), visit)
}

private fun infoOf(node: AssistStructure.ViewNode): FieldInfo {
    val attributes =
        node.htmlInfo
            ?.attributes
            ?.associate { it.first.lowercase() to it.second }
            .orEmpty()
    return FieldInfo(
        hints = node.autofillHints?.toList().orEmpty(),
        inputType = node.inputType,
        htmlType = attributes["type"],
        htmlName = attributes["name"] ?: attributes["id"],
        htmlAutocomplete = attributes["autocomplete"],
        idEntry = node.idEntry,
        hint = node.hint,
    )
}
