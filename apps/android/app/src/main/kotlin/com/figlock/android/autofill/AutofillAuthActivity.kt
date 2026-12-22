package com.figlock.android.autofill

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Password
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.credentials.GetCredentialResponse
import androidx.credentials.PasswordCredential
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPasswordOption
import androidx.credentials.provider.PendingIntentHandler
import androidx.lifecycle.lifecycleScope
import com.figlock.android.FigLockApp
import com.figlock.android.R
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.theme.FigLockTheme
import com.figlock.android.ui.ActivityBiometricGate
import com.figlock.android.ui.CenteredScaffold
import com.figlock.android.ui.ErrorText
import com.figlock.android.ui.FigLockLogo
import com.figlock.android.ui.GroupCard
import com.figlock.android.ui.LabeledField
import com.figlock.android.ui.PasswordField
import com.figlock.android.ui.PlainButton
import com.figlock.android.ui.PrimaryButton
import com.figlock.android.ui.SecureWindow
import com.figlock.android.ui.SettingsRow
import com.figlock.android.ui.flText
import com.figlock.android.vault.Appearance
import com.figlock.android.vault.ItemDraft
import com.figlock.android.vault.ItemKind
import com.figlock.android.vault.PasswordThrottle
import com.figlock.android.vault.QuickOpen
import com.figlock.android.vault.UnlockException
import com.figlock.android.vault.UnlockFailure
import com.figlock.android.vault.VaultBrowser
import com.figlock.android.vault.VaultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.VaultSession
import java.util.concurrent.atomic.AtomicInteger

/**
 * The screen an autofill suggestion opens (ADR-0055 decision 7). It answers one fill:
 *
 * - the app has the vault open: it reveals the one login the person tapped and returns it;
 * - the vault is locked: it opens it with the fingerprint (quick unlock) and, when that is off or ended, with the
 *   password, the only place an autofill call derives a key. It then picks the matching login (asking when there are
 *   several) and returns it.
 *
 * A vault it opened itself is closed again as soon as the answer is given. It never returns more than one login.
 *
 * The same screen answers the Android 14 credential sheet (FIG-383). Its first step unlocks and answers with one entry
 * per matching login, handing the open vault to its second step, which returns the one login that was tapped, so the
 * person unlocks once. It also answers one save (FIG-375): after the person submits a form, the same unlock steps run, then the screen asks
 * whether to add the login (or update the one with the same user and a new password) and writes it through the vault.
 * The password is never shown, and nothing is written before the person says yes.
 */
class AutofillAuthActivity : ComponentActivity() {
    /** What this screen was opened for. */
    private enum class Mode { Fill, Save, CredentialUnlock, CredentialPick }

    private sealed interface Phase {
        data object Working : Phase

        data object Password : Phase

        data class Choose(
            val items: List<VaultItem>,
        ) : Phase

        /** Ask whether to save the submitted login; [existing] is the login to update, or null for a new one. */
        data class Confirm(
            val existing: VaultItem?,
        ) : Phase

        data object Saving : Phase

        data object SaveFailed : Phase

        data object NoMatch : Phase

        data object Unavailable : Phase
    }

    private var phase by mutableStateOf<Phase>(Phase.Working)
    private var problem by mutableStateOf<Boolean?>(null)
    private var busy by mutableStateOf(false)
    private var needsSecretKey by mutableStateOf(false)
    private var typedSecretKey by mutableStateOf("")
    private val password = TextFieldState()

    /** Set when the screen was opened to save a submitted login instead of filling one. */
    private var save: PendingSave? = null
    private var saveTitle by mutableStateOf("")
    private var saveSession: VaultSession? = null

    private var mode = Mode.Fill
    private var usernameId: AutofillId? = null
    private var passwordId: AutofillId? = null
    private lateinit var target: FillTarget
    private var itemId: String? = null

