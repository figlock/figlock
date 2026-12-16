package com.figlock.android.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Support
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.figlock.android.BuildConfig
import com.figlock.android.R
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.Appearance
import com.figlock.android.vault.AutoLock
import com.figlock.android.vault.ExportMessage
import com.figlock.android.vault.ExportModel
import com.figlock.android.vault.ExportSelection
import com.figlock.android.vault.ImportModel
import com.figlock.android.vault.ImportOutcome
import com.figlock.android.vault.ImportSource
import com.figlock.android.vault.VaultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.ImportFailure

/** The questions over Settings: Appearance, Auto-lock and Remove this vault. */
@Composable
internal fun SettingsDialogs(model: AppViewModel) {
    when (model.settingsDialog) {
        SettingsDialog.Appearance -> {
            RadioDialog(
                title = stringResource(R.string.appearance_title),
                options = Appearance.entries,
                selected = model.appearance,
                label = { appearanceLabel(it) },
                onPick = model::chooseAppearance,
                onDismiss = { model.showDialog(null) },
            )
        }

        SettingsDialog.AutoLock -> {
            RadioDialog(
                title = stringResource(R.string.autolock_title),
                options = AutoLock.entries,
                selected = model.autoLock,
                label = { autoLockLabel(it) },
                onPick = model::chooseAutoLock,
                onDismiss = { model.showDialog(null) },
            )
        }

        SettingsDialog.RemoveVault -> {
            AlertDialog(
                onDismissRequest = { model.showDialog(null) },
                icon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = FigLock.colors.danger) },
                title = { Text(stringResource(R.string.remove_title)) },
                text = { Text(stringResource(R.string.remove_message), style = MaterialTheme.typography.bodyMedium) },
                confirmButton = {
                    TextButton(onClick = model::removeVault) {
                        Text(stringResource(R.string.remove_confirm), color = FigLock.colors.danger)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { model.showDialog(null) }) { Text(stringResource(R.string.form_cancel)) }
                },
            )
        }

        null -> {}
    }
}

@Composable
internal fun appearanceLabel(appearance: Appearance): String =
    stringResource(
        when (appearance) {
            Appearance.System -> R.string.appearance_system
            Appearance.Light -> R.string.appearance_light
            Appearance.Dark -> R.string.appearance_dark
        },
    )

@Composable
internal fun autoLockLabel(autoLock: AutoLock): String =
    stringResource(
        when (autoLock) {
            AutoLock.Immediately -> R.string.autolock_immediately
            AutoLock.OneMinute -> R.string.autolock_1m
            AutoLock.FiveMinutes -> R.string.autolock_5m
            AutoLock.FifteenMinutes -> R.string.autolock_15m
        },
    )

/** A Material 3 dialog with one radio per option; the choice is applied with OK. */
@Composable
private fun <T> RadioDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    var picked by remember { mutableStateOf(selected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
                options.forEach { option ->
                    val text = label(option)
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(selected = option == picked, role = Role.RadioButton) { picked = option },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FLSpace.s2),
                    ) {
                        RadioButton(selected = option == picked, onClick = null)
                        Text(text, style = flText(FLText.md))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(picked) }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.form_cancel)) } },
    )
}

/** A row with a switch at its end instead of a chevron. */
@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    onToggle: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
) {
    val c = FigLock.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .toggleable(value = checked, role = Role.Switch, onValueChange = { onToggle() })
                .padding(horizontal = FLSpace.s4, vertical = FLSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
    ) {
        IconTile(icon, size = 40.dp, corner = com.figlock.android.theme.FLRadius.sm, glyph = 22.dp)
        Text(title, style = flText(FLText.md), modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = c.primary, checkedThumbColor = c.textOnPrimary),
        )
    }
}

/** The AutoFill row: its switch shows whether FigLock is the phone's autofill service and opens the phone's setting. */
@Composable
internal fun rememberAutofillOn(model: AppViewModel): Boolean {
    val context = LocalContext.current
    return remember(model.resumes) {
        context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true
    }
}

/** The AutoFill row, shown only while FigLock is not the phone's autofill service: it opens the phone's setting. */
@Composable
internal fun AutofillRow(model: AppViewModel) {
    val context = LocalContext.current
    val on = rememberAutofillOn(model)
    SwitchRow(
        title = stringResource(R.string.autofill_row),
        checked = on,
        icon = Icons.Filled.Password,
        onToggle = {
            model.systemScreenOpening()
            val intent =
                Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, "package:${context.packageName}".toUri())
            try {
                context.startActivity(intent)
            } catch (_: android.content.ActivityNotFoundException) {
                model.systemScreenClosed()
            }
        },
    )
}

