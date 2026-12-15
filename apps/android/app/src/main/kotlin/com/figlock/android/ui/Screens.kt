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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLRadius
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.PasswordRule
import com.figlock.android.vault.QuickEnd
import kotlinx.coroutines.delay

private const val CREATE_STEPS = 3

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
        if (model.busy) BusyRow(stringResource(R.string.working_vault))
        PrimaryButton(
            stringResource(R.string.action_continue),
            model::startCreation,
            enabled = model.canContinuePassword,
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
        PrimaryButton(stringResource(R.string.secret_key_continue), model::continueToVerify)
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
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                ),
        )
        model.problem?.let { ErrorText(problemText(it)) }
        if (model.busy) BusyRow(stringResource(R.string.working_vault))
        PrimaryButton(
            stringResource(R.string.action_continue),
            model::finishCreation,
            enabled = model.verification.trim().length >= VERIFY_LENGTH && !model.busy,
        )
    }
}

/** The unlock screen: the brand at the top left, the title, the password, the action at the foot (unlock B). */
@Composable
fun UnlockScreen(model: AppViewModel) {
    LaunchedEffect(model.passwordInput.text) { model.clearProblem() }
    // The fingerprint prompt starts by itself; the button asks again after a cancel.
    LaunchedEffect(model.quickOn) { if (model.quickOn) model.quickUnlock() }
    val now = rememberNow()
    val throttle = model.throttle
    val paused = throttle.isPaused(now)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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
                    model.problem?.let { ErrorText(problemText(it)) }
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
                if (model.busy) BusyRow(stringResource(R.string.working_unlock))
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
                )
                if (model.quickOn) {
                    SecondaryButton(
                        stringResource(R.string.quick_unlock_action),
                        model::quickUnlock,
                        enabled = !model.busy,
                    )
                }
                PlainButton(stringResource(R.string.unlock_forgot), model::showForgot, enabled = !model.busy)
            }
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
            Problem.AlreadyAnswered -> R.string.problem_already_answered
            Problem.JoinFailed -> R.string.problem_join_failed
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
private const val VERIFY_LENGTH = 8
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
            PrimaryButton(stringResource(R.string.existing_open), model::openFromDrive, enabled = !model.busy)
            SecondaryButton(stringResource(R.string.existing_join), model::beginJoin, enabled = !model.busy)
        } else {
            PrimaryButton(
                stringResource(R.string.existing_sign_in),
                { model.signInIntent()?.let(launcher::launch) },
                enabled = !model.busy,
            )
        }
        if (model.busy) BusyRow(stringResource(R.string.working_existing))
        model.problem?.let { ErrorText(problemText(it)) }
        if (model.problem == Problem.NoVaultInDrive && model.signedInToDrive) {
            PrimaryButton(stringResource(R.string.existing_create_here), model::createInDrive)
        }
    }
}

/** Joining with the code a trusted device shows (Settings, Devices, Add device). */
@Composable
fun PairCodeScreen(model: AppViewModel) {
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
            keyboardOptions =
                KeyboardOptions(
                    autoCorrectEnabled = false,
                    capitalization = KeyboardCapitalization.Characters,
                ),
        )
        PasswordField(stringResource(R.string.field_password), model.passwordInput)
        if (model.busy) BusyRow(stringResource(R.string.working_existing))
        model.problem?.let { ErrorText(problemText(it)) }
        PrimaryButton(
            stringResource(R.string.pair_ask),
            model::askToJoin,
            enabled = !model.busy && model.codeInput.isNotBlank() && model.passwordInput.text.isNotEmpty(),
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
        BusyRow(stringResource(if (model.busy) R.string.working_existing else R.string.pair_waiting))
        model.problem?.let { ErrorText(problemText(it)) }
        SecondaryButton(stringResource(R.string.form_cancel), model::cancelPairing, enabled = !model.busy)
    }
}

/**
 * "Forgot password?": FigLock cannot reset a password. With a Recovery Key the vault can be opened again; without one
 * there is nothing to recover from. The row says which of the two this vault is.
 */
@Composable
fun ForgotScreen(model: AppViewModel) {
    val has = model.hasRecoveryKey
    var notAvailable by remember { mutableStateOf(false) }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
            Box(modifier = Modifier.padding(start = FLSpace.s1, top = FLSpace.s1)) { BackButton(model::back) }
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = FLSpace.s4)
                        .padding(top = FLSpace.s4),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s4),
            ) {
                Text(
                    stringResource(R.string.forgot_title),
                    style = flText(FLText.xl3, FLWeight.bold),
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.forgot_lead),
                    style = flText(FLText.md, color = FigLock.colors.textSecondary),
                )
                GroupCard {
                    SettingsRow(
                        title = stringResource(R.string.forgot_recovery_key),
                        value =
                            when (has) {
                                true -> stringResource(R.string.forgot_key_on)
                                false -> stringResource(R.string.forgot_key_off)
                                null -> null
                            },
                        icon = Icons.Filled.Shield,
                        onClick = null,
                    )
                }
                if (has == false) Footnote(stringResource(R.string.forgot_none_note))
                if (notAvailable) Notice(stringResource(R.string.forgot_not_yet), isError = false)
            }
            Column(
                modifier = Modifier.padding(horizontal = FLSpace.s4).padding(bottom = FLSpace.s4),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
            ) {
                PrimaryButton(
                    stringResource(R.string.forgot_use_key),
                    { notAvailable = true },
                    enabled = has == true,
                )
                SecondaryButton(stringResource(R.string.forgot_back), model::back)
            }
        }
    }
}
