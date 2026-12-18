package com.figlock.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FigLock
import uniffi.figlock_ffi.deleteRemotePhrase

/**
 * Settings > Remove this vault (FIG-401), as on the iPhone: two separate actions. Remove from this phone forgets the
 * vault here and leaves the synced copies; Delete everywhere also deletes the encrypted copy in Google Drive. Each one
 * has its own confirmation, and nothing here is ever written to a log.
 */
@Composable
internal fun RemoveVaultPage(model: AppViewModel) {
    SettingsSubPage(model, stringResource(R.string.settings_remove)) {
        Column(verticalArrangement = Arrangement.spacedBy(FLSpace.s2), modifier = Modifier.padding(top = FLSpace.s2)) {
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.remove_here),
                    value = stringResource(R.string.remove_here_note),
                    icon = Icons.AutoMirrored.Filled.Logout,
                    onClick = { model.showDialog(SettingsDialog.RemoveVault) },
                    destructive = true,
                )
            }
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.remove_everywhere),
                    value = stringResource(R.string.remove_everywhere_note),
                    icon = Icons.Filled.DeleteForever,
                    onClick = { model.askDeleteDrive(true) },
                    destructive = true,
                )
            }
            model.problem?.let { ErrorText(problemText(it)) }
        }
    }
    if (model.deleteDriveTyped != null) DeleteEverywhereDialog(model)
}

/** The typed confirmation before everything goes (ADR-0035): the phrase has to be typed, the button waits for it. */
@Composable
private fun DeleteEverywhereDialog(model: AppViewModel) {
    val phrase = deleteRemotePhrase()
    AlertDialog(
        onDismissRequest = { model.askDeleteDrive(false) },
        title = { Text(stringResource(R.string.remove_everywhere_title), color = FigLock.colors.danger) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val explain =
                    if (model.signedInToDrive) {
                        R.string.remove_everywhere_explain
                    } else {
                        R.string.remove_everywhere_explain_local
                    }
                Text(
                    stringResource(explain),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.remove_everywhere_keep),
                    style = flText(FLText.sm, color = FigLock.colors.textSecondary),
                )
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
                if (model.deleteDriveBusy) BusyRow(stringResource(R.string.remove_everywhere_working))
            }
        },
        confirmButton = {
            Button(
                onClick = model::deleteEverywhere,
                enabled = model.deleteDriveConfirmed && !model.deleteDriveBusy,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
            ) { Text(stringResource(R.string.remove_everywhere)) }
        },
        dismissButton = {
            TextButton(
                onClick = { model.askDeleteDrive(false) },
                enabled = !model.deleteDriveBusy,
            ) { Text(stringResource(R.string.form_cancel)) }
        },
    )
}