// -- Import -------------------------------------------------------------------------------------------------------

@Composable
internal fun ImportPage(model: AppViewModel) {
    val importer = model.importer
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            model.systemScreenClosed()
            if (uri != null && importer != null) {
                scope.launch {
                    val bytes =
                        withContext(Dispatchers.IO) { readPickedBytes(context.contentResolver, uri, IMPORT_LIMIT + 1) }
                    importer.prepare(bytes)
                }
            }
        }
    SettingsSubPage(model, stringResource(R.string.import_title)) {
        if (importer == null) return@SettingsSubPage
        val preview = importer.preview
        if (preview == null) {
            ChooseSource(importer) {
                importer.startPicking()
                model.systemScreenOpening()
                picker.launch(arrayOf("*/*"))
            }
        } else {
            val total = (preview.logins + preview.notes + preview.tokens).toInt()
            SectionHeader(pluralStringResource(R.plurals.import_found, total, total))
            GroupCard {
                Column(
                    modifier = Modifier.padding(FLSpace.s4),
                    verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
                ) {
                    Text(
                        stringResource(
                            R.string.import_counts,
                            preview.logins.toInt(),
                            preview.notes.toInt(),
                            preview.tokens.toInt(),
                        ),
                        style = flText(FLText.md),
                    )
                    if (preview.skipped > 0u) {
                        Text(
                            stringResource(R.string.import_skipped, preview.skipped.toInt()),
                            style = flText(FLText.base, color = FigLock.colors.textSecondary),
                        )
                    }
                    if (preview.tokensDetected > 0u) {
                        Text(
                            stringResource(R.string.import_tokens_detected),
                            style = flText(FLText.base, color = FigLock.colors.textSecondary),
                        )
                    }
                }
            }
            Footnote(stringResource(R.string.import_nothing_yet))
            GroupCard(modifier = Modifier.padding(top = FLSpace.s2)) {
                preview.titles.forEachIndexed { index, title ->
                    if (index > 0) RowDivider()
                    Text(
                        title.ifEmpty { stringResource(R.string.import_untitled) },
                        style = flText(FLText.md),
                        maxLines = 1,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = FLSpace.s4, vertical = FLSpace.s3),
                    )
                }
                if (preview.more > 0u) {
                    RowDivider()
                    Text(
                        stringResource(R.string.import_and_more, preview.more.toInt()),
                        style = flText(FLText.md, color = FigLock.colors.textSecondary),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = FLSpace.s4, vertical = FLSpace.s3),
                    )
                }
            }
            Column(
                modifier = Modifier.padding(top = FLSpace.s6),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
            ) {
                PrimaryButton(
                    if (importer.working) {
                        stringResource(R.string.import_importing)
                    } else {
                        pluralStringResource(R.plurals.import_confirm, total, total)
                    },
                    { scope.launch { importer.confirm() } },
                    enabled = !importer.working,
                )
                SecondaryButton(stringResource(R.string.form_cancel), importer::cancel, enabled = !importer.working)
            }
        }
        importer.outcome?.let { outcome ->
            Notice(
                importOutcomeText(outcome),
                isError = outcome !is ImportOutcome.Imported,
                modifier = Modifier.padding(top = FLSpace.s4),
            )
            if (outcome is ImportOutcome.Imported) {
                Notice(
                    stringResource(R.string.import_plain_text_warning),
                    isError = false,
                    modifier = Modifier.padding(top = FLSpace.s2),
                )
            }
        }
    }
}

private const val IMPORT_LIMIT = 16 * 1024 * 1024

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChooseSource(
    importer: ImportModel,
    onChoose: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    SectionHeader(stringResource(R.string.import_source))
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { if (!importer.working) open = it }) {
        OutlinedTextField(
            value = sourceTitle(importer.source),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(stringResource(R.string.import_where)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            colors = fieldColors(),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ImportSource.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(sourceTitle(option)) },
                    onClick = {
                        importer.chooseSource(option)
                        open = false
                    },
                )
            }
        }
    }
    Footnote(sourceHelp(importer.source))
    Column(modifier = Modifier.padding(top = FLSpace.s4)) {
        PrimaryButton(
            stringResource(if (importer.working) R.string.import_reading else R.string.import_choose_file),
            onChoose,
            enabled = !importer.working,
            icon = Icons.Filled.Description,
        )
    }
}

@Composable
private fun sourceTitle(source: ImportSource): String =
    stringResource(
        when (source) {
            ImportSource.Chrome -> R.string.import_source_chrome
            ImportSource.Apple -> R.string.import_source_apple
            ImportSource.Notes -> R.string.import_source_notes
        },
    )

