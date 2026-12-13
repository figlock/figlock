package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.figlock.android.R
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
        SettingsPage.Sync -> SyncPage(model)
        else -> SettingsMain(model)
    }
}

/** The two destinations of the app: the vault and Settings (the bottom bar of the Android prototype). */
@Composable
fun VaultTabs(
    model: AppViewModel,
    inSettings: Boolean,
) {
    NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
        NavigationBarItem(
            selected = !inSettings,
            onClick = { model.showSettings(null) },
            icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
            label = { Text(stringResource(R.string.tab_vault)) },
        )
        NavigationBarItem(
            selected = inSettings,
            onClick = { model.showSettings(SettingsPage.Main) },
            icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
            label = { Text(stringResource(R.string.tab_settings)) },
        )
    }
}

@Composable
private fun SettingsMain(model: AppViewModel) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.systemBarsPadding()) {
            Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
                )
                SectionHeader(stringResource(R.string.settings_section_vault))
                SettingsRow(
                    title = stringResource(R.string.settings_security),
                    value = stringResource(R.string.settings_security_note),
                    onClick = { model.showSettings(SettingsPage.Security) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsRow(
                    title = stringResource(R.string.settings_sync),
                    value =
                        stringResource(
                            if (model.syncEnabled) R.string.settings_sync_drive else R.string.settings_sync_phone_only,
                        ),
                    onClick = { model.showSettings(SettingsPage.Sync) },
                )
                SectionHeader(stringResource(R.string.settings_section_more))
                SettingsRow(title = stringResource(R.string.vault_lock), value = null, onClick = model::lock)
            }
            VaultTabs(model, inSettings = true)
        }
    }
}

/** A Settings sub page: a back button, the title, then the content scrolling. */
@Composable
private fun SettingsSubPage(
    model: AppViewModel,
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            TextButton(onClick = model::settingsBack, modifier = Modifier.padding(start = 8.dp)) {
                Text(stringResource(R.string.settings_back))
            }
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            content()
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun Footnote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )
}

/** One tappable row: the title, a quiet second line, and room for a trailing control. */
@Composable
private fun SettingsRow(
    title: String,
    value: String?,
    onClick: (() -> Unit)?,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .then(
                    if (onClick !=
                        null
                    ) {
                        Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                ).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color =
                    when {
                        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                        destructive -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurface
                    },
            )
            if (value != null) {
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** What the last action did, in words, at the top of a page. */
@Composable
private fun NoticeLine(model: AppViewModel) {
    val notice = model.settingsNotice ?: return
    val (text, failed) =
        when (notice) {
            SettingsNotice.SyncStopped -> R.string.sync_stopped to false
            SettingsNotice.DriveCopyDeleted -> R.string.sync_deleted to false
            SettingsNotice.KitSaved -> R.string.security_kit_saved to false
            SettingsNotice.KitFailed -> R.string.security_kit_failed to true
        }
    if (failed) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) { ErrorText(stringResource(text)) }
    } else {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyMedium,
            color = FigLock.colors.success,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
    }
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
        SectionHeader(stringResource(R.string.security_secret_key))
        if (model.keepsSecretKey) {
            SecretKeyBox(model)
            SettingsRow(
                title = stringResource(R.string.security_save_pdf),
                value = stringResource(R.string.security_save_pdf_note),
                onClick = { saver.launch("$kitName.pdf") },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsRow(
                title = stringResource(R.string.security_print),
                value = stringResource(R.string.security_print_note),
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
            Footnote(stringResource(R.string.security_secret_key_note))
            Footnote(stringResource(R.string.security_pdf_warning))
        } else {
            Footnote(stringResource(R.string.security_not_kept))
        }
    }
}

/** The Secret Key, masked until the person taps Show; it masks itself again after 10 seconds. */
@Composable
private fun SecretKeyBox(model: AppViewModel) {
    val reveal = model.keyReveal
    val key = reveal.valueOf(SECRET_KEY_FIELD)
    val label = stringResource(if (key != null) R.string.secret_key_label else R.string.secret_key_hidden_label)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = secretKeyRows(key ?: HIDDEN_KEY),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface,
            modifier =
                Modifier
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                    .padding(16.dp)
                    .semantics { contentDescription = label },
        )
        TextButton(onClick = model::toggleSecretKey) {
            Text(stringResource(if (key != null) R.string.action_hide else R.string.action_show))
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
    val signIn = { model.driveSignInIntentForSync()?.let(launcher::launch) ?: Unit }
    SettingsSubPage(model, stringResource(R.string.sync_title)) {
        NoticeLine(model)
        SectionHeader(stringResource(R.string.sync_where))
        if (model.syncEnabled) {
            SettingsRow(
                title = stringResource(R.string.settings_sync_drive),
                value =
                    syncStatusText(model).let { status ->
                        model.accountEmail?.let { stringResource(R.string.sync_row_account, it, status) } ?: status
                    },
                onClick = null,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsRow(
                title = stringResource(R.string.sync_now),
                value = null,
                onClick = { model.requestSync() },
                enabled = model.syncLine != SyncLine.Syncing,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsRow(
                title = stringResource(R.string.sync_stop),
                value = stringResource(R.string.sync_stop_note),
                onClick = model::stopSync,
            )
        } else {
            Footnote(stringResource(R.string.sync_phone_only))
            model.accountEmail?.let { Footnote(stringResource(R.string.sync_signed_in_as, it)) }
            if (model.driveConfigured) {
                Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                    PrimaryButton(
                        stringResource(R.string.sync_turn_on),
                        { if (!model.resumeDriveSync()) signIn() },
                    )
                }
            } else {
                Footnote(stringResource(R.string.sync_not_configured))
            }
        }
        Footnote(stringResource(R.string.sync_drive_footnote))
        if (model.driveConfigured) {
            SectionHeader(stringResource(R.string.sync_section_delete))
            SettingsRow(
                title = stringResource(R.string.sync_delete),
                value = stringResource(R.string.sync_delete_note),
                onClick = { model.askDeleteDrive(true) },
                destructive = true,
            )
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

private fun deleteProblemRes(problem: DeleteProblem): Int =
    when (problem) {
        DeleteProblem.SignIn -> R.string.sync_delete_sign_in
        DeleteProblem.Offline -> R.string.sync_delete_offline
        DeleteProblem.ForeignVault -> R.string.sync_delete_foreign
        DeleteProblem.Damaged -> R.string.sync_delete_damaged
        DeleteProblem.Incomplete -> R.string.sync_delete_incomplete
        DeleteProblem.Failed -> R.string.sync_delete_failed
    }
