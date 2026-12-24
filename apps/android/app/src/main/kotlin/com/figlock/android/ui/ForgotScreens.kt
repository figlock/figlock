package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.figlock.android.R
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.ForgotModel
import com.figlock.android.vault.ForgotStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Forgot password?": FigLock cannot reset a password. With a Recovery Key the vault can be opened again, with a new
 * password and a new Secret Key; without one there is nothing to recover from. The first step says which of the two
 * this vault is, the others walk through the key, the new password and the new Secret Key (frame c03 of the prototype).
 */
@Composable
fun ForgotScreen(model: AppViewModel) {
    val flow = model.forgot
    if (flow == null || flow.step == ForgotStep.Intro) {
        ForgotIntro(model)
    } else {
        ForgotStepScreen(model, flow)
    }
}

@Composable
private fun ForgotIntro(model: AppViewModel) {
    val has = model.hasRecoveryKey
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
                RemoveVaultBlock(model)
            }
            Column(
                modifier = Modifier.padding(horizontal = FLSpace.s4).padding(bottom = FLSpace.s4),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
            ) {
                PrimaryButton(
                    stringResource(R.string.forgot_use_key),
                    { model.forgot?.begin() },
                    enabled = has == true,
                )
                SecondaryButton(stringResource(R.string.forgot_back), model::back)
            }
        }
    }
}

@Composable
private fun ForgotStepScreen(
    model: AppViewModel,
    flow: ForgotModel,
) {
    val scope = rememberCoroutineScope()
    when (flow.step) {
        ForgotStep.Key -> {
            PageScaffold(
                title = stringResource(R.string.forgot_key_title),
                subtitle = stringResource(R.string.forgot_key_lead),
                onBack = model::back,
            ) {
                LabeledField(
                    label = stringResource(R.string.forgot_key_field),
                    value = flow.recoveryKey,
                    onValueChange = {
                        flow.recoveryKey = it
                        flow.clearProblem()
                    },
                    mono = true,
                    formatKey = true,
                    singleLine = false,
                    keyboardOptions = CODE_KEYBOARD_OPTIONS,
                )
                flow.problem?.let { ErrorText(formProblemText(it)) }
                if (flow.working) BusyRow(stringResource(R.string.forgot_checking))
                PrimaryButton(
                    stringResource(R.string.forgot_key_check),
                    { scope.launch { flow.checkKey() } },
                    enabled = flow.recoveryKey.isNotBlank() && !flow.working,
                )
                RemoveVaultBlock(model)
            }
        }

        ForgotStep.Password -> {
            PageScaffold(
                title = stringResource(R.string.forgot_password_title),
                subtitle = stringResource(R.string.forgot_password_lead),
                onBack = model::back,
            ) {
                PasswordField(
                    stringResource(R.string.password_new),
                    flow.newPassword,
                    supporting = stringResource(R.string.password_new_hint),
                )
                PasswordField(stringResource(R.string.field_confirm_password), flow.confirmation, revealable = false)
                if (flow.confirmation.text.isNotEmpty() && !flow.passwordsMatch) {
                    ErrorText(stringResource(R.string.problem_passwords_differ))
                }
                flow.problem?.let { ErrorText(formProblemText(it)) }
                if (flow.working) BusyRow(stringResource(R.string.forgot_working))
                PrimaryButton(
                    stringResource(R.string.action_continue),
                    { scope.launch { flow.choosePassword() } },
                    enabled = flow.canChoosePassword,
                )
            }
        }

        ForgotStep.SecretKey -> {
            ForgotSecretKey(model, flow)
        }

        ForgotStep.Verify -> {
            ForgotVerify(model, flow)
        }

        ForgotStep.Intro -> {
            Unit
        }
    }
}

