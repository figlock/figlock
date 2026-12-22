package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.figlock.android.R
import com.figlock.android.theme.FLRadius
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.DeleteProblem
import com.figlock.android.vault.SyncProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.deleteRemotePhrase

/** The Settings tab and the pages that open from it. The Vault tab is [VaultListScreen]. */
@Composable
fun SettingsScreen(model: AppViewModel) {
    when (model.settingsPage) {
        SettingsPage.Security -> SecurityPage(model)
        SettingsPage.Biometric -> BiometricPage(model)
        SettingsPage.ChangePassword -> ChangePasswordPage(model)
        SettingsPage.RecoveryKey -> RecoveryKeyPage(model)
        SettingsPage.Sync -> SyncPage(model)
        SettingsPage.Devices -> DevicesPage(model)
        SettingsPage.Health -> HealthPage(model)
        SettingsPage.Import -> ImportPage(model)
        SettingsPage.Export -> ExportPage(model)
        SettingsPage.About -> AboutPage(model)
        SettingsPage.RemoveVault -> RemoveVaultPage(model)
        else -> SettingsMain(model)
    }
    SettingsDialogs(model)
}

@Composable
private fun SettingsMain(model: AppViewModel) {
    val autofillOn = rememberAutofillOn(model)
    TabbedPage(model, inSettings = true, title = stringResource(R.string.settings_title)) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = FLSpace.s4)
                    .padding(bottom = FLSpace.s6),
        ) {
            if (!autofillOn) {
                SectionTitle(stringResource(R.string.settings_section_autofill))
                GroupCard { AutofillRow(model) }
                Footnote(stringResource(R.string.settings_autofill_note))
            }
            SectionTitle(stringResource(R.string.settings_section_general))
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.settings_appearance),
                    value = appearanceLabel(model.appearance),
                    icon = Icons.Filled.Contrast,
                    onClick = { model.showDialog(SettingsDialog.Appearance) },
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.settings_autolock),
                    value = autoLockLabel(model.autoLock),
                    icon = Icons.Filled.Schedule,
                    onClick = { model.showDialog(SettingsDialog.AutoLock) },
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.settings_biometric),
                    value =
                        stringResource(
                            when {
                                model.quickOn -> R.string.settings_biometric_on
                                model.quickAvailable() -> R.string.settings_biometric_off
                                else -> R.string.settings_biometric_unavailable
                            },
                        ),
                    icon = Icons.Filled.Fingerprint,
                    onClick = { model.showSettings(SettingsPage.Biometric) },
                )
            }
            SectionTitle(stringResource(R.string.settings_section_vault))
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.settings_security),
                    value = stringResource(R.string.settings_security_note),
                    icon = Icons.Filled.Key,
                    onClick = { model.showSettings(SettingsPage.Security) },
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.settings_health),
                    value = stringResource(R.string.settings_health_note),
                    icon = Icons.Filled.VerifiedUser,
                    onClick = { model.showSettings(SettingsPage.Health) },
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.settings_devices),
                    value = stringResource(R.string.settings_devices_note),
                    icon = Icons.Filled.Devices,
                    onClick = { model.showSettings(SettingsPage.Devices) },
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.settings_sync),
                    value =
                        stringResource(
                            if (model.syncEnabled) R.string.settings_sync_drive else R.string.settings_sync_phone_only,
                        ),
                    icon = Icons.Filled.Sync,
                    onClick = { model.showSettings(SettingsPage.Sync) },
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.settings_import),
                    value = stringResource(R.string.settings_import_note),
                    icon = Icons.Filled.Download,
                    onClick = { model.showSettings(SettingsPage.Import) },
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.settings_export),
                    value = stringResource(R.string.settings_export_note),
                    icon = Icons.Filled.Upload,
                    onClick = { model.showSettings(SettingsPage.Export) },
                )
            }
            SectionTitle(stringResource(R.string.settings_section_more))
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.settings_remove),
                    value = null,
                    icon = Icons.Filled.Delete,
                    onClick = { model.showSettings(SettingsPage.RemoveVault) },
                    destructive = true,
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.settings_about),
                    value = null,
                    icon = Icons.Filled.Info,
                    onClick = { model.showSettings(SettingsPage.About) },
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.settings_lock),
                    value = null,
                    icon = Icons.Filled.Lock,
                    onClick = model::lock,
                )
            }
        }
    }
}

internal val SETTINGS_INDENT = 68.dp

