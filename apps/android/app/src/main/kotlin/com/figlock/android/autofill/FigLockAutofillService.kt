package com.figlock.android.autofill

import android.app.assist.AssistStructure
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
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
        val response =
            if (open == null) {
                if (app.vault.status() is VaultStatus.Ready) lockedResponse(form, target) else null
            } else {
                openResponse(open.liveItems, form, target)
            }
        if (cancellationSignal.isCanceled) return
        callback.onSuccess(response)
    }

    /** Saving a new login from a form is not offered: no [android.service.autofill.SaveInfo] is ever sent. */
    override fun onSaveRequest(
        request: SaveRequest,
        callback: SaveCallback,
    ) {
        callback.onSuccess()
    }

    /**
     * The vault is locked: one entry that opens the unlock screen, which fills and returns the answer. It is a dataset
     * with its own authentication, not a response-level one: the system fills the dataset the screen returns at once,
     * where a returned response would only list datasets again and show nothing when they carry no presentation.
     */
    private fun lockedResponse(
        form: LoginForm,
        target: FillTarget,
    ): FillResponse {
        val view = RemoteViews(packageName, R.layout.autofill_item)
        view.setTextViewText(R.id.autofill_title, getString(R.string.autofill_unlock_entry))
        view.setTextViewText(R.id.autofill_subtitle, getString(R.string.autofill_unlock_entry_note))
        val dataset = Dataset.Builder(view)
        // The values are not the real ones: the unlock screen returns the login that replaces them.
        for (id in form.ids) dataset.setValue(id, null)
        dataset.setAuthentication(AutofillAuthActivity.pending(this, form, target, itemId = null).intentSender)
        return FillResponse.Builder().addDataset(dataset.build()).build()
    }

    /** The vault is open: one entry per matching login, each opening the fill for that login only. */
    private fun openResponse(
        items: List<VaultItem>,
        form: LoginForm,
        target: FillTarget,
    ): FillResponse? {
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
        return response.build()
    }
}

/** Find the username and password fields in [structure], and who is asking. */
internal fun readForm(structure: AssistStructure): LoginForm {
    val fields = mutableListOf<FormField>()
    var focusedPassword: FormField? = null
    for (index in 0 until structure.windowNodeCount) {
        walk(structure.getWindowNodeAt(index).rootViewNode) { node ->
            val id = node.autofillId
            if (id != null && node.autofillType == View.AUTOFILL_TYPE_TEXT) {
                val role = classify(infoOf(node))
                if (role != FieldRole.Other) {
                    val field = FormField(id, role, node.webDomain?.takeIf { it.isNotBlank() })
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
    return LoginForm(username?.id, password?.id, target)
}

/** A classified field and the web origin its own node reports. */
internal class FormField(
    val id: AutofillId,
    val role: FieldRole,
    val webDomain: String?,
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
