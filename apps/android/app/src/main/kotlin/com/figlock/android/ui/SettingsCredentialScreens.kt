package com.figlock.android.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.figlock.android.R
import com.figlock.android.theme.FLRadius
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.FormProblem
import com.figlock.android.vault.PasswordChangeModel
import com.figlock.android.vault.RecoveryKeySettingsModel
import com.figlock.android.vault.RecoveryOutcome
import com.figlock.android.vault.RecoveryStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The words for what went wrong in a form that asks for the password. */
@Composable
internal fun formProblemText(problem: FormProblem): String =
    stringResource(
        when (problem) {
            FormProblem.WrongCredentials -> R.string.problem_wrong_credentials
            FormProblem.SecretKeyNeeded -> R.string.problem_secret_key_needed
            FormProblem.WeakPassword -> R.string.form_weak_password
            FormProblem.PasswordsDiffer -> R.string.problem_passwords_differ
            FormProblem.KeyNotSaved -> R.string.form_recovery_not_saved
            FormProblem.NotStored -> R.string.form_not_stored
            FormProblem.BadRecoveryKey -> R.string.form_bad_recovery_key
            FormProblem.NoRecoveryKey -> R.string.form_no_recovery_key
            FormProblem.NotThisVault -> R.string.form_not_this_vault
            FormProblem.Failed -> R.string.form_failed
        },
    )

internal val CODE_KEYBOARD_OPTIONS =
    KeyboardOptions(
        capitalization = KeyboardCapitalization.Characters,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Ascii,
    )

/** The Secret Key field of a form, asked for only when this phone does not keep the key. */
@Composable
internal fun SecretKeyField(
    value: String,
    onValueChange: (String) -> Unit,
) {
    LabeledField(
        label = stringResource(R.string.unlock_secret_key_field),
        value = value,
        onValueChange = onValueChange,
        mono = true,
        formatKey = true,
        keyboardOptions = CODE_KEYBOARD_OPTIONS,
    )
    Text(
        stringResource(R.string.unlock_secret_key_help),
        style = flText(FLText.sm, color = FigLock.colors.textSecondary),
    )
}

/** A code (a Recovery Key or a Secret Key) in a quiet box, in a typeface that tells 0 from O. */
@Composable
internal fun CodeBox(
    text: String,
    label: String,
) {
    Text(
        text = text,
        style = flText(FLText.lg, FLWeight.medium).copy(fontFamily = FontFamily.Monospace),
        modifier =
            Modifier
                .fillMaxWidth()
                .background(FigLock.colors.surfaceSunken, RoundedCornerShape(FLRadius.sm))
                .padding(FLSpace.s3)
                .semantics { contentDescription = label },
    )
}

/** Settings > Biometric unlock: the one switch, or why there is none (frames g03 and g03b of the prototype). */
@Composable
internal fun BiometricPage(model: AppViewModel) {
    if (model.quickAsking) QuickPasswordDialog(model)
    SettingsSubPage(model, stringResource(R.string.biometric_title)) {
        NoticeLine(model)
        val available = model.quickAvailable()
        if (model.quickOn || available) {
            GroupCard {
                SwitchRow(
                    title = stringResource(R.string.quick_row),
                    checked = model.quickOn,
                    onToggle = { if (model.quickOn) model.turnOffQuick() else model.askTurnOnQuick(true) },
                    icon = Icons.Filled.Fingerprint,
                )
            }
            Footnote(stringResource(R.string.biometric_note))
            Footnote(stringResource(R.string.quick_note))
        } else {
            GroupCard {
                Text(
                    stringResource(R.string.biometric_unavailable_title),
                    style = flText(FLText.md, color = FigLock.colors.textSecondary),
                    modifier = Modifier.padding(FLSpace.s4),
                )
            }
            Footnote(stringResource(R.string.biometric_unavailable_note))
        }
    }
}