@Composable
private fun sourceHelp(source: ImportSource): String =
    stringResource(
        when (source) {
            ImportSource.Chrome -> R.string.import_help_chrome
            ImportSource.Apple -> R.string.import_help_apple
            ImportSource.Notes -> R.string.import_help_notes
        },
    )

@Composable
private fun importOutcomeText(outcome: ImportOutcome): String =
    when (outcome) {
        is ImportOutcome.Imported -> {
            pluralStringResource(R.plurals.import_done, outcome.count, outcome.count)
        }

        is ImportOutcome.Stopped -> {
            stringResource(R.string.import_stopped, outcome.added)
        }

        ImportOutcome.NotWritten -> {
            stringResource(R.string.import_not_written)
        }

        ImportOutcome.Unreadable -> {
            stringResource(R.string.import_unreadable)
        }

        ImportOutcome.Failed -> {
            stringResource(R.string.import_failed)
        }

        is ImportOutcome.Refused -> {
            stringResource(
                when (outcome.failure) {
                    is ImportFailure.WrongFormat -> R.string.import_wrong_format
                    is ImportFailure.TooLarge -> R.string.import_too_large
                    is ImportFailure.NotUtf8 -> R.string.import_not_utf8
                    is ImportFailure.Malformed -> R.string.import_malformed
                    is ImportFailure.TooManyRecords -> R.string.import_too_many
                    is ImportFailure.Empty -> R.string.import_empty
                    is ImportFailure.UnknownSource -> R.string.import_unknown_source
                },
            )
        }
    }

// -- Export -------------------------------------------------------------------------------------------------------

