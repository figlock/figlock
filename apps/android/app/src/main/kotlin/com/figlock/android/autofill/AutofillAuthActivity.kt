package com.figlock.android.autofill

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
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
import androidx.lifecycle.lifecycleScope
import com.figlock.android.FigLockApp
import com.figlock.android.R
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.theme.FigLockTheme
import com.figlock.android.ui.ActivityBiometricGate
import com.figlock.android.ui.BusyRow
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
 */
class AutofillAuthActivity : ComponentActivity() {
    private sealed interface Phase {
        data object Working : Phase

        data object Password : Phase

        data class Choose(
            val items: List<VaultItem>,
        ) : Phase

        data object NoMatch : Phase

        data object Unavailable : Phase
    }

    private var phase by mutableStateOf<Phase>(Phase.Working)
    private var problem by mutableStateOf<Boolean?>(null)
    private var busy by mutableStateOf(false)
    private var needsSecretKey by mutableStateOf(false)
    private var typedSecretKey by mutableStateOf("")
    private val password = TextFieldState()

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
        if (value == null || (usernameId == null && passwordId == null)) {
            cancel()
            return
        }
        target = if (kind == KIND_APP) FillTarget.App(value) else FillTarget.Web(value)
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

    /** Return the one login to the app that asked. */
    private suspend fun deliver(
        item: VaultItem,
        session: VaultSession,
    ): Boolean {
        val secret =
            withContext(Dispatchers.IO) { runCatching { session.revealField(item.id, "password") }.getOrNull() }
                ?: return false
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
                    Phase.NoMatch, Phase.Unavailable, Phase.Working -> Unit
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
        if (problem == true) ErrorText(stringResource(R.string.problem_wrong_credentials))
        if (busy) BusyRow(stringResource(R.string.working_unlock))
        PrimaryButton(
            stringResource(R.string.autofill_unlock_action),
            ::submitPassword,
            enabled = !busy && password.text.isNotEmpty() && (!needsSecretKey || typedSecretKey.isNotBlank()),
        )
        PlainButton(stringResource(R.string.autofill_cancel), ::cancel)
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
