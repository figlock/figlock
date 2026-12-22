package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.figlock.android.R
import com.figlock.android.theme.FLRadius
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.PasswordRule
import com.figlock.android.vault.QuickEnd
import com.figlock.android.vault.RecoveryStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CREATE_STEPS = 4

@Composable
fun WelcomeScreen(model: AppViewModel) {
    CenteredScaffold(
        title = stringResource(R.string.welcome_title),
        subtitle = stringResource(R.string.welcome_subtitle),
    ) {
        PrimaryButton(stringResource(R.string.welcome_create), model::beginCreation)
        SecondaryButton(stringResource(R.string.welcome_existing), model::beginExisting)
    }
}

@Composable
fun CreatePasswordScreen(model: AppViewModel) {
    LaunchedEffect(model.passwordInput.text, model.confirmationInput.text) { model.clearProblem() }
    PageScaffold(
        title = stringResource(R.string.create_password_title),
        subtitle = stringResource(R.string.create_password_subtitle),
        step = stringResource(R.string.step_of, 1, CREATE_STEPS),
        onBack = model::back,
    ) {
        val longEnough = model.passwordLongEnough
        val typed = model.passwordInput.text.isNotEmpty()
        PasswordField(
            stringResource(R.string.field_password),
            model.passwordInput,
        )
        Text(
            if (longEnough) {
                stringResource(R.string.password_long_enough)
            } else {
                pluralStringResource(
                    R.plurals.password_too_short,
                    PasswordRule.MINIMUM_LENGTH,
                    PasswordRule.MINIMUM_LENGTH,
                )
            },
            style =
                flText(
                    FLText.sm,
                    color =
                        when {
                            longEnough -> FigLock.colors.success
                            typed -> FigLock.colors.danger
                            else -> FigLock.colors.textTertiary
                        },
                ),
        )
        PasswordField(stringResource(R.string.field_confirm_password), model.confirmationInput, revealable = false)
        if (model.confirmationInput.text.isNotEmpty() && !model.passwordsMatch) {
            ErrorText(stringResource(R.string.problem_passwords_differ))
        }
        model.problem?.let { ErrorText(problemText(it)) }
        PrimaryButton(
            stringResource(R.string.action_continue),
            model::startCreation,
            enabled = model.canContinuePassword && !model.busy,
            loading = if (model.busy) stringResource(R.string.working_vault) else null,
        )
    }
}

@Composable
fun SecretKeyScreen(model: AppViewModel) {
    PageScaffold(
        title = stringResource(R.string.secret_key_title),
        subtitle = stringResource(R.string.secret_key_subtitle),
        step = stringResource(R.string.step_of, 2, CREATE_STEPS),
        onBack = model::back,
    ) {
        Notice(stringResource(R.string.secret_key_notice), isError = false)
        val shown = model.secretKeyShown
        val label =
            if (shown) stringResource(R.string.secret_key_label) else stringResource(R.string.secret_key_hidden_label)
        Text(
            text = secretKeyRows(if (shown) model.secretKeyText() else HIDDEN_KEY),
            style = flText(FLText.lg, FLWeight.medium).copy(fontFamily = FontFamily.Monospace),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(FigLock.colors.surfaceSunken, RoundedCornerShape(FLRadius.sm))
                    .padding(FLSpace.s3)
                    .semantics { contentDescription = label },
        )
        SecondaryButton(
            stringResource(if (shown) R.string.secret_key_hide else R.string.secret_key_show),
            { model.secretKeyShown = !shown },
        )
        SecretKeyDownload(model)
        PrimaryButton(stringResource(R.string.secret_key_continue), model::continueToVerify)
    }
}

/**
 * Save or print the Secret Key as a PDF before the vault exists (FIG-399), as on the iPhone. The key stays hidden on
 * the screen until the person shows it; the PDF goes only where they choose and nothing is logged.
 */