@Composable
internal fun ExportPage(model: AppViewModel) {
    val exporter = model.exporter
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saver =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            model.systemScreenClosed()
            if (uri != null && exporter != null) {
                scope.launch {
                    val bytes = exporter.render()
                    val ok =
                        bytes != null &&
                            withContext(Dispatchers.IO) { writePicked(context.contentResolver, uri, bytes) }
                    bytes?.fill(0)
                    exporter.written(ok)
                }
            }
        }
    val fileName = stringResource(R.string.export_file_name)
    val askSaveLocation = {
        model.systemScreenOpening()
        saver.launch(fileName)
    }
    val confirm =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            model.systemScreenClosed()
            if (result.resultCode ==
                Activity.RESULT_OK
            ) {
                askSaveLocation()
            } else {
                exporter?.say(ExportMessage.NotConfirmed)
            }
        }
    val checkTitle = stringResource(R.string.export_confirm_title)
    val checkText = stringResource(R.string.export_confirm_text)
    val startExport = {
        if (exporter != null) {
            exporter.say(null)
            if (!exporter.includeSecrets) {
                askSaveLocation()
            } else {
                val intent =
                    context
                        .getSystemService(KeyguardManager::class.java)
                        ?.createConfirmDeviceCredentialIntent(checkTitle, checkText)
                if (intent == null) {
                    exporter.say(ExportMessage.NoScreenLock)
                } else {
                    model.systemScreenOpening()
                    confirm.launch(intent)
                }
            }
        }
    }
    if (exporter == null) return
    if (exporter.choosing) {
        ExportChooser(model, exporter)
    } else {
        SettingsSubPage(model, stringResource(R.string.export_title)) {
            GroupCard {
                SettingsRow(
                    title = stringResource(R.string.export_items),
                    value =
                        pluralStringResource(
                            R.plurals.export_chosen,
                            exporter.selection.count,
                            exporter.selection.count,
                        ),
                    icon = Icons.Filled.VerifiedUser,
                    onClick = exporter::changeItems,
                )
            }
            SectionHeader(stringResource(R.string.export_include))
            GroupCard {
                ToggleRow(
                    stringResource(R.string.export_include_deleted),
                    exporter.includeDeleted,
                    exporter::chooseDeleted,
                )
                RowDivider()
                ToggleRow(
                    stringResource(R.string.export_include_secrets),
                    exporter.includeSecrets,
                    exporter::chooseSecrets,
                )
            }
            Footnote(
                stringResource(
                    if (exporter.includeSecrets) R.string.export_secrets_warning else R.string.export_no_secrets_note,
                ),
            )
            Column(modifier = Modifier.padding(top = FLSpace.s4)) {
                PrimaryButton(
                    stringResource(if (exporter.working) R.string.export_exporting else R.string.export_action),
                    startExport,
                    enabled = !exporter.working && exporter.selection.count > 0,
                )
            }
            exporter.message?.let { message ->
                Notice(
                    stringResource(
                        when (message) {
                            ExportMessage.NotConfirmed -> R.string.export_not_confirmed
                            ExportMessage.NoScreenLock -> R.string.export_no_screen_lock
                            ExportMessage.Failed -> R.string.export_failed
                            ExportMessage.Saved -> R.string.export_saved
                            ExportMessage.SavedWithSecrets -> R.string.export_saved_secrets
                        },
                    ),
                    isError = message != ExportMessage.Saved && message != ExportMessage.SavedWithSecrets,
                    modifier = Modifier.padding(top = FLSpace.s4),
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .padding(horizontal = FLSpace.s4, vertical = FLSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
    ) {
        Text(title, style = flText(FLText.md), modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Step one of the export: search, the items grouped by their first letter with a checkbox each, and Select all. */
@Composable
private fun ExportChooser(
    model: AppViewModel,
    exporter: ExportModel,
) {
    val shown = exporter.visible
    val groups = ExportSelection.grouped(shown)
    SettingsSubPage(
        model,
        stringResource(R.string.export_title),
        actions = {
            TextButton(onClick = exporter::continueToOptions, enabled = exporter.selection.count > 0) {
                Text(stringResource(R.string.action_continue))
            }
        },
        fab =
            if (shown.isEmpty()) {
                null
            } else {
                {
                    ExtendedFloatingActionButton(
                        onClick = exporter::toggleAll,
                        icon = { Icon(Icons.Filled.Check, contentDescription = null) },
                        text = {
                            Text(
                                stringResource(
                                    if (exporter.selection.isAll(
                                            shown,
                                        )
                                    ) {
                                        R.string.export_select_none
                                    } else {
                                        R.string.export_select_all
                                    },
                                ),
                            )
                        },
                        containerColor = FigLock.colors.primarySubtle,
                        contentColor = FigLock.colors.text,
                    )
                }
            },
    ) {
        LabeledField(
            label = stringResource(R.string.vault_search_hint),
            value = exporter.query,
            onValueChange = exporter::search,
        )
        Text(
            pluralStringResource(R.plurals.export_choose_count, exporter.selection.count, exporter.selection.count),
            style = flText(FLText.base, color = FigLock.colors.textSecondary),
            modifier = Modifier.padding(vertical = FLSpace.s2),
        )
        if (shown.isEmpty()) Footnote(stringResource(R.string.export_none))
        groups.forEach { (letter, items) ->
            SectionHeader(letter)
            GroupCard {
                items.forEachIndexed { index, item ->
                    if (index > 0) RowDivider()
                    ExportItemRow(item, item.id in exporter.selection.ids) { exporter.toggle(item.id) }
                }
            }
        }
    }
}

@Composable
private fun ExportItemRow(
    item: VaultItem,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val pick = stringResource(R.string.export_select_item, item.title)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
                .semantics { contentDescription = pick }
                .padding(horizontal = FLSpace.s3, vertical = FLSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(modifier = Modifier.weight(1f)) {
            Text(item.title, style = flText(FLText.md), maxLines = 1)
            if (item.subtitle.isNotEmpty()) {
                Text(item.subtitle, style = flText(FLText.base, color = FigLock.colors.textSecondary), maxLines = 1)
            }
        }
    }
}

// -- About --------------------------------------------------------------------------------------------------------

private data class AboutLink(
    val title: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val path: String,
)

private val ABOUT_LINKS =
    listOf(
        AboutLink(R.string.about_protects, Icons.Filled.VerifiedUser, "faq"),
        AboutLink(R.string.about_privacy, Icons.Filled.Description, "privacy"),
        AboutLink(R.string.about_terms, Icons.Filled.Article, "terms"),
        AboutLink(R.string.about_support, Icons.Filled.Support, "support"),
    )

@Composable
internal fun AboutPage(model: AppViewModel) {
    val uri = LocalUriHandler.current
    SettingsSubPage(model, stringResource(R.string.about_title)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = FLSpace.s8),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
        ) {
            FigLockLogo(72.dp)
            Spacer(Modifier.size(FLSpace.s2))
            Text(stringResource(R.string.unlock_brand), style = flText(FLText.xl2, FLWeight.bold))
            Text(
                stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                style = flText(FLText.base, color = FigLock.colors.textSecondary).copy(fontFamily = FontFamily.Default),
            )
        }
        SectionHeader(stringResource(R.string.about_learn_more))
        GroupCard {
            ABOUT_LINKS.forEachIndexed { index, link ->
                if (index > 0) RowDivider(SETTINGS_INDENT)
                SettingsRow(
                    title = stringResource(link.title),
                    value = null,
                    icon = link.icon,
                    onClick = { uri.openUri("https://figlock.com/${link.path}/") },
                )
            }
        }
    }
}
