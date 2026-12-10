package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.vault.AttachFailure
import com.figlock.android.vault.ClipboardCopier
import com.figlock.android.vault.DraftEntry
import com.figlock.android.vault.DraftProblem
import com.figlock.android.vault.EditFailure
import com.figlock.android.vault.GeneratorSettings
import com.figlock.android.vault.ItemDraft
import com.figlock.android.vault.ItemKind

/** The files of a document: the stored ones and the ones just picked, each removable, and a button to attach more. */
@Composable
private fun FilesSection(
    model: AppViewModel,
    draft: ItemDraft,
) {
    val resolver = LocalContext.current.contentResolver
    val current by rememberUpdatedState(draft)
    var failure by remember { mutableStateOf<AttachFailure?>(null) }
    var unreadable by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val file = readPicked(resolver, uri, current.newFileId())
            unreadable = file == null
            if (file == null) return@rememberLauncherForActivityResult
            failure = current.attach(file).second
            model.changeDraft { it.attach(file).first }
        }
    Text(stringResource(R.string.form_files), style = MaterialTheme.typography.titleSmall)
    draft.files.forEach { file ->
        key(file.id) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(file.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(if (file.data == null) R.string.form_file_stored else R.string.form_file_new),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        failure = null
                        unreadable = false
                        model.changeDraft { d -> d.copy(files = d.files.filterNot { it.id == file.id }) }
                    },
                ) { Text(stringResource(R.string.form_remove_secret)) }
            }
        }
    }
    if (unreadable) ErrorText(stringResource(R.string.form_file_unreadable))
    when (failure) {
        AttachFailure.TooMany -> {
            ErrorText(pluralStringResource(R.plurals.form_file_too_many, ItemDraft.MAX_FILES, ItemDraft.MAX_FILES))
        }

        AttachFailure.TooLarge -> {
            ErrorText(stringResource(R.string.form_file_too_large, ItemDraft.MAX_FILE_BYTES / 1024))
        }

        null -> {}
    }
    TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.form_attach_file)) }
}