@Composable
private fun SecretKeyDownload(model: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kitName = stringResource(R.string.security_kit_name)
    var failed by remember { mutableStateOf(false) }
    val saver =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri != null) {
                scope.launch {
                    val pdf = model.pendingSecretKeyPdf()
                    failed = !(pdf != null && withContext(Dispatchers.IO) { writeSecretKeyPdf(context, uri, pdf) })
                }
            }
        }
    if (failed) Notice(stringResource(R.string.secret_key_download_failed), isError = true)
    GroupCard {
        SettingsRow(
            title = stringResource(R.string.secret_key_download),
            value = stringResource(R.string.secret_key_download_note),
            icon = Icons.Filled.Download,
            onClick = { saver.launch("$kitName.pdf") },
        )
        RowDivider(SETTINGS_INDENT)
        SettingsRow(
            title = stringResource(R.string.secret_key_print),
            value = stringResource(R.string.security_print_note),
            icon = Icons.Filled.Print,
            onClick = {
                scope.launch {
                    val pdf = model.pendingSecretKeyPdf()
                    if (pdf == null) failed = true else printSecretKeyPdf(context, kitName, pdf)
                }
            },
        )
    }
}

@Composable
fun VerifyScreen(model: AppViewModel) {
    PageScaffold(
        title = stringResource(R.string.verify_title),
        subtitle = stringResource(R.string.verify_subtitle),
        step = stringResource(R.string.step_of, 3, CREATE_STEPS),
        onBack = model::back,
    ) {
        LabeledField(
            label = stringResource(R.string.verify_field),
            value = model.verification,
            onValueChange = {
                model.verification = it
                model.clearProblem()
            },
            placeholder = stringResource(R.string.verify_placeholder),
            mono = true,
            // Same input handling as the Secret Key box of an existing vault: upper case, a dash after four
            // characters, and on to the check by itself once the eighth is typed (FIG-397).
            formatTail = true,
            onFilled = model::finishCreation,
            keyboardOptions = CODE_KEYBOARD_OPTIONS,
        )
        model.problem?.let { ErrorText(problemText(it)) }
        PrimaryButton(
            stringResource(R.string.action_continue),
            model::finishCreation,
            enabled = model.verification.count { it.isLetterOrDigit() } >= TAIL_LENGTH && !model.busy,
            loading = if (model.busy) stringResource(R.string.working_vault) else null,
        )
    }
}

/**
 * The optional Recovery Key step that follows the Secret Key check (FIG-396). The vault is already stored and open
 * behind it; Skip leaves it without a Recovery Key, and the same flow stays in Settings > Security.
 */
@Composable
fun OnboardingRecoveryScreen(model: AppViewModel) {
    val flow = model.onboardingRecovery
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val kitName = stringResource(R.string.recovery_kit_name)
    var failed by remember { mutableStateOf(false) }
    val saver =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri != null && flow != null) {
                scope.launch {
                    val pdf = flow.kit()
                    failed = !(pdf != null && withContext(Dispatchers.IO) { writeSecretKeyPdf(context, uri, pdf) })
                }
            }
        }
    LaunchedEffect(flow?.outcome) { if (flow?.outcome != null) model.finishOnboarding() }
    PageScaffold(
        title = stringResource(R.string.onboarding_recovery_title),
        subtitle = stringResource(R.string.onboarding_recovery_subtitle),
        step = stringResource(R.string.step_of, CREATE_STEPS, CREATE_STEPS),
    ) {
        if (flow == null) return@PageScaffold
        when (flow.step) {
            RecoveryStep.Overview -> {
                PrimaryButton(stringResource(R.string.onboarding_recovery_create), flow::begin)
                Text(
                    stringResource(R.string.onboarding_recovery_later),
                    style = flText(FLText.sm, color = FigLock.colors.textTertiary),
                )
            }

            RecoveryStep.Show -> {
                RecoveryShow(flow, failed, saver::launch, kitName, scope, context)
            }

            RecoveryStep.Verify -> {
                RecoveryVerify(flow) { scope.launch { flow.verifyThenTurnOn() } }
            }

            else -> {
                // The check passed and turning it on did not work; the password is already known, so try again.
                flow.problem?.let { ErrorText(formProblemText(it)) }
                PrimaryButton(
                    stringResource(R.string.onboarding_recovery_retry),
                    { scope.launch { flow.apply() } },
                    enabled = flow.canConfirm,
                    loading = if (flow.working) stringResource(R.string.recovery_working) else null,
                )
            }
        }
        SecondaryButton(
            stringResource(R.string.onboarding_recovery_skip),
            model::finishOnboarding,
            enabled = !flow.working,
        )
    }
}