    /** A vault this screen opened itself; closed when the answer is given. */
    private var opened: VaultSession? = null
    private var browser: VaultBrowser? = null

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usernameId = intent.getParcelableExtra(EXTRA_USERNAME_ID, AutofillId::class.java)
        passwordId = intent.getParcelableExtra(EXTRA_PASSWORD_ID, AutofillId::class.java)
        itemId = intent.getStringExtra(EXTRA_ITEM_ID)
        val kind = intent.getStringExtra(EXTRA_TARGET_KIND)
        val value = intent.getStringExtra(EXTRA_TARGET)
        mode = Mode.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_MODE) } ?: Mode.Fill
        if (mode == Mode.CredentialUnlock || mode == Mode.CredentialPick) {
            if (value == null) {
                cancel()
                return
            }
            target = if (kind == KIND_APP) FillTarget.App(value) else FillTarget.Web(value)
        } else if (mode == Mode.Save) {
            val pending = (application as FigLockApp).liveVault.takeSave()
            if (pending == null) {
                cancel()
                return
            }
            save = pending
            saveTitle = pending.title
            target = pending.target
        } else {
            if (value == null || (usernameId == null && passwordId == null)) {
                cancel()
                return
            }
            target = if (kind == KIND_APP) FillTarget.App(value) else FillTarget.Web(value)
        }
        val appearance = (application as FigLockApp).appSettings.appearance
        setContent {
            val dark =
                when (appearance) {
                    Appearance.System -> isSystemInDarkTheme()
                    Appearance.Light -> false
                    Appearance.Dark -> true
                }
            FigLockTheme(darkTheme = dark) {
                SecureWindow()
                AuthScreen()
            }
        }
        lifecycleScope.launch { start() }
    }

    private suspend fun start() {
        val app = application as FigLockApp
        val live = app.liveVault.browser
        if (live != null && answerFrom(live)) return
        if (mode == Mode.CredentialPick) {
            // The unlock step of the credential sheet left the open vault for this one tap.
            app.liveVault.takeHandoff()?.let {
                opened = it.session
                browser = it.browser
                if (answer(it.browser.liveItems, it.session)) return
            }
        }
        // Locked: the fingerprint first, then the password.
        val ids = withContext(Dispatchers.IO) { app.vault.quickUnlockIds() }
        val gate = ActivityBiometricGate(this)
        if (ids != null && gate.available() && withContext(Dispatchers.IO) { app.quickUnlock.isOn(ids.first) }) {
            when (val result = app.quickUnlock.open(gate, ids.first, ids.second)) {
                is QuickOpen.Opened -> {
                    val session = withContext(Dispatchers.IO) { runCatching { app.vault.unlockWith(result.key) } }
                    result.key.close()
                    session.getOrNull()?.let { if (answerFromNew(it)) return }
                }

                is QuickOpen.Ended, QuickOpen.Cancelled, QuickOpen.NotOn -> {
                    Unit
                }
            }
        }
        needsSecretKey = !withContext(Dispatchers.IO) { app.vault.keepsSecretKey() }
        phase = Phase.Password
    }

    /** Open the vault with the password and the Secret Key, when this phone does not keep it. Argon2id runs here. */
    private fun submitPassword() {
        if (busy) return
        val app = application as FigLockApp
        busy = true
        problem = null
        val typed = typedSecretKey.trim().takeIf { it.isNotEmpty() && needsSecretKey }
        val text = password.text.toString()
        lifecycleScope.launch {
            val now = System.currentTimeMillis()
            var throttle = withContext(Dispatchers.IO) { app.throttleStore.load() }
            if (throttle.isPaused(now)) {
                busy = false
                problem = true
                return@launch
            }
            val result = withContext(Dispatchers.Default) { runCatching { app.vault.unlock(text, typed) } }
            val session = result.getOrNull()
            if (session == null) {
                if ((result.exceptionOrNull() as? UnlockException)?.failure == UnlockFailure.WrongCredentials) {
                    throttle = throttle.recordFailure(now)
                    withContext(Dispatchers.IO) { app.throttleStore.save(throttle) }
                }
                busy = false
                problem = true
                return@launch
            }
            withContext(Dispatchers.IO) { app.throttleStore.save(PasswordThrottle()) }
            password.clearText()
            busy = false
            if (!answerFromNew(session)) phase = Phase.Unavailable
        }
    }

    /** Use the vault the app has open. False when it closed under us, and the unlock steps have to run. */
    private suspend fun answerFrom(live: VaultBrowser): Boolean = answer(live.liveItems, live.session)

    /** Use a vault this screen just opened: read its items first, close it when the answer is given. */
    private suspend fun answerFromNew(session: VaultSession): Boolean {
        opened = session
        val app = application as FigLockApp
        val loaded = VaultBrowser(session, app.vault.log())
        loaded.reload()
        browser = loaded
        return answer(loaded.liveItems, session)
    }

    private suspend fun answer(
        items: List<VaultItem>,
        session: VaultSession,
    ): Boolean {
        if (mode == Mode.Save) return askToSave(items, session)
        if (mode == Mode.CredentialUnlock) return offerCredentials(items, session)
        val wanted = itemId
        val pool =
            if (wanted != null) {
                items.filter { it.id == wanted && matches(it, target) }
            } else {
                candidates(items, target)
            }
        when {
            pool.isEmpty() -> {
                phase = Phase.NoMatch
            }

            pool.size == 1 -> {
                return deliver(pool.single(), session)
            }

            else -> {
                phase = Phase.Choose(pool)
            }
        }
        return true
    }

    /**
     * The credential sheet asked for logins and the vault is open now: answer with one entry per match. A vault this
     * screen opened stays open for [LiveVault.HANDOFF_WINDOW_MS] for the tap that picks one.
     */
    private fun offerCredentials(
        items: List<VaultItem>,
        session: VaultSession,
    ): Boolean {
        val pool = candidates(items, target)
        if (pool.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            phase = Phase.NoMatch
            return true
        }
        val request = PendingIntentHandler.retrieveBeginGetCredentialRequest(intent)
        val options = request?.beginGetCredentialOptions.orEmpty().filterIsInstance<BeginGetPasswordOption>()
        val entries = entriesFor(this, pool, target, options)
        if (entries.isEmpty()) {
            phase = Phase.Unavailable
            return true
        }
        val app = application as FigLockApp
        val opening = browser
        if (opened != null && opening != null) {
            app.liveVault.hand(LiveVault.Handoff(session, opening))
            // The next screen closes it now; this one must not.
            opened = null
            browser = null
        }
        val result = Intent()
        PendingIntentHandler.setBeginGetCredentialResponse(
            result,
            BeginGetCredentialResponse(credentialEntries = entries),
        )
        setResult(RESULT_OK, result)
        finish()
        return true
    }

    /** The vault is open: see whether the submitted login is new, a changed password, or already there. */
    private suspend fun askToSave(
        items: List<VaultItem>,
        session: VaultSession,
    ): Boolean {
        val pending = save ?: return false
        saveSession = session
        val decision =
            withContext(Dispatchers.IO) {
                decideSave(items, pending.target, pending.username, pending.password) { id ->
                    runCatching { session.revealField(id, "password") }.getOrNull()
                }
            }
        when (decision) {
            SaveDecision.Same -> cancel()
            SaveDecision.New -> phase = Phase.Confirm(null)
            is SaveDecision.Update -> phase = Phase.Confirm(decision.item)
        }
        return true
    }

    /** The person said yes: write the new login, or the new password of the existing one. */
    private fun confirmSave(existing: VaultItem?) {
        val pending = save ?: return
        val session = saveSession ?: return
        val app = application as FigLockApp
        phase = Phase.Saving
        lifecycleScope.launch {
            val written =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val editor =
                            app.liveVault.editor
                                ?: app.vault.editor(session) { path ->
                                    browser?.didWrite(path)
                                    app.sync.noteChange()
                                }
                        if (existing == null) {
                            editor.create(newLogin(pending, saveTitle))
                        } else {
                            editor.update(ItemDraft.editing(existing).withValue("password", pending.password))
                        }
                    }.isSuccess
                }
            if (!written) {
                phase = Phase.SaveFailed
                return@launch
            }
            // The list the app shows picks the change up now, not at the next sync.
            app.liveVault.browser?.refresh()
            Toast.makeText(this@AutofillAuthActivity, R.string.autofill_saved, Toast.LENGTH_SHORT).show()
            cancel()
        }
    }

    /** Return the one login to the app that asked. */
    private suspend fun deliver(
        item: VaultItem,
        session: VaultSession,
    ): Boolean {
        val secret =
            withContext(Dispatchers.IO) { runCatching { session.revealField(item.id, "password") }.getOrNull() }
                ?: return false
        if (mode == Mode.CredentialPick) {
            val result = Intent()
            val username = item.fields["username"].orEmpty().ifEmpty { item.title }
            PendingIntentHandler.setGetCredentialResponse(
                result,
                GetCredentialResponse(PasswordCredential(username, secret)),
            )
            setResult(RESULT_OK, result)
            finish()
            return true
        }
        val dataset = Dataset.Builder()
        usernameId?.let { dataset.setValue(it, AutofillValue.forText(item.fields["username"].orEmpty())) }
        passwordId?.let { dataset.setValue(it, AutofillValue.forText(secret)) }
        // Both suggestions (a login of an open vault, and "Unlock FigLock") are datasets with their own authentication,
        // so the answer is always the one dataset the system fills at once.
        setResult(
            RESULT_OK,
            Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset.build()),
        )
        finish()
        return true
    }

    private fun choose(item: VaultItem) {
        val session = browser?.session ?: (application as FigLockApp).liveVault.browser?.session ?: return
        lifecycleScope.launch { if (!deliver(item, session)) phase = Phase.Unavailable }
    }

    /** For tests: type into the password field, which the screen owns. */
    internal fun typeForTest(text: String) {
        password.setTextAndPlaceCursorAtEnd(text)
    }

    /** For tests: type a name for the login being saved. */
    internal fun nameForTest(text: String) {
        saveTitle = text
    }

    private fun cancel() {
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        opened?.let {
            runCatching { it.lock() }
            runCatching { it.close() }
        }
        opened = null
        browser = null
        save = null
        saveSession = null
        password.clearText()
        super.onDestroy()
    }

    @Composable
    private fun AuthScreen() {
        val current = phase
        if (current is Phase.Working) return
        // A message with nothing to type: the logo, title and line in the middle and the one action at the foot, as on
        // the welcome screen.
        val message =
            when (current) {
                Phase.NoMatch -> R.string.autofill_none_title to R.string.autofill_none_lead
                Phase.Unavailable -> R.string.autofill_unlock_title to R.string.autofill_unavailable
                Phase.SaveFailed -> R.string.autofill_save_failed_title to R.string.autofill_save_failed
                else -> null
            }
        if (message != null) {
            CenteredScaffold(
                title = stringResource(message.first),
                subtitle = stringResource(message.second),
            ) { PrimaryButton(stringResource(R.string.autofill_close), ::cancel) }
            return
        }
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(FLSpace.s4),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s4),
            ) {
                FigLockLogo(56.dp)
                when (current) {
                    Phase.Password -> PasswordStep()
                    is Phase.Choose -> ChooseStep(current.items)
                    is Phase.Confirm -> SaveStep(current.existing)
                    Phase.Saving -> SavingStep()
                    Phase.NoMatch, Phase.Unavailable, Phase.SaveFailed, Phase.Working -> Unit
                }
            }
        }
    }

    @Composable
    private fun Heading(
        title: Int,
        lead: Int,
    ) {
        Text(
            stringResource(title),
            style = flText(FLText.xl2, FLWeight.bold),
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(lead), style = flText(FLText.md, color = FigLock.colors.textSecondary))
    }

    @Composable
    private fun PasswordStep() {
        Heading(R.string.autofill_unlock_title, R.string.autofill_unlock_lead)
        PasswordField(stringResource(R.string.field_password), password)
        if (needsSecretKey) {
            LabeledField(
                label = stringResource(R.string.unlock_secret_key_field),
                value = typedSecretKey,
                onValueChange = { typedSecretKey = it },
                mono = true,
                formatKey = true,
            )
        }
        if (problem == true) {
            // The Secret Key is only asked for when this phone does not hold it, so only then can it be the problem.
            ErrorText(
                stringResource(
                    if (needsSecretKey) R.string.problem_wrong_credentials else R.string.problem_wrong_password,
                ),
            )
        }
        PrimaryButton(
            stringResource(R.string.autofill_unlock_action),
            ::submitPassword,
            enabled = !busy && password.text.isNotEmpty() && (!needsSecretKey || typedSecretKey.isNotBlank()),
            loading = if (busy) stringResource(R.string.working_unlock) else null,
        )
        PlainButton(stringResource(R.string.autofill_cancel), ::cancel)
    }

    /** Title, website and username of the login to save. The password is never shown. */
    @Composable
    private fun SaveStep(existing: VaultItem?) {
        val pending = save ?: return
        if (existing == null) {
            Heading(R.string.autofill_save_title, R.string.autofill_save_lead)
            LabeledField(
                label = stringResource(R.string.form_name),
                value = saveTitle,
                onValueChange = { saveTitle = it },
            )
        } else {
            Heading(R.string.autofill_update_title, R.string.autofill_update_lead)
        }
        GroupCard {
            if (existing != null) SettingsRow(stringResource(R.string.form_name), existing.title, null)
            SettingsRow(stringResource(R.string.form_website), pending.target.label(), null)
            SettingsRow(
                stringResource(R.string.autofill_save_username),
                pending.username.ifEmpty { stringResource(R.string.autofill_save_no_username) },
                null,
            )
            SettingsRow(stringResource(R.string.field_password), stringResource(R.string.autofill_save_hidden), null)
        }
        PrimaryButton(
            stringResource(if (existing == null) R.string.autofill_save_action else R.string.autofill_update_action),
            { confirmSave(existing) },
            enabled = existing != null || saveTitle.isNotBlank(),
        )
        PlainButton(stringResource(R.string.autofill_save_not_now), ::cancel)
    }

    @Composable
    private fun SavingStep() {
        Heading(R.string.autofill_saving_title, R.string.autofill_saving_lead)
    }

    @Composable
    private fun ChooseStep(items: List<VaultItem>) {
        Heading(R.string.autofill_choose_title, R.string.autofill_choose_lead)
        GroupCard {
            items.forEach { item ->
                SettingsRow(
                    title = item.title,
                    value = item.fields["username"],
                    icon = Icons.Filled.Password,
                    onClick = { choose(item) },
                )
            }
        }
        PlainButton(stringResource(R.string.autofill_cancel), ::cancel)
    }

    companion object {
        private const val EXTRA_USERNAME_ID = "figlock.autofill.username"
        private const val EXTRA_PASSWORD_ID = "figlock.autofill.password"
        private const val EXTRA_TARGET_KIND = "figlock.autofill.kind"
        private const val EXTRA_TARGET = "figlock.autofill.target"
        private const val EXTRA_ITEM_ID = "figlock.autofill.item"
        private const val EXTRA_MODE = "figlock.autofill.mode"
        private const val KIND_APP = "app"
        private const val KIND_WEB = "web"
        private val requests = AtomicInteger()

        /** The intent a suggestion carries: the fields to fill, who asked and, for one login, which login. */
        fun intentFor(
            context: Context,
            form: LoginForm,
            target: FillTarget,
            itemId: String?,
        ): Intent =
            Intent(context, AutofillAuthActivity::class.java)
                .putExtra(EXTRA_USERNAME_ID, form.usernameId)
                .putExtra(EXTRA_PASSWORD_ID, form.passwordId)
                .putExtra(EXTRA_ITEM_ID, itemId)
                .putExtra(EXTRA_TARGET_KIND, if (target is FillTarget.App) KIND_APP else KIND_WEB)
                .putExtra(
                    EXTRA_TARGET,
                    when (target) {
                        is FillTarget.App -> target.packageName
                        is FillTarget.Web -> target.host
                    },
                )

        /** What the system opens after a form was submitted: the confirm screen. Nothing secret rides in it. */
        fun saveIntent(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context,
                requests.incrementAndGet(),
                saveRequest(context),
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        internal fun saveRequest(context: Context): Intent =
            Intent(context, AutofillAuthActivity::class.java).putExtra(EXTRA_MODE, Mode.Save.name)

        /** The "Unlock FigLock" action of the credential sheet: unlock, then answer with the matching logins. */
        fun credentialUnlock(
            context: Context,
            target: FillTarget,
        ): PendingIntent = credential(context, credentialUnlockRequest(context, target))

        /** The entry of one login in the credential sheet: opening it returns that login. */
        fun credentialPick(
            context: Context,
            target: FillTarget,
            itemId: String,
        ): PendingIntent = credential(context, credentialPickRequest(context, target, itemId))

        internal fun credentialUnlockRequest(
            context: Context,
            target: FillTarget,
        ): Intent = credentialRequest(context, Mode.CredentialUnlock, target, null)

        internal fun credentialPickRequest(
            context: Context,
            target: FillTarget,
            itemId: String,
        ): Intent = credentialRequest(context, Mode.CredentialPick, target, itemId)

        private fun credentialRequest(
            context: Context,
            mode: Mode,
            target: FillTarget,
            itemId: String?,
        ): Intent =
            Intent(context, AutofillAuthActivity::class.java)
                .putExtra(EXTRA_MODE, mode.name)
                .putExtra(EXTRA_ITEM_ID, itemId)
                .putExtra(EXTRA_TARGET_KIND, if (target is FillTarget.App) KIND_APP else KIND_WEB)
                .putExtra(
                    EXTRA_TARGET,
                    when (target) {
                        is FillTarget.App -> target.packageName
                        is FillTarget.Web -> target.host
                    },
                )

        // Mutable: the system adds the credential request to the intent it sends.
        private fun credential(
            context: Context,
            intent: Intent,
        ): PendingIntent =
            PendingIntent.getActivity(
                context,
                requests.incrementAndGet(),
                intent,
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE,
            )

        fun pending(
            context: Context,
            form: LoginForm,
            target: FillTarget,
            itemId: String?,
        ): PendingIntent =
            // Mutable: the system adds the screen it is filling to the intent it sends.
            PendingIntent.getActivity(
                context,
                requests.incrementAndGet(),
                intentFor(context, form, target, itemId),
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
    }
}

/** The login a submitted form becomes: the title the person confirmed, the site or app, the user and the password. */
internal fun newLogin(
    pending: PendingSave,
    title: String,
): ItemDraft {
    val base = ItemDraft.new(ItemKind.Login).addUrl()
    return base
        .copy(title = title.trim(), urls = base.urls.map { it.copy(value = websiteFor(pending.target)) })
        .withValue("username", pending.username)
        .withValue("password", pending.password)
}

/** The site or app as a person reads it. */
private fun FillTarget.label(): String =
    when (this) {
        is FillTarget.Web -> host
        is FillTarget.App -> packageName
    }