@Composable
private fun ForgotSecretKey(
    model: AppViewModel,
    flow: ForgotModel,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val kitName = stringResource(R.string.security_kit_name)
    var failed by remember { mutableStateOf(false) }
    val saver =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri != null) {
                scope.launch {
                    val pdf = flow.kit()
                    failed = !(pdf != null && withContext(Dispatchers.IO) { writeSecretKeyPdf(context, uri, pdf) })
                }
            }
        }
    PageScaffold(
        title = stringResource(R.string.secret_key_title),
        subtitle = stringResource(R.string.secret_key_subtitle),
        onBack = model::back,
    ) {
        Notice(stringResource(R.string.forgot_secret_key_new_notice), isError = false)
        Notice(stringResource(R.string.secret_key_notice), isError = false)
        val shown = flow.secretKeyShown
        CodeBox(
            secretKeyRows(if (shown) flow.secretKeyText() else HIDDEN_KEY),
            stringResource(if (shown) R.string.secret_key_label else R.string.secret_key_hidden_label),
        )
        SecondaryButton(
            stringResource(if (shown) R.string.secret_key_hide else R.string.secret_key_show),
            { flow.secretKeyShown = !shown },
        )
        if (failed) Notice(stringResource(R.string.security_kit_failed), isError = true)
        GroupCard {
            SettingsRow(
                title = stringResource(R.string.recovery_save_pdf),
                value = stringResource(R.string.security_save_pdf_note),
                icon = Icons.Filled.Download,
                onClick = { saver.launch("$kitName.pdf") },
            )
            RowDivider(SETTINGS_INDENT)
            SettingsRow(
                title = stringResource(R.string.recovery_print),
                value = stringResource(R.string.security_print_note),
                icon = Icons.Filled.Print,
                onClick = {
                    scope.launch {
                        val pdf = flow.kit()
                        if (pdf == null) failed = true else printSecretKeyPdf(context, kitName, pdf)
                    }
                },
            )
        }
        PrimaryButton(stringResource(R.string.secret_key_continue), flow::toVerify)
    }
}

@Composable
private fun ForgotVerify(
    model: AppViewModel,
    flow: ForgotModel,
) {
    val scope = rememberCoroutineScope()
    PageScaffold(
        title = stringResource(R.string.verify_title),
        subtitle = stringResource(R.string.verify_subtitle),
        onBack = model::back,
    ) {
        LabeledField(
            label = stringResource(R.string.verify_field),
            value = flow.verification,
            onValueChange = {
                flow.verification = it
                flow.clearProblem()
            },
            placeholder = stringResource(R.string.verify_placeholder),
            mono = true,
            keyboardOptions = CODE_KEYBOARD_OPTIONS,
        )
        flow.problem?.let {
            ErrorText(
                if (it == com.figlock.android.vault.FormProblem.KeyNotSaved) {
                    stringResource(R.string.problem_secret_key_not_saved)
                } else {
                    formProblemText(it)
                },
            )
        }
        if (flow.working) BusyRow(stringResource(R.string.forgot_opening))
        PrimaryButton(
            stringResource(R.string.forgot_finish),
            { scope.launch { flow.finish()?.let(model::recoveryFinished) } },
            enabled = flow.verification.trim().length >= VERIFY_TAIL_LENGTH && !flow.working,
        )
    }
}

/**
 * For someone with no Recovery Key, or who lost it: remove the vault from this phone and set up again, as on iOS. The
 * synced copies are not deleted.
 */
@Composable
private fun RemoveVaultBlock(model: AppViewModel) {
    var confirming by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.padding(top = FLSpace.s4),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
    ) {
        Text(stringResource(R.string.forgot_lost_title), style = flText(FLText.base, FLWeight.semibold))
        Text(
            stringResource(R.string.forgot_lost_note),
            style = flText(FLText.sm, color = FigLock.colors.textSecondary),
        )
        model.problem?.let { ErrorText(problemText(it)) }
        TextButton(onClick = { confirming = true }, enabled = !model.busy) {
            Text(stringResource(R.string.forgot_remove), color = FigLock.colors.danger)
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            icon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = FigLock.colors.danger) },
            title = { Text(stringResource(R.string.remove_title)) },
            text = { Text(stringResource(R.string.remove_message), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        model.removeVault()
                    },
                ) { Text(stringResource(R.string.forgot_remove_confirm), color = FigLock.colors.danger) }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirming = false },
                ) { Text(stringResource(R.string.form_cancel)) }
            },
        )
    }
}
