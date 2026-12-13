package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.PasswordRule
import kotlinx.coroutines.delay

@Composable
fun WelcomeScreen(model: AppViewModel) {
    PageScaffold(stringResource(R.string.welcome_title), stringResource(R.string.welcome_subtitle), centered = true) {
        PrimaryButton(stringResource(R.string.welcome_create), model::beginCreation)
        SecondaryButton(stringResource(R.string.welcome_existing), model::beginExisting)
    }
}

@Composable
fun CreatePasswordScreen(model: AppViewModel) {
    LaunchedEffect(model.passwordInput.text, model.confirmationInput.text) { model.clearProblem() }
    PageScaffold(stringResource(R.string.create_password_title), stringResource(R.string.create_password_subtitle)) {
        PasswordField(stringResource(R.string.field_password), model.passwordInput)
        val longEnough = model.passwordLongEnough
        if (model.passwordInput.text.isNotEmpty()) {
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
                style = MaterialTheme.typography.bodySmall,
                color = if (longEnough) FigLock.colors.success else MaterialTheme.colorScheme.error,
            )
        }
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
        TextButton(onClick = model::back) { Text(stringResource(R.string.action_back)) }
    }
}

@Composable
fun SecretKeyScreen(model: AppViewModel) {
    PageScaffold(stringResource(R.string.secret_key_title), stringResource(R.string.secret_key_subtitle)) {
        Text(
            stringResource(R.string.secret_key_notice),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val shown = model.secretKeyShown
        val label =
            if (shown) stringResource(R.string.secret_key_label) else stringResource(R.string.secret_key_hidden_label)
        Text(
            text = secretKeyRows(if (shown) model.secretKeyText() else HIDDEN_KEY),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                    .padding(16.dp)
                    .semantics { contentDescription = label },
        )
        SecondaryButton(
            stringResource(if (shown) R.string.secret_key_hide else R.string.secret_key_show),
            { model.secretKeyShown = !shown },
        )
        PrimaryButton(stringResource(R.string.secret_key_continue), model::continueToVerify)
        TextButton(onClick = model::back) { Text(stringResource(R.string.action_back)) }
    }
}

@Composable
fun VerifyScreen(model: AppViewModel) {
    PageScaffold(stringResource(R.string.verify_title), stringResource(R.string.verify_subtitle)) {
        OutlinedTextField(
            value = model.verification,
            onValueChange = {
                model.verification = it
                model.clearProblem()
            },
            label = { Text(stringResource(R.string.verify_field)) },
            placeholder = { Text(stringResource(R.string.verify_placeholder)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        model.problem?.let { ErrorText(problemText(it)) }
        if (model.busy) BusyRow(stringResource(R.string.working_vault))
        PrimaryButton(
            stringResource(R.string.action_continue),
            model::finishCreation,
            enabled = model.verification.trim().length >= VERIFY_LENGTH && !model.busy,
        )
        TextButton(onClick = model::back) { Text(stringResource(R.string.action_back)) }
    }
}

@Composable
fun UnlockScreen(model: AppViewModel) {
    LaunchedEffect(model.passwordInput.text) { model.clearProblem() }
    val now = rememberNow()
    val throttle = model.throttle
    val paused = throttle.isPaused(now)
    PageScaffold(stringResource(R.string.unlock_title), stringResource(R.string.unlock_subtitle)) {
        PasswordField(stringResource(R.string.field_password), model.passwordInput)
        if (model.needsSecretKey) {
            OutlinedTextField(
                value = model.typedSecretKey,
                onValueChange = {
                    model.typedSecretKey = it
                    model.clearProblem()
                },
                label = { Text(stringResource(R.string.unlock_secret_key_field)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.unlock_secret_key_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (paused) {
            ErrorText(stringResource(R.string.unlock_paused, formatCountdown((throttle.pausedUntilMs ?: now) - now)))
        } else {
            model.problem?.let { ErrorText(problemText(it)) }
            val left = throttle.triesLeft(now)
            if (throttle.failures > 0 && left != null) {
                Text(
                    pluralStringResource(R.plurals.unlock_tries_left, left, left),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (model.busy) BusyRow(stringResource(R.string.working_unlock))
        PrimaryButton(
            stringResource(R.string.unlock_action),
            model::unlock,
            enabled = !paused && !model.busy && model.passwordInput.text.isNotEmpty(),
        )
    }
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
    PageScaffold(stringResource(R.string.existing_title), stringResource(R.string.existing_subtitle)) {
        if (model.foundInDrive) {
            Text(stringResource(R.string.existing_found), style = MaterialTheme.typography.bodyLarge)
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
        TextButton(onClick = model::back, enabled = !model.busy) { Text(stringResource(R.string.action_back)) }
    }
}

/** Joining with the code a trusted device shows (Settings, Devices, Add device). */
@Composable
fun PairCodeScreen(model: AppViewModel) {
    PageScaffold(stringResource(R.string.pair_title), stringResource(R.string.pair_subtitle)) {
        OutlinedTextField(
            value = model.codeInput,
            onValueChange = {
                model.codeInput = it
                model.clearProblem()
            },
            label = { Text(stringResource(R.string.pair_code)) },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    autoCorrectEnabled = false,
                    capitalization = KeyboardCapitalization.Characters,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        PasswordField(stringResource(R.string.field_password), model.passwordInput)
        if (model.busy) BusyRow(stringResource(R.string.working_existing))
        model.problem?.let { ErrorText(problemText(it)) }
        PrimaryButton(
            stringResource(R.string.pair_ask),
            model::askToJoin,
            enabled = !model.busy && model.codeInput.isNotBlank() && model.passwordInput.text.isNotEmpty(),
        )
        TextButton(onClick = model::back, enabled = !model.busy) { Text(stringResource(R.string.action_back)) }
    }
}

/** Waiting for the trusted device. The words must match the ones it shows before it approves. */
@Composable
fun PairWaitScreen(model: AppViewModel) {
    PageScaffold(stringResource(R.string.pair_wait_title), stringResource(R.string.pair_wait_subtitle)) {
        Text(
            model.fingerprint,
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
        )
        BusyRow(stringResource(if (model.busy) R.string.working_existing else R.string.pair_waiting))
        model.problem?.let { ErrorText(problemText(it)) }
        TextButton(onClick = model::cancelPairing, enabled = !model.busy) { Text(stringResource(R.string.form_cancel)) }
    }
}