/** Settings > Security > Change password. */
@Composable
internal fun ChangePasswordPage(model: AppViewModel) {
    val form = model.passwordChange
    val scope = rememberCoroutineScope()
    SettingsSubPage(model, stringResource(R.string.password_title)) {
        if (form == null) return@SettingsSubPage
        Column(verticalArrangement = Arrangement.spacedBy(FLSpace.s3), modifier = Modifier.padding(top = FLSpace.s2)) {
            if (form.changed) {
                Notice(stringResource(R.string.password_done), isError = false)
                PrimaryButton(stringResource(R.string.action_ok), model::settingsBack)
                return@Column
            }
            Text(
                stringResource(R.string.password_lead),
                style = flText(FLText.md, color = FigLock.colors.textSecondary),
            )
            PasswordField(stringResource(R.string.password_current), form.current)
            PasswordField(
                stringResource(R.string.password_new),
                form.newPassword,
                supporting = stringResource(R.string.password_new_hint),
            )
            PasswordField(stringResource(R.string.field_confirm_password), form.confirmation, revealable = false)
            if (form.confirmation.text.isNotEmpty() && !form.passwordsMatch) {
                ErrorText(stringResource(R.string.problem_passwords_differ))
            }
            if (form.sameAsCurrent) ErrorText(stringResource(R.string.password_same_as_current))
            if (form.needsSecretKey) {
                SecretKeyField(form.typedSecretKey) {
                    form.typedSecretKey = it
                    form.clearProblem()
                }
            }
            form.problem?.let { ErrorText(formProblemText(it)) }
            PrimaryButton(
                stringResource(R.string.password_action),
                {
                    scope.launch { if (form.submit()) model.passwordChanged() }
                },
                enabled = form.canSubmit,
                loading = if (form.working) stringResource(R.string.password_working) else null,
            )
        }
    }
}

/** Settings > Security > Recovery Key: turn it on, make a new one, or turn it off. */
@Composable
internal fun RecoveryKeyPage(model: AppViewModel) {
    val flow = model.recoveryKeySettings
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
    SettingsSubPage(model, stringResource(R.string.recovery_title)) {
        if (flow == null) return@SettingsSubPage
        Column(verticalArrangement = Arrangement.spacedBy(FLSpace.s3), modifier = Modifier.padding(top = FLSpace.s2)) {
            when (flow.step) {
                RecoveryStep.Overview -> RecoveryOverview(flow)
                RecoveryStep.Show -> RecoveryShow(flow, failed, saver::launch, kitName, scope, context)
                RecoveryStep.Verify -> RecoveryVerify(flow)
                RecoveryStep.Confirm -> RecoveryConfirm(flow, scope)
                RecoveryStep.TurnOff -> RecoveryTurnOff(flow, scope)
            }
        }
    }
}

@Composable
private fun RecoveryOverview(flow: RecoveryKeySettingsModel) {
    flow.outcome?.let {
        Notice(
            stringResource(
                when (it) {
                    RecoveryOutcome.TurnedOn -> R.string.recovery_done_on
                    RecoveryOutcome.Replaced -> R.string.recovery_done_replaced
                    RecoveryOutcome.TurnedOff -> R.string.recovery_done_off
                },
            ),
            isError = false,
        )
    }
    GroupCard {
        SettingsRow(
            title = stringResource(R.string.recovery_title),
            value =
                stringResource(
                    if (flow.on) R.string.security_recovery_on_note else R.string.security_recovery_off_note,
                ),
            icon = Icons.Filled.Download,
            onClick = null,
        )
    }
    PrimaryButton(stringResource(if (flow.on) R.string.recovery_replace else R.string.recovery_setup), flow::begin)
    if (flow.on) DangerButton(stringResource(R.string.recovery_turn_off), flow::askTurnOff)
}