/**
 * The unlock screen. With fingerprint unlock on it first shows a quiet screen, the logo in the middle as on the welcome
 * screen, so the system prompt has nothing behind it. A miss, a cancel or "Use password" brings the password form, with
 * the brand at the top left (unlock B).
 */
@Composable
fun UnlockScreen(model: AppViewModel) {
    LaunchedEffect(model.passwordInput.text) { model.clearProblem() }
    // The fingerprint prompt starts by itself, on a cold start and when the app comes back from the background after
    // locking (it cannot show while the app is out of sight, so it waits for the screen); the button asks again
    // after a cancel.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model.quickOn, lifecycle) {
        if (model.quickOn) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.quickUnlockIfNotDeclined() }
    }
    val now = rememberNow()
    val throttle = model.throttle
    val paused = throttle.isPaused(now)
    val showPasswordForm = !model.quickOn || model.quickFellBack || paused || model.needsSecretKey
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (showPasswordForm) {
            UnlockPasswordForm(model, paused, now)
        } else {
            UnlockResting(model)
        }
    }
}

/** The screen as it first shows with fingerprint unlock on: the logo and name in the middle, the actions at the foot. */
@Composable
private fun UnlockResting(model: AppViewModel) {
    Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = FLSpace.s4),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FLSpace.s4, Alignment.CenterVertically),
        ) {
            FigLockLogo(88.dp)
            Text(
                stringResource(R.string.unlock_resting_title),
                style = flText(FLText.xl3, FLWeight.bold),
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.unlock_resting_subtitle),
                style = flText(FLText.md, color = FigLock.colors.textSecondary),
                textAlign = TextAlign.Center,
            )
            model.problem?.let { ErrorText(problemText(it)) }
        }
        Column(
            modifier = Modifier.padding(horizontal = FLSpace.s4).padding(bottom = FLSpace.s4),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
        ) {
            PrimaryButton(
                stringResource(R.string.quick_unlock_action),
                model::quickUnlock,
                enabled = !model.busy,
                loading = if (model.busy) stringResource(R.string.working_quick_unlock) else null,
                spinner = false,
            )
            SecondaryButton(
                stringResource(R.string.quick_prompt_password),
                model::showPasswordForm,
                enabled = !model.busy,
            )
            PlainButton(stringResource(R.string.unlock_forgot), model::showForgot, enabled = !model.busy)
        }
    }
}

/** The password form: the brand at the top left, the title, the password, the action at the foot (unlock B). */
@Composable
private fun UnlockPasswordForm(
    model: AppViewModel,
    paused: Boolean,
    now: Long,
) {
    val throttle = model.throttle
    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = FLSpace.s4)
                    .padding(top = FLSpace.s6),
            verticalArrangement = Arrangement.spacedBy(FLSpace.s4),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FLSpace.s2),
            ) {
                FigLockLogo(32.dp)
                Text(stringResource(R.string.unlock_brand), style = flText(FLText.lg, FLWeight.bold))
            }
            Column(
                modifier = Modifier.padding(top = FLSpace.s4),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
            ) {
                Text(
                    stringResource(R.string.unlock_title),
                    style = flText(FLText.xl3, FLWeight.bold),
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.unlock_subtitle),
                    style = flText(FLText.md, color = FigLock.colors.textSecondary),
                )
            }
            if (paused) {
                ErrorText(
                    stringResource(R.string.unlock_paused, formatCountdown((throttle.pausedUntilMs ?: now) - now)),
                )
            } else {
                model.problem?.let {
                    // After fingerprint unlock falls back to the password, only the password is asked for, so only it
                    // can be wrong.
                    val wrongPasswordOnly = it == Problem.WrongCredentials && model.quickOn && !model.needsSecretKey
                    ErrorText(
                        if (wrongPasswordOnly) stringResource(R.string.problem_wrong_password) else problemText(it),
                    )
                }
                val left = throttle.triesLeft(now)
                if (throttle.failures > 0 && left != null) {
                    Text(
                        pluralStringResource(R.plurals.unlock_tries_left, left, left),
                        style = flText(FLText.sm, color = FigLock.colors.textSecondary),
                    )
                }
            }
            if (model.needsSecretKey) {
                FilledField(
                    value = model.typedSecretKey,
                    onValueChange = {
                        model.typedSecretKey = it
                        model.clearProblem()
                    },
                    placeholder = stringResource(R.string.unlock_secret_key_field),
                    mono = true,
                    formatKey = true,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii,
                        ),
                )
                Text(
                    stringResource(R.string.unlock_secret_key_help),
                    style = flText(FLText.sm, color = FigLock.colors.textSecondary),
                )
            }
            PasswordField(stringResource(R.string.field_password), model.passwordInput, filled = true)
            model.quickEnded?.let { ErrorText(stringResource(quickEndedRes(it))) }
        }
        Column(
            modifier = Modifier.padding(horizontal = FLSpace.s4).padding(bottom = FLSpace.s4),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
        ) {
            PrimaryButton(
                stringResource(R.string.unlock_action),
                model::unlock,
                enabled = !paused && !model.busy && model.passwordInput.text.isNotEmpty(),
                loading = if (model.busy) stringResource(R.string.working_unlock) else null,
            )
            if (model.quickOn && !paused) {
                SecondaryButton(
                    stringResource(R.string.unlock_fingerprint_instead),
                    model::quickUnlock,
                    enabled = !model.busy,
                )
            }
            PlainButton(stringResource(R.string.unlock_forgot), model::showForgot, enabled = !model.busy)
        }
    }
}

