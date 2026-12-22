package com.figlock.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.DeviceRow
import com.figlock.android.vault.DevicesModel
import com.figlock.android.vault.RevokeFailure
import com.figlock.android.vault.RevokeNotice
import kotlinx.coroutines.launch

/** Settings > Devices: the devices that can open this vault, each with a menu, a detail sheet, rename and revoke. */
@Composable
fun DevicesPage(model: AppViewModel) {
    val devices = model.devices ?: return
    var renaming by remember { mutableStateOf<String?>(null) }
    var revoking by remember { mutableStateOf<String?>(null) }
    SettingsSubPage(model, stringResource(R.string.devices_title)) {
        (devices.notice as? RevokeNotice.Revoked)?.let {
            Notice(
                stringResource(R.string.devices_revoked, it.name),
                isError = false,
                modifier = Modifier.padding(vertical = FLSpace.s2),
            )
        }
        AddDeviceBanner(
            canAdd = model.syncEnabled && model.signedInToDrive && !model.removedFromVault,
            removed = model.removedFromVault,
            onAdd = model::openAddDevice,
        )
        SectionHeader(stringResource(R.string.devices_your))
        GroupCard {
            devices.rows.forEachIndexed { index, row ->
                if (index > 0) RowDivider(SETTINGS_INDENT)
                DeviceRowItem(
                    row,
                    onOpen = { devices.open(row.id) },
                    onRename = { renaming = row.id },
                    onRevoke = { revoking = row.id },
                )
            }
        }
        Row(
            modifier = Modifier.padding(horizontal = FLSpace.s4, vertical = FLSpace.s3),
            horizontalArrangement = Arrangement.spacedBy(FLSpace.s2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                tint = FigLock.colors.textSecondary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                stringResource(R.string.devices_footer),
                style = flText(FLText.sm, color = FigLock.colors.textSecondary),
            )
        }
    }
    model.addDevice?.let { AddDeviceSheet(it, onClose = model::closeAddDevice) }
    devices.open?.let { row ->
        DeviceSheet(
            row,
            onDismiss = { devices.open(null) },
            onRename = { renaming = row.id },
            onRevoke = { revoking = row.id },
        )
    }
    renaming?.let { id ->
        devices.rows.firstOrNull { it.id == id }?.let { row ->
            RenameDialog(
                row,
                onDismiss = { renaming = null },
                onSave = {
                    devices.rename(id, it)
                    renaming = null
                },
            )
        } ?: run { renaming = null }
    }
    revoking?.let { id ->
        devices.rows.firstOrNull { it.id == id }?.let { row ->
            RevokeDialog(devices, row, onDismiss = { revoking = null })
        } ?: run { revoking = null }
    }
}

private fun deviceIcon(row: DeviceRow): ImageVector {
    val name = row.displayName.lowercase()
    return when {
        row.isThisDevice -> Icons.Filled.PhoneAndroid
        "mac" in name || "laptop" in name || "windows" in name || "linux" in name -> Icons.Filled.Laptop
        "iphone" in name || "pixel" in name || "phone" in name || "android" in name -> Icons.Filled.PhoneAndroid
        else -> Icons.Filled.Devices
    }
}

@Composable
private fun DeviceSubtitle(row: DeviceRow) {
    val c = FigLock.colors
    if (row.isThisDevice) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FLSpace.s1)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = c.success, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.devices_this_phone), style = flText(FLText.base, color = c.success))
        }
    } else {
        val added =
            row.addedMs?.let {
                android.text.format.DateFormat
                    .getMediumDateFormat(
                        LocalContext.current,
                    ).format(it)
            }
        Text(
            if (added !=
                null
            ) {
                stringResource(R.string.devices_added, added)
            } else {
                stringResource(R.string.devices_added_unknown)
            },
            style = flText(FLText.base, color = c.textSecondary),
        )
    }
}

@Composable
private fun DeviceRowItem(
    row: DeviceRow,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onRevoke: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(role = Role.Button, onClick = onOpen)
                .padding(start = FLSpace.s4, top = FLSpace.s2, bottom = FLSpace.s2, end = FLSpace.s1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
    ) {
        IconTile(deviceIcon(row), size = 40.dp, glyph = 22.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.displayName, style = flText(FLText.md), maxLines = 1)
            DeviceSubtitle(row)
        }
        Box {
            RoundIconButton(
                icon = Icons.Filled.MoreVert,
                label = stringResource(R.string.devices_more, row.displayName),
                onClick = { menu = true },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.devices_details)) },
                    onClick = {
                        menu = false
                        onOpen()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.devices_rename)) },
                    onClick = {
                        menu = false
                        onRename()
                    },
                )
                if (!row.isThisDevice) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.devices_revoke), color = FigLock.colors.danger) },
                        onClick = {
                            menu = false
                            onRevoke()
                        },
                    )
                }
            }
        }
    }
}