@Composable
internal fun RecoveryShow(
    flow: RecoveryKeySettingsModel,
    failed: Boolean,
    save: (String) -> Unit,
    kitName: String,
    scope: CoroutineScope,
    context: Context,
) {
    Text(
        stringResource(R.string.recovery_show_lead),
        style = flText(FLText.md, color = FigLock.colors.textSecondary),
    )
    CodeBox(secretKeyRows(flow.code().orEmpty()), stringResource(R.string.recovery_code_label))
    Notice(stringResource(R.string.recovery_show_warning), isError = false)
    if (failed) Notice(stringResource(R.string.recovery_kit_failed), isError = true)
    GroupCard {
        SettingsRow(
            title = stringResource(R.string.recovery_save_pdf),
            value = stringResource(R.string.security_save_pdf_note),
            icon = Icons.Filled.Download,
            onClick = { save("$kitName.pdf") },
        )
        RowDivider(SETTINGS_INDENT)
        SettingsRow(
            title = stringResource(R.string.recovery_print),
            value = stringResource(R.string.security_print_note),
            icon = Icons.Filled.Print,
            onClick = {
                scope.launch {
                    val pdf = flow.kit()
                    if (pdf != null) printSecretKeyPdf(context, kitName, pdf)
                }
            },
        )
    }
    PrimaryButton(stringResource(R.string.recovery_saved), flow::saved)
}

@Composable
internal fun RecoveryVerify(
    flow: RecoveryKeySettingsModel,
    onContinue: () -> Unit = flow::verify,
) {
    Text(
        stringResource(R.string.recovery_verify_lead),
        style = flText(FLText.md, color = FigLock.colors.textSecondary),
    )
    LabeledField(
        label = stringResource(R.string.recovery_verify_field),
        value = flow.typedTail,
        onValueChange = { flow.typedTail = it },
        placeholder = stringResource(R.string.verify_placeholder),
        mono = true,
        formatTail = true,
        onFilled = onContinue,
        keyboardOptions = CODE_KEYBOARD_OPTIONS,
    )
    flow.problem?.let { ErrorText(formProblemText(it)) }
    PrimaryButton(
        stringResource(R.string.action_continue),
        onContinue,
        enabled = flow.typedTail.count { it.isLetterOrDigit() } >= TAIL_LENGTH,
    )
}

@Composable
private fun RecoveryConfirm(
    flow: RecoveryKeySettingsModel,
    scope: CoroutineScope,
) {
    Text(
        stringResource(R.string.recovery_confirm_lead),
        style = flText(FLText.md, color = FigLock.colors.textSecondary),
    )
    RecoveryCredentials(flow)
    PrimaryButton(
        stringResource(R.string.recovery_turn_on),
        { scope.launch { flow.apply() } },
        enabled = flow.canConfirm,
    )
}

@Composable
private fun RecoveryTurnOff(
    flow: RecoveryKeySettingsModel,
    scope: CoroutineScope,
) {
    Text(
        stringResource(R.string.recovery_off_title),
        style = flText(FLText.xl, FLWeight.bold),
        modifier = Modifier.semantics { heading() },
    )
    Text(
        stringResource(R.string.recovery_off_lead),
        style = flText(FLText.md, color = FigLock.colors.textSecondary),
    )
    RecoveryCredentials(flow)
    DangerButton(
        stringResource(R.string.recovery_off_confirm),
        { scope.launch { flow.turnOff() } },
        enabled = flow.canConfirm,
    )
}

@Composable
private fun RecoveryCredentials(flow: RecoveryKeySettingsModel) {
    PasswordField(stringResource(R.string.field_password), flow.password)
    if (flow.needsSecretKey) {
        SecretKeyField(flow.typedSecretKey) { flow.typedSecretKey = it }
    }
    flow.problem?.let { ErrorText(formProblemText(it)) }
    if (flow.working) BusyRow(stringResource(R.string.recovery_working))
}

/** The last two groups of a Recovery Key, typed without the dash, are 8 characters. */
internal const val VERIFY_TAIL_LENGTH = TAIL_LENGTH