private fun quickEndedRes(why: QuickEnd): Int =
    when (why) {
        QuickEnd.BiometricsChanged -> R.string.quick_ended_biometrics
        QuickEnd.TooManyFailures -> R.string.quick_ended_failures
        QuickEnd.Damaged -> R.string.quick_ended_damaged
    }

@Composable
fun problemText(problem: Problem): String =
    stringResource(
        when (problem) {
            Problem.PasswordsDiffer -> R.string.problem_passwords_differ
            Problem.SecretKeyNotSaved -> R.string.problem_secret_key_not_saved
            Problem.CouldNotCreate -> R.string.problem_could_not_create
            Problem.WrongCredentials -> R.string.problem_wrong_credentials
            Problem.SecretKeyNeeded -> R.string.problem_secret_key_needed
            Problem.Unreadable -> R.string.problem_unreadable
            Problem.Paused -> R.string.problem_paused
            Problem.DriveNotConfigured -> R.string.problem_drive_not_configured
            Problem.SignInCancelled -> R.string.problem_sign_in_cancelled
            Problem.SignInDenied -> R.string.problem_sign_in_denied
            Problem.SignInRejected -> R.string.problem_sign_in_rejected
            Problem.SignInNoRefresh -> R.string.problem_sign_in_no_refresh
            Problem.SignInBroader -> R.string.problem_sign_in_broader
            Problem.DriveUnavailable -> R.string.problem_drive_unavailable
            Problem.NoVaultInDrive -> R.string.problem_no_vault_in_drive
            Problem.DriveSignInNeeded -> R.string.problem_drive_sign_in_needed
            Problem.DriveDamaged -> R.string.problem_drive_damaged
            Problem.CouldNotOpen -> R.string.problem_could_not_open
            Problem.InvalidCode -> R.string.problem_invalid_code
            Problem.NotAPairingQr -> R.string.pair_scan_failed
            Problem.ScannerUnavailable -> R.string.pair_scan_unavailable
            Problem.AlreadyAnswered -> R.string.problem_already_answered
            Problem.JoinFailed -> R.string.problem_join_failed
            Problem.JoinWrongPassword -> R.string.problem_join_wrong_password
            Problem.CouldNotRemove -> R.string.problem_could_not_remove
        },
    )

/** The current time, refreshed each second so a pause counts down on screen. */
@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(TICK_MS)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/** The Secret Key in rows of three groups, so it never wraps in the middle of a group or leaves one group alone. */
fun secretKeyRows(key: String): String =
    key.split("-").chunked(GROUPS_PER_ROW).joinToString("\n") { it.joinToString("-") }