/** Add or edit one item. */
@Composable
fun ItemFormScreen(
    model: AppViewModel,
    draft: ItemDraft,
) {
    val title =
        stringResource(
            if (draft.isNew) R.string.form_title_new else R.string.form_title_edit,
            draft.kind.displayName,
        )
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier =
                Modifier
                    .systemBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            TextInput(
                stringResource(R.string.form_name),
                draft.title,
                { v -> model.changeDraft { it.copy(title = v) } },
            )
            for (spec in draft.specs) {
                if (spec.isSecret) {
                    val stored = draft.hasStoredSecret(spec.name)
                    val removing = spec.name in draft.removedSecrets
                    SecretInput(
                        label = spec.label,
                        generatorCopier = if (spec.offersGenerator) model.copier else null,
                        onChange = { v -> model.changeDraft { it.withValue(spec.name, v) } },
                        supporting =
                            when {
                                removing -> stringResource(R.string.form_will_remove)
                                stored -> stringResource(R.string.form_unchanged)
                                else -> null
                            },
                    )
                    if (stored) {
                        TextButton(
                            onClick = {
                                model.changeDraft {
                                    it.copy(
                                        removedSecrets =
                                            if (removing) {
                                                it.removedSecrets - spec.name
                                            } else {
                                                it.removedSecrets +
                                                    spec.name
                                            },
                                    )
                                }
                            },
                        ) {
                            Text(
                                stringResource(
                                    if (removing) R.string.form_keep_secret else R.string.form_remove_secret,
                                ),
                            )
                        }
                    }
                } else {
                    TextInput(
                        spec.label,
                        draft.values[spec.name].orEmpty(),
                        { v -> model.changeDraft { it.withValue(spec.name, v) } },
                        multiline = spec.isMultiline,
                        placeholder = spec.placeholder,
                    )
                }
            }
            if (draft.usesWebsites) {
                EntryList(
                    heading = stringResource(R.string.form_websites),
                    entries = draft.urls,
                    label = stringResource(R.string.form_website),
                    addLabel = stringResource(R.string.form_add_website),
                    onAdd = { model.changeDraft { it.addUrl() } },
                    onEdit = {
                        id,
                        v,
                        ->
                        model.changeDraft { d -> d.copy(urls = d.urls.edit(id) { it.copy(value = v) }) }
                    },
                    onRemove = { id -> model.changeDraft { d -> d.copy(urls = d.urls.filterNot { it.id == id }) } },
                )
            }
            if (draft.usesFiles) FilesSection(model, draft)
            if (draft.usesAllowedHosts) {
                EntryList(
                    heading = stringResource(R.string.form_allowed_hosts),
                    entries = draft.allowedHosts,
                    label = stringResource(R.string.form_host),
                    addLabel = stringResource(R.string.form_add_allowed_host),
                    onAdd = { model.changeDraft { it.addAllowedHost() } },
                    onEdit = {
                        id,
                        v,
                        ->
                        model.changeDraft { d ->
                            d.copy(allowedHosts = d.allowedHosts.edit(id) { it.copy(value = v) })
                        }
                    },
                    onRemove = { id ->
                        model.changeDraft { d ->
                            d.copy(
                                allowedHosts =
                                    d.allowedHosts.filterNot {
                                        it.id ==
                                            id
                                    },
                            )
                        }
                    },
                )
            }
            if (draft.usesEnv) {
                SecretEntryList(
                    heading = stringResource(R.string.form_variables),
                    entries = draft.env,
                    nameLabel = stringResource(R.string.form_variable_name),
                    valueLabel = stringResource(R.string.form_variable_value),
                    addLabel = stringResource(R.string.form_add_variable),
                    nameEditable = { it.isNew },
                    onAdd = { model.changeDraft { it.addEnv() } },
                    onName = {
                        id,
                        v,
                        ->
                        model.changeDraft { d ->
                            d.copy(env = d.env.edit(id) { it.copy(name = v.uppercase()) })
                        }
                    },
                    onValue = {
                        id,
                        v,
                        ->
                        model.changeDraft { d -> d.copy(env = d.env.edit(id) { it.copy(value = v) }) }
                    },
                    onRemove = { id -> model.changeDraft { d -> d.copy(env = d.env.filterNot { it.id == id }) } },
                )
            }
            SecretEntryList(
                heading = stringResource(R.string.form_custom_fields),
                entries = draft.custom,
                nameLabel = stringResource(R.string.form_custom_name),
                valueLabel = stringResource(R.string.form_custom_value),
                addLabel = stringResource(R.string.form_add_custom),
                nameEditable = { true },
                onAdd = { model.changeDraft { it.addCustom() } },
                onName = {
                    id,
                    v,
                    ->
                    model.changeDraft { d -> d.copy(custom = d.custom.edit(id) { it.copy(name = v) }) }
                },
                onValue = {
                    id,
                    v,
                    ->
                    model.changeDraft { d -> d.copy(custom = d.custom.edit(id) { it.copy(value = v) }) }
                },
                onRemove = { id -> model.changeDraft { d -> d.copy(custom = d.custom.filterNot { it.id == id }) } },
            )
            TextInput(stringResource(R.string.form_notes), draft.notes, { v ->
                model.changeDraft {
                    it.copy(notes = v)
                }
            }, multiline = true)
            TextInput(
                stringResource(R.string.form_tags),
                draft.tagsText,
                { v -> model.changeDraft { it.copy(tagsText = v) } },
                supporting = stringResource(R.string.form_tags_help),
            )
            draft.problem?.takeIf { shouldShowProblem(draft, it) }?.let { ErrorText(stringResource(problemRes(it))) }
            model.saveFailure?.let { ErrorText(stringResource(failureRes(it))) }
            if (model.saving) BusyRow(stringResource(R.string.form_saving))
            PrimaryButton(
                stringResource(R.string.form_save),
                model::save,
                enabled =
                    draft.problem == null && !model.saving,
            )
            SecondaryButton(stringResource(R.string.form_cancel), model::cancelEdit, enabled = !model.saving)
        }
    }
}

/** A blank name is only a problem once the person has typed something else, so an untouched form is not red. */
private fun shouldShowProblem(
    draft: ItemDraft,
    problem: DraftProblem,
): Boolean = problem != DraftProblem.NeedsTitle || draft.title.isNotEmpty()

private fun problemRes(problem: DraftProblem): Int =
    when (problem) {
        DraftProblem.NeedsTitle -> R.string.draft_needs_title
        DraftProblem.BadTag -> R.string.draft_bad_tag
        DraftProblem.BadVariableName -> R.string.draft_bad_variable
        DraftProblem.DuplicateVariable -> R.string.draft_duplicate_variable
        DraftProblem.NeedsVariableValue -> R.string.draft_needs_value
        DraftProblem.NeedsCustomName -> R.string.draft_needs_custom_name
        DraftProblem.TooManyFiles -> R.string.draft_too_many_files
    }

internal fun failureRes(failure: EditFailure): Int =
    when (failure) {
        EditFailure.Rejected -> R.string.failure_rejected
        EditFailure.Storage -> R.string.failure_storage
        EditFailure.Missing -> R.string.failure_missing
        EditFailure.Removed -> R.string.failure_removed
    }

private fun List<DraftEntry>.edit(
    id: String,
    change: (DraftEntry) -> DraftEntry,
): List<DraftEntry> = map { if (it.id == id) change(it) else it }