/** One device: its names and fingerprint, with Rename and, for another device, Revoke access. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceSheet(
    row: DeviceRow,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onRevoke: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier =
                Modifier
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = FLSpace.s6, vertical = FLSpace.s2),
            verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
        ) {
            Text(
                row.displayName,
                style = flText(FLText.xl, FLWeight.medium),
                modifier = Modifier.semantics { heading() },
            )
            GroupCard {
                Column(
                    modifier = Modifier.padding(FLSpace.s4),
                    verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
                ) {
                    DetailLine(stringResource(R.string.devices_name), row.displayName)
                    if (row.nickname != null && row.vaultName != null) {
                        DetailLine(stringResource(R.string.devices_name_in_vault), row.vaultName)
                    }
                    DetailLine(stringResource(R.string.devices_fingerprint), row.fingerprint, mono = true)
                }
            }
            if (row.isThisDevice) {
                Text(
                    stringResource(R.string.devices_this_note),
                    style = flText(FLText.base, color = FigLock.colors.textSecondary),
                )
            }
            SecondaryButton(
                stringResource(R.string.devices_rename),
                {
                    onDismiss()
                    onRename()
                },
                icon = Icons.Filled.Edit,
            )
            if (!row.isThisDevice) {
                DangerButton(
                    stringResource(R.string.devices_revoke),
                    {
                        onDismiss()
                        onRevoke()
                    },
                )
            }
            Text(
                stringResource(R.string.devices_rename_note),
                style = flText(FLText.sm, color = FigLock.colors.textTertiary),
            )
        }
    }
}

@Composable
private fun DetailLine(
    label: String,
    value: String,
    mono: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = flText(FLText.sm, color = FigLock.colors.textSecondary))
        Text(
            value,
            style =
                flText(FLText.md).let { if (mono) it.copy(fontFamily = FontFamily.Monospace) else it },
        )
    }
}

@Composable
private fun RenameDialog(
    row: DeviceRow,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf(row.nickname ?: row.displayName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.devices_rename_title)) },
        text = {
            LabeledField(
                label = stringResource(R.string.devices_rename_field),
                value = name,
                onValueChange = { name = it },
                hint = stringResource(R.string.devices_rename_help),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(name) }) { Text(stringResource(R.string.devices_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.form_cancel)) } },
    )
}

/** Asks for the password, and the Secret Key when this phone does not keep it: revoking rewrites the vault's keys. */
@Composable
private fun RevokeDialog(
    devices: DevicesModel,
    row: DeviceRow,
    onDismiss: () -> Unit,
) {
    val password = rememberTextFieldState()
    var secretKey by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val ready =
        password.text.isNotEmpty() && (!devices.needsSecretKey || secretKey.isNotBlank()) && !devices.busy
    AlertDialog(
        onDismissRequest = { if (!devices.busy) onDismiss() },
        title = { Text(stringResource(R.string.devices_revoke_title, row.displayName)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
            ) {
                Text(
                    stringResource(R.string.devices_revoke_explain, row.displayName),
                    style = MaterialTheme.typography.bodyMedium,
                )
                PasswordField(stringResource(R.string.devices_revoke_password), password)
                if (devices.needsSecretKey) {
                    LabeledField(
                        label = stringResource(R.string.devices_revoke_secret_key),
                        value = secretKey,
                        onValueChange = {
                            secretKey = it
                            devices.clearFailure()
                        },
                        mono = true,
                        formatKey = true,
                        keyboardOptions =
                            KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Ascii,
                            ),
                    )
                }
                devices.failure?.let { ErrorText(stringResource(revokeFailureRes(it))) }
                if (devices.busy) BusyRow(stringResource(R.string.devices_revoke_working))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        val done =
                            devices.revoke(
                                row.id,
                                password.text.toString(),
                                secretKey.takeIf { devices.needsSecretKey },
                            )
                        if (done) onDismiss()
                    }
                },
                enabled = ready,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
            ) { Text(stringResource(R.string.devices_revoke)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !devices.busy) { Text(stringResource(R.string.form_cancel)) }
        },
    )
}

private fun revokeFailureRes(failure: RevokeFailure): Int =
    when (failure) {
        RevokeFailure.WrongCredentials -> R.string.devices_revoke_wrong
        RevokeFailure.SecretKeyNeeded -> R.string.problem_secret_key_needed
        RevokeFailure.NotAllowed -> R.string.devices_revoke_not_allowed
        RevokeFailure.Failed -> R.string.devices_revoke_failed
    }