/** A Settings sub page: the round back button, the large title, then the content scrolling. */
@Composable
internal fun SettingsSubPage(
    model: AppViewModel,
    title: String,
    actions: @Composable RowScope.() -> Unit = {},
    fab: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.systemBarsPadding()) {
            Column {
                SmallTopBar(title, model::settingsBack, stringResource(R.string.settings_back), actions)
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = FLSpace.s4)
                            .padding(bottom = if (fab != null) FAB_CLEARANCE else FLSpace.s6),
                ) {
                    content()
                }
            }
            if (fab != null) {
                Box(modifier = Modifier.align(Alignment.BottomEnd).padding(FLSpace.s4)) { fab() }
            }
        }
    }
}

private val FAB_CLEARANCE = 96.dp

@Composable
internal fun SectionHeader(text: String) = SectionTitle(text)

@Composable
internal fun Footnote(text: String) {
    Text(
        text,
        style = flText(FLText.sm, color = FigLock.colors.textTertiary),
        modifier = Modifier.padding(horizontal = FLSpace.s4, vertical = FLSpace.s2),
    )
}

/** One tappable row of a card: an icon tile, the title, a quiet second line, and a chevron when it opens something. */
@Composable
internal fun SettingsRow(
    title: String,
    value: String?,
    onClick: (() -> Unit)?,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    /** A small spinner at the end, for a row whose state is being found out. */
    busy: Boolean = false,
) {
    val c = FigLock.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                ).padding(horizontal = FLSpace.s4, vertical = FLSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
    ) {
        if (icon != null) IconTile(icon, size = 40.dp, corner = FLRadius.sm, glyph = 22.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style =
                    flText(
                        FLText.md,
                        color =
                            when {
                                !enabled -> c.textSecondary
                                destructive -> c.danger
                                else -> c.text
                            },
                    ),
            )
            if (value != null) Text(value, style = flText(FLText.base, color = c.textSecondary))
        }
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        if (onClick != null && icon != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.textTertiary)
        }
    }
}

/** What the last action did, in words, at the top of a page. */
@Composable
internal fun NoticeLine(model: AppViewModel) {
    val notice = model.settingsNotice ?: return
    val (text, failed) =
        when (notice) {
            SettingsNotice.SyncStopped -> R.string.sync_stopped to false
            SettingsNotice.SyncForeign -> R.string.sync_foreign_off to true
            SettingsNotice.DriveCopyDeleted -> R.string.sync_deleted to false
            SettingsNotice.KitSaved -> R.string.security_kit_saved to false
            SettingsNotice.KitFailed -> R.string.security_kit_failed to true
            SettingsNotice.QuickOn -> R.string.quick_on_done to false
            SettingsNotice.QuickOff -> R.string.quick_off_done to false
            SettingsNotice.QuickNotHardware -> R.string.quick_not_hardware to true
            SettingsNotice.QuickFailed -> R.string.quick_failed to true
        }
    Notice(stringResource(text), isError = failed, modifier = Modifier.padding(vertical = FLSpace.s2))
}

@Composable
private fun SecurityPage(model: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saver =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri != null) {
                scope.launch {
                    val pdf = model.secretKeyPdf()
                    model.kitDone(pdf != null && withContext(Dispatchers.IO) { writeSecretKeyPdf(context, uri, pdf) })
                }
            }
        }
    val kitName = stringResource(R.string.security_kit_name)
    SettingsSubPage(model, stringResource(R.string.security_title)) {
        NoticeLine(model)
        SectionHeader(stringResource(R.string.security_password_section))
        GroupCard {
            SettingsRow(
                title = stringResource(R.string.security_change_password),
                value = null,
                icon = Icons.Filled.LockReset,
                onClick = { model.showSettings(SettingsPage.ChangePassword) },
            )
        }
        Footnote(stringResource(R.string.security_change_password_note))
        SectionHeader(stringResource(R.string.security_secret_key))
        if (model.keepsSecretKey) {
            SecretKeyBox(model)
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.security_save_pdf),
                    value = stringResource(R.string.security_save_pdf_note),
                    icon = Icons.Filled.Download,
                    onClick = { saver.launch("$kitName.pdf") },
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.security_print),
                    value = stringResource(R.string.security_print_note),
                    icon = Icons.Filled.Print,
                    onClick = {
                        scope.launch {
                            val pdf = model.secretKeyPdf()
                            if (pdf == null) {
                                model.kitDone(false)
                            } else {
                                printSecretKeyPdf(context, kitName, pdf)
                            }
                        }
                    },
                )
            }
            Footnote(stringResource(R.string.security_secret_key_note))
            Footnote(stringResource(R.string.security_pdf_warning))
        } else {
            Footnote(stringResource(R.string.security_not_kept))
        }
        SectionHeader(stringResource(R.string.security_recovery_section))
        val recoveryOn = model.hasRecoveryKey == true
        GroupCard {
            SettingsRow(
                title =
                    stringResource(
                        if (recoveryOn) R.string.security_recovery_on else R.string.security_recovery_off,
                    ),
                value = if (recoveryOn) null else stringResource(R.string.security_recovery_off_note),
                icon = Icons.Filled.GppMaybe,
                onClick = null,
            )
            RowDivider(SETTINGS_INDENT)
            SettingsRow(
                title = stringResource(if (recoveryOn) R.string.recovery_replace else R.string.recovery_setup),
                value = null,
                icon = Icons.Filled.Autorenew,
                onClick = { model.showSettings(SettingsPage.RecoveryKey) },
            )
        }
        if (recoveryOn) Footnote(stringResource(R.string.security_recovery_on_note))
    }
}