@Composable
private fun TextInput(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    multiline: Boolean = false,
    placeholder: String = "",
    supporting: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = if (placeholder.isEmpty()) null else ({ Text(placeholder) }),
        supportingText = supporting?.let { { Text(it) } },
        singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * A secret the person types. The field keeps its text in a secure text field with its own Show and Hide, and a
 * password field also offers the generator and says how strong what is in it is.
 */
@Composable
private fun SecretInput(
    label: String,
    onChange: (String) -> Unit,
    supporting: String?,
    generatorCopier: ClipboardCopier? = null,
) {
    val state = rememberTextFieldState()
    var generating by remember { mutableStateOf(false) }
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect(onChange) }
    PasswordField(label, state, supporting = supporting)
    if (generatorCopier != null) {
        val text = state.text.toString()
        val rating = remember(text) { GeneratorSettings.rating(text) }
        if (rating != null) StrengthLabel(rating)
        TextButton(onClick = { generating = true }) { Text(stringResource(R.string.generator_open)) }
        if (generating) {
            GeneratorSheet(
                copier = generatorCopier,
                onUse = { value -> state.setTextAndPlaceCursorAtEnd(value) },
                onDismiss = { generating = false },
            )
        }
    }
}

@Composable
private fun EntryList(
    heading: String,
    entries: List<DraftEntry>,
    label: String,
    addLabel: String,
    onAdd: () -> Unit,
    onEdit: (String, String) -> Unit,
    onRemove: (String) -> Unit,
) {
    Text(heading, style = MaterialTheme.typography.titleSmall)
    entries.forEach { entry ->
        key(entry.id) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = entry.value,
                    onValueChange = { onEdit(entry.id, it) },
                    label = { Text(label) },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            autoCorrectEnabled = false,
                            capitalization = KeyboardCapitalization.None,
                        ),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onRemove(entry.id) }) { Text(stringResource(R.string.form_remove_secret)) }
            }
        }
    }
    TextButton(onClick = onAdd) { Text(addLabel) }
}

@Composable
private fun SecretEntryList(
    heading: String,
    entries: List<DraftEntry>,
    nameLabel: String,
    valueLabel: String,
    addLabel: String,
    nameEditable: (DraftEntry) -> Boolean,
    onAdd: () -> Unit,
    onName: (String, String) -> Unit,
    onValue: (String, String) -> Unit,
    onRemove: (String) -> Unit,
) {
    Text(heading, style = MaterialTheme.typography.titleSmall)
    entries.forEach { entry ->
        key(entry.id) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = entry.name,
                    onValueChange = { onName(entry.id, it) },
                    label = { Text(nameLabel) },
                    singleLine = true,
                    enabled = nameEditable(entry),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions =
                        KeyboardOptions(
                            autoCorrectEnabled = false,
                            capitalization = KeyboardCapitalization.None,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
                SecretInput(
                    label = valueLabel,
                    onChange = { onValue(entry.id, it) },
                    supporting = if (entry.isNew) null else stringResource(R.string.form_unchanged),
                )
                TextButton(onClick = { onRemove(entry.id) }) { Text(stringResource(R.string.form_remove_secret)) }
            }
        }
    }
    TextButton(onClick = onAdd) { Text(addLabel) }
}

/** What to add: one row per kind the phone can make. Documents come with file support. */
@Composable
fun KindPicker(model: AppViewModel) {
    AlertDialog(
        onDismissRequest = { model.pickKind(false) },
        title = { Text(stringResource(R.string.kind_picker_title)) },
        text = {
            Column {
                ADDABLE_KINDS.forEach { kind ->
                    TextButton(
                        onClick = { model.startNew(kind) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(kind.displayName, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = { model.pickKind(false) },
            ) { Text(stringResource(R.string.form_cancel)) }
        },
    )
}

private val ADDABLE_KINDS =
    listOf(ItemKind.Login, ItemKind.Token, ItemKind.Note, ItemKind.Env, ItemKind.Ssh, ItemKind.Document)

@Composable
fun DeleteDialog(model: AppViewModel) {
    AlertDialog(
        onDismissRequest = { model.askDelete(false) },
        title = { Text(stringResource(R.string.delete_title)) },
        text = { Text(stringResource(R.string.delete_body)) },
        confirmButton = { TextButton(onClick = model::confirmDelete) { Text(stringResource(R.string.detail_delete)) } },
        dismissButton = {
            TextButton(
                onClick = { model.askDelete(false) },
            ) { Text(stringResource(R.string.form_cancel)) }
        },
    )
}

/** Deleted items, newest first, each with Restore. */
@Composable
fun DeletedScreen(model: AppViewModel) {
    val browser = model.browser ?: return
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            TextButton(onClick = { model.showDeleted(false) }, modifier = Modifier.padding(start = 8.dp)) {
                Text(stringResource(R.string.deleted_back))
            }
            Text(
                stringResource(R.string.deleted_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            if (browser.deleted.isEmpty()) {
                Text(
                    stringResource(R.string.deleted_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            model.saveFailure?.let {
                Column(
                    Modifier.padding(horizontal = 24.dp),
                ) { ErrorText(stringResource(failureRes(it))) }
            }
            browser.deleted.forEach { item ->
                key(item.id) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                item.subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { model.restore(item.id) },
                        ) { Text(stringResource(R.string.deleted_restore)) }
                    }
                }
            }
        }
    }
}