/** Minutes and seconds left of a pause, rounded up so it never shows 0:00 while still paused. */
fun formatCountdown(remainingMs: Long): String {
    val seconds = ((remainingMs.coerceAtLeast(0) + 999) / 1000)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

internal const val HIDDEN_KEY = "FL1-••••-••••-••••-••••-••••-••••-••••-••••"
private const val GROUPS_PER_ROW = 3
private const val TICK_MS = 1000L

/** Open a vault that already lives in the person's Google Drive: sign in, find it, download it, then unlock. */
@Composable
fun ExistingScreen(model: AppViewModel) {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            model.finishSignIn(result.data)
        }
    PageScaffold(
        title = stringResource(R.string.existing_title),
        subtitle = stringResource(R.string.existing_subtitle),
        onBack = if (model.busy) null else model::back,
    ) {
        if (model.foundInDrive) {
            Text(
                stringResource(R.string.existing_found),
                style = flText(FLText.md, color = FigLock.colors.textSecondary),
            )
            PrimaryButton(
                stringResource(R.string.existing_open),
                model::openFromDrive,
                enabled = !model.busy,
                loading = if (model.busy) stringResource(R.string.existing_opening) else null,
            )
            SecondaryButton(stringResource(R.string.existing_join), model::beginJoin, enabled = !model.busy)
        } else {
            PrimaryButton(
                stringResource(R.string.existing_sign_in),
                { model.signInIntent()?.let(launcher::launch) },
                enabled = !model.busy,
                loading = if (model.busy) stringResource(R.string.existing_looking) else null,
            )
        }
        model.problem?.let { ErrorText(problemText(it)) }
        if (model.problem == Problem.NoVaultInDrive && model.signedInToDrive) {
            PrimaryButton(stringResource(R.string.existing_create_here), model::createInDrive)
        }
    }
}

/** Joining with the code a trusted device shows (Settings, Devices, Add device). */
@Composable
fun PairCodeScreen(model: AppViewModel) {
    val context = LocalContext.current
    val passwordFocus = remember { FocusRequester() }
    // A wrong password keeps the pairing, so the person fixes it right here: put the cursor back in the field.
    LaunchedEffect(model.problem) {
        if (model.problem == Problem.JoinWrongPassword) passwordFocus.requestFocus()
    }
    PageScaffold(
        title = stringResource(R.string.pair_title),
        subtitle = stringResource(R.string.pair_subtitle),
        onBack = if (model.busy) null else model::back,
    ) {
        LabeledField(
            label = stringResource(R.string.pair_code),
            value = model.codeInput,
            onValueChange = {
                model.codeInput = it
                model.clearProblem()
            },
            mono = true,
            formatCode = true,
            enabled = !model.busy,
            hint = stringResource(R.string.pair_code_hint),
            keyboardOptions =
                KeyboardOptions(
                    autoCorrectEnabled = false,
                    capitalization = KeyboardCapitalization.Characters,
                ),
        )
        SecondaryButton(
            stringResource(R.string.pair_scan),
            { scanPairingCode(context, model::pairFromScan, model::scannerUnavailable) },
            enabled = !model.busy,
            icon = Icons.Filled.QrCodeScanner,
        )
        PasswordField(
            stringResource(R.string.field_password),
            model.passwordInput,
            modifier = Modifier.focusRequester(passwordFocus),
        )
        model.problem?.let { ErrorText(problemText(it)) }
        PrimaryButton(
            stringResource(R.string.pair_ask),
            model::askToJoin,
            enabled = !model.busy && model.codeInput.isNotBlank() && model.passwordInput.text.isNotEmpty(),
            loading = if (model.busy) stringResource(R.string.pair_verifying) else null,
        )
    }
}

/** Waiting for the trusted device. The words must match the ones it shows before it approves. */
@Composable
fun PairWaitScreen(model: AppViewModel) {
    PageScaffold(
        title = stringResource(R.string.pair_wait_title),
        subtitle = stringResource(R.string.pair_wait_subtitle),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(FigLock.colors.surface, RoundedCornerShape(FLRadius.md))
                    .padding(FLSpace.s4),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                model.fingerprint,
                style = flText(FLText.xl, FLWeight.semibold).copy(fontFamily = FontFamily.Monospace),
            )
        }
        model.problem?.let { ErrorText(problemText(it)) }
        PrimaryButton(
            stringResource(R.string.pair_waiting),
            {},
            enabled = false,
            loading = stringResource(if (model.busy) R.string.pair_verifying else R.string.pair_waiting),
        )
        SecondaryButton(stringResource(R.string.form_cancel), model::cancelPairing, enabled = !model.busy)
    }
}