/** The Secret Key, masked until the person taps Show; it masks itself again after 10 seconds. */
@Composable
private fun SecretKeyBox(model: AppViewModel) {
    val reveal = model.keyReveal
    val key = reveal.valueOf(SECRET_KEY_FIELD)
    val label = stringResource(if (key != null) R.string.secret_key_label else R.string.secret_key_hidden_label)
    GroupCard(modifier = Modifier.padding(bottom = FLSpace.s3)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = FLSpace.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = secretKeyRows(key ?: HIDDEN_KEY),
                style = flText(FLText.md, FLWeight.medium).copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.weight(1f).padding(vertical = FLSpace.s4).semantics { contentDescription = label },
            )
            RoundIconButton(
                icon = if (key != null) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                label = stringResource(if (key != null) R.string.action_hide else R.string.action_show),
                onClick = model::toggleSecretKey,
            )
        }
    }
    if (key != null) Footnote(stringResource(R.string.security_key_note))
}

@Composable
private fun SyncPage(model: AppViewModel) {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            model.turnOnDriveSync(result.data)
        }
    val signIn = {
        model.driveSignInIntentForSync()?.let {
            // Google's sign-in is another app's screen: leaving for it must not lock the vault and lose the result.
            model.systemScreenOpening()
            launcher.launch(it)
        } ?: Unit
    }
    SettingsSubPage(model, stringResource(R.string.sync_title)) {
        NoticeLine(model)
        SectionHeader(stringResource(R.string.sync_where))
        if (model.syncVerifying) {
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.settings_sync_drive),
                    value = stringResource(R.string.sync_checking),
                    icon = Icons.Filled.Cloud,
                    onClick = null,
                    busy = true,
                )
            }
        } else if (model.syncEnabled) {
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.settings_sync_drive),
                    value =
                        syncStatusText(model).let { status ->
                            model.accountEmail?.let { stringResource(R.string.sync_row_account, it, status) } ?: status
                        },
                    icon = Icons.Filled.Cloud,
                    onClick = null,
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.sync_now),
                    value = null,
                    icon = Icons.Filled.Sync,
                    onClick = { model.requestSync() },
                    enabled = model.syncLine != SyncLine.Syncing,
                )
                RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(R.string.sync_stop),
                    value = stringResource(R.string.sync_stop_note),
                    icon = Icons.Filled.CloudOff,
                    onClick = model::stopSync,
                )
            }
        } else if (model.removedFromVault) {
            Footnote(stringResource(R.string.sync_removed))
        } else {
            Footnote(stringResource(R.string.sync_phone_only))
            model.accountEmail?.let { Footnote(stringResource(R.string.sync_signed_in_as, it)) }
            if (model.driveConfigured) {
                Column(modifier = Modifier.padding(vertical = FLSpace.s2)) {
                    PrimaryButton(
                        stringResource(R.string.sync_turn_on),
                        { if (!model.resumeDriveSync()) signIn() },
                    )
                }
            } else {
                Footnote(stringResource(R.string.sync_not_configured))
            }
        }
        if (!model.removedFromVault) Footnote(stringResource(R.string.sync_drive_footnote))
        if (model.driveConfigured && !model.removedFromVault && (model.syncEnabled || model.accountEmail != null)) {
            SectionHeader(stringResource(R.string.sync_section_delete))
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.sync_delete),
                    value = stringResource(R.string.sync_delete_note),
                    icon = Icons.Filled.Delete,
                    onClick = { model.askDeleteDrive(true) },
                    destructive = true,
                )
            }
        }
    }
    if (model.deleteDriveTyped != null) DeleteDriveDialog(model)
}

@Composable
private fun syncStatusText(model: AppViewModel): String {
    val problem = model.syncProblem
    return when {
        model.syncLine == SyncLine.Syncing -> {
            stringResource(R.string.sync_syncing)
        }

        model.syncLine == SyncLine.Offline -> {
            stringResource(R.string.sync_offline)
        }

        model.syncLine == SyncLine.Attention -> {
            stringResource(syncProblemRes(problem))
        }

        model.lastSyncMs != null -> {
            val time =
                android.text.format.DateFormat
                    .getTimeFormat(LocalContext.current)
                    .format(model.lastSyncMs)
            stringResource(R.string.sync_status_last, time)
        }

        else -> {
            stringResource(R.string.sync_status_on)
        }
    }
}

private fun syncProblemRes(problem: SyncProblem?): Int =
    when (problem) {
        SyncProblem.SignIn -> R.string.sync_sign_in_again
        SyncProblem.RemoteLost -> R.string.sync_remote_lost
        SyncProblem.ForeignVault -> R.string.sync_foreign
        SyncProblem.Damaged -> R.string.sync_damaged
        else -> R.string.sync_failed
    }

/** The question before the Drive copy goes (ADR-0035): the phrase has to be typed, the button waits for it. */
@Composable
private fun DeleteDriveDialog(model: AppViewModel) {
    val phrase = deleteRemotePhrase()
    AlertDialog(
        onDismissRequest = { model.askDeleteDrive(false) },
        title = { Text(stringResource(R.string.sync_delete)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.sync_delete_explain), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = model.deleteDriveTyped.orEmpty(),
                    onValueChange = model::typeDeleteDrive,
                    label = { Text(stringResource(R.string.sync_delete_field)) },
                    placeholder = { Text(phrase) },
                    supportingText = { Text(stringResource(R.string.sync_delete_type, phrase)) },
                    singleLine = true,
                    enabled = !model.deleteDriveBusy,
                    keyboardOptions =
                        KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
                    modifier = Modifier.fillMaxWidth(),
                )
                model.deleteDriveProblem?.let { ErrorText(stringResource(deleteProblemRes(it))) }
                if (model.deleteDriveBusy) BusyRow(stringResource(R.string.sync_delete_working))
            }
        },
        confirmButton = {
            Button(
                onClick = model::deleteDriveCopy,
                enabled = model.deleteDriveConfirmed && !model.deleteDriveBusy,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
            ) { Text(stringResource(R.string.sync_delete)) }
        },
        dismissButton = {
            TextButton(
                onClick = { model.askDeleteDrive(false) },
                enabled = !model.deleteDriveBusy,
            ) { Text(stringResource(R.string.form_cancel)) }
        },
    )
}

internal fun deleteProblemRes(problem: DeleteProblem): Int =
    when (problem) {
        DeleteProblem.SignIn -> R.string.sync_delete_sign_in
        DeleteProblem.Offline -> R.string.sync_delete_offline
        DeleteProblem.ForeignVault -> R.string.sync_delete_foreign
        DeleteProblem.Damaged -> R.string.sync_delete_damaged
        DeleteProblem.Incomplete -> R.string.sync_delete_incomplete
        DeleteProblem.Failed -> R.string.sync_delete_failed
    }

/** Turning fingerprint unlock on from Settings needs the password once, to make the unlock key. */
@Composable
internal fun QuickPasswordDialog(model: AppViewModel) {
    AlertDialog(
        onDismissRequest = { model.askTurnOnQuick(false) },
        title = { Text(stringResource(R.string.quick_ask_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.quick_ask_explain), style = MaterialTheme.typography.bodyMedium)
                PasswordField(stringResource(R.string.field_password), model.quickPasswordInput)
                model.quickAskProblem?.let {
                    ErrorText(
                        stringResource(
                            when (it) {
                                QuickProblem.WrongPassword -> R.string.problem_wrong_password
                                QuickProblem.Paused -> R.string.problem_paused
                            },
                        ),
                    )
                }
                if (model.quickAskBusy) BusyRow(stringResource(R.string.working_unlock))
            }
        },
        confirmButton = {
            Button(
                onClick = model::confirmTurnOnQuick,
                enabled = !model.quickAskBusy && model.quickPasswordInput.text.isNotEmpty(),
            ) { Text(stringResource(R.string.quick_ask_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = { model.askTurnOnQuick(false) }, enabled = !model.quickAskBusy) {
                Text(stringResource(R.string.form_cancel))
            }
        },
    )
}

/** After a password unlock: offer fingerprint unlock once. "Not now" is remembered; Settings can still turn it on. */
@Composable
fun QuickOfferDialog(model: AppViewModel) {
    AlertDialog(
        onDismissRequest = { model.answerQuickOffer(false) },
        title = { Text(stringResource(R.string.quick_offer_title)) },
        text = { Text(stringResource(R.string.quick_offer_body), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(onClick = { model.answerQuickOffer(true) }) { Text(stringResource(R.string.quick_offer_yes)) }
        },
        dismissButton = {
            TextButton(onClick = { model.answerQuickOffer(false) }) { Text(stringResource(R.string.quick_offer_no)) }
        },
    )
}
