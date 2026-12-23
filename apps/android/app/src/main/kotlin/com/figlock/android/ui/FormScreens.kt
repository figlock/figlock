package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLSize
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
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
    FormGroup {
        FormSectionTitle(stringResource(R.string.form_files))
        draft.files.forEach { file ->
            key(file.id) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(file.name, style = flText(FLText.md))
                        Text(
                            stringResource(
                                if (file.data ==
                                    null
                                ) {
                                    R.string.form_file_stored
                                } else {
                                    R.string.form_file_new
                                },
                            ),
                            style = flText(FLText.sm, color = FigLock.colors.textSecondary),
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
        LinkButton(stringResource(R.string.form_attach_file)) { picker.launch(arrayOf("*/*")) }
    }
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
    val cancelLabel = stringResource(R.string.form_cancel)
    // The generator opens over the form, so what is typed stays; its value comes back as `fill` for that field.
    var generatingFor by rememberSaveable { mutableStateOf<String?>(null) }
    var fill by remember { mutableStateOf<Pair<String, String>?>(null) }
    if (model.confirmingDiscard) {
        AlertDialog(
            onDismissRequest = model::keepEditing,
            title = { Text(stringResource(R.string.form_discard_title)) },
            text = { Text(stringResource(R.string.form_discard_body)) },
            confirmButton = {
                TextButton(onClick = model::cancelEdit) {
                    Text(stringResource(R.string.form_discard_confirm), color = FigLock.colors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = model::keepEditing) { Text(stringResource(R.string.form_discard_keep)) }
            },
        )
    }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            Column(modifier = Modifier.systemBarsPadding().imePadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = FLSpace.s1),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = model::requestCancelEdit,
                        enabled = !model.saving,
                        modifier = Modifier.semantics { contentDescription = cancelLabel },
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, tint = FigLock.colors.text)
                    }
                    Text(
                        title,
                        style = flText(FLText.xl, FLWeight.medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = FLSpace.s2).semantics { heading() },
                    )
                    TextButton(
                        onClick = model::save,
                        enabled = draft.problem == null && !model.saving,
                        colors =
                            ButtonDefaults.textButtonColors(
                                contentColor = FigLock.colors.textLink,
                                disabledContentColor = FigLock.colors.textTertiary,
                            ),
                    ) {
                        Text(
                            stringResource(R.string.form_save),
                            style = flText(FLText.md, FLWeight.semibold, Color.Unspecified),
                        )
                    }
                }
                // Next to Save, not at the end of the form: a refused save must be seen without scrolling.
                model.saveFailure?.let {
                    Box(
                        Modifier.padding(horizontal = FLSpace.s4),
                    ) { ErrorText(stringResource(failureRes(it))) }
                }
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(FLSpace.s4),
                    verticalArrangement = Arrangement.spacedBy(FLSpace.s4),
                ) {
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
                                onGenerate = if (spec.offersGenerator) ({ generatingFor = spec.name }) else null,
                                fill = fill?.takeIf { it.first == spec.name }?.second,
                                onFilled = { fill = null },
                                onChange = { v -> model.changeDraft { it.withValue(spec.name, v) } },
                                supporting =
                                    when {
                                        removing -> stringResource(R.string.form_will_remove)
                                        stored -> stringResource(R.string.form_unchanged)
                                        else -> null
                                    },
                            )
                            if (stored) {
                                LinkButton(
                                    text =
                                        stringResource(
                                            if (removing) R.string.form_keep_secret else R.string.form_remove_secret,
                                        ),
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
                                )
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
                            onRemove = { id ->
                                model.changeDraft { d -> d.copy(urls = d.urls.filterNot { it.id == id }) }
                            },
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
                            onRemove = { id ->
                                model.changeDraft { d -> d.copy(env = d.env.filterNot { it.id == id }) }
                            },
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
                        onRemove = { id ->
                            model.changeDraft { d -> d.copy(custom = d.custom.filterNot { it.id == id }) }
                        },
                    )
                    TextInput(stringResource(R.string.form_notes), draft.notes, { v ->
                        model.changeDraft {
                            it.copy(notes = v)
                        }
                    }, multiline = true)
                    TagsField(draft, model::changeDraft)
                    draft.problem
                        ?.takeIf {
                            shouldShowProblem(
                                draft,
                                it,
                            )
                        }?.let { ErrorText(stringResource(problemRes(it))) }
                    if (model.saving) BusyRow(stringResource(R.string.form_saving))
                }
            }
            if (generatingFor != null) {
                GeneratorScreen(
                    copier = model.copier,
                    onUse = { value -> fill = generatingFor?.let { it to value } },
                    onDismiss = { generatingFor = null },
                )
            }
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
    modifier: Modifier = Modifier,
    multiline: Boolean = false,
    placeholder: String = "",
    supporting: String? = null,
    enabled: Boolean = true,
    mono: Boolean = false,
) {
    LabeledField(
        label = label,
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        hint = supporting,
        placeholder = placeholder.ifEmpty { null },
        singleLine = !multiline,
        enabled = enabled,
        mono = mono,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
    )
}

/**
 * A secret the person types. The field keeps its text in a secure text field with its own Show and Hide; a password
 * field also has a generator button in the field ([onGenerate], which opens the generator screen) and says how strong
 * what is in it is. A value the generator made arrives as [fill].
 */
@Composable
private fun SecretInput(
    label: String,
    onChange: (String) -> Unit,
    supporting: String?,
    onGenerate: (() -> Unit)? = null,
    fill: String? = null,
    onFilled: () -> Unit = {},
) {
    val state = rememberTextFieldState()
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect(onChange) }
    LaunchedEffect(fill) {
        if (fill != null) {
            state.setTextAndPlaceCursorAtEnd(fill)
            onFilled()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(FLSpace.s1)) {
        PasswordField(
            label,
            state,
            supporting = supporting,
            extraAction =
                onGenerate?.let { open ->
                    {
                        RoundIconButton(
                            icon = Icons.Filled.AutoFixHigh,
                            label = stringResource(R.string.generator_open),
                            onClick = open,
                            tint = FigLock.colors.textSecondary,
                        )
                    }
                },
        )
        if (onGenerate != null) {
            val text = state.text.toString()
            val rating = remember(text) { GeneratorSettings.rating(text) }
            if (rating != null) {
                Box(Modifier.padding(horizontal = FLSpace.s4)) { StrengthLabel(rating) }
            }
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
    FormGroup {
        FormSectionTitle(heading)
        entries.forEach { entry ->
            key(entry.id) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(FLSpace.s2),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextInput(label, entry.value, { onEdit(entry.id, it) }, modifier = Modifier.weight(1f))
                    LinkButton(stringResource(R.string.form_remove_secret)) { onRemove(entry.id) }
                }
            }
        }
        LinkButton(addLabel, onAdd)
    }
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
    FormGroup {
        FormSectionTitle(heading)
        entries.forEach { entry ->
            key(entry.id) {
                Column(verticalArrangement = Arrangement.spacedBy(FLSpace.s3), modifier = Modifier.fillMaxWidth()) {
                    TextInput(
                        nameLabel,
                        entry.name,
                        { onName(entry.id, it) },
                        enabled = nameEditable(entry),
                        mono = true,
                    )
                    SecretInput(
                        label = valueLabel,
                        onChange = { onValue(entry.id, it) },
                        supporting = if (entry.isNew) null else stringResource(R.string.form_unchanged),
                    )
                    LinkButton(stringResource(R.string.form_remove_secret)) { onRemove(entry.id) }
                }
            }
        }
        LinkButton(addLabel, onAdd)
    }
}

/** What to add: a sheet with one row per kind the phone can make, as the iPhone's "New secret" menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KindPicker(model: AppViewModel) {
    ModalBottomSheet(
        onDismissRequest = { model.pickKind(false) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier =
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = FLSpace.s4)
                    .padding(bottom = FLSpace.s6),
        ) {
            Text(
                stringResource(R.string.kind_picker_title),
                style = flText(FLText.xl, FLWeight.medium),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            bottom = FLSpace.s3,
                            start = FLSpace.s1,
                        ).semantics { heading() },
            )
            // The three types most people use, with a quiet "More" row at the end; once it is open, the developer
            // types sit in a second card below, as on the iPhone.
            var expanded by rememberSaveable { mutableStateOf(false) }
            GroupCard {
                COMMON_KINDS.forEach { kind ->
                    KindRow(kind) { model.startNew(kind) }
                    RowDivider(FLSpace.s4 + 44.dp + FLSpace.s3)
                }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .semantics { stateDescription = if (expanded) "expanded" else "collapsed" }
                            .clickable { expanded = !expanded }
                            .padding(horizontal = FLSpace.s4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
                ) {
                    Box(modifier = Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = FigLock.colors.textSecondary,
                            modifier = Modifier.rotate(if (expanded) 90f else 0f),
                        )
                    }
                    Text(
                        stringResource(R.string.kind_picker_more),
                        style = flText(FLText.md, FLWeight.medium, FigLock.colors.textSecondary),
                    )
                }
            }
            if (expanded) {
                Text(
                    stringResource(R.string.kind_picker_developer),
                    style = flText(FLText.base, FLWeight.medium, FigLock.colors.textTertiary),
                    modifier =
                        Modifier
                            .padding(top = FLSpace.s4, bottom = FLSpace.s2, start = FLSpace.s3)
                            .semantics { heading() },
                )
                GroupCard {
                    DEVELOPER_KINDS.forEachIndexed { index, kind ->
                        KindRow(kind) { model.startNew(kind) }
                        if (index != DEVELOPER_KINDS.lastIndex) RowDivider(FLSpace.s4 + 44.dp + FLSpace.s3)
                    }
                }
            }
        }
    }
}

@Composable
private fun KindRow(
    kind: ItemKind,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = FLSpace.s4, vertical = FLSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
    ) {
        IconTile(kind.icon(), size = 44.dp)
        Column {
            Text(stringResource(kind.menuTitleRes()), style = flText(FLText.md))
            Text(
                stringResource(kind.descriptionRes()),
                style = flText(FLText.base, color = FigLock.colors.textSecondary),
            )
        }
    }
}

private fun ItemKind.menuTitleRes(): Int =
    when (this) {
        ItemKind.Login -> R.string.kind_login_title
        ItemKind.Note -> R.string.kind_note_title
        ItemKind.Document -> R.string.kind_document_title
        ItemKind.Token -> R.string.kind_token_title
        ItemKind.Env -> R.string.kind_env_title
        ItemKind.Ssh -> R.string.kind_ssh_title
    }

private fun ItemKind.descriptionRes(): Int =
    when (this) {
        ItemKind.Login -> R.string.kind_login_description
        ItemKind.Note -> R.string.kind_note_description
        ItemKind.Document -> R.string.kind_document_description
        ItemKind.Token -> R.string.kind_token_description
        ItemKind.Env -> R.string.kind_env_description
        ItemKind.Ssh -> R.string.kind_ssh_description
    }

private val COMMON_KINDS = listOf(ItemKind.Login, ItemKind.Note, ItemKind.Document)
private val DEVELOPER_KINDS = listOf(ItemKind.Token, ItemKind.Env, ItemKind.Ssh)

@Composable
fun DeleteDialog(model: AppViewModel) {
    AlertDialog(
        onDismissRequest = { model.askDelete(false) },
        icon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = FigLock.colors.primary) },
        title = { Text(stringResource(R.string.delete_title)) },
        text = { Text(stringResource(R.string.delete_body)) },
        containerColor = FigLock.colors.surface,
        confirmButton = {
            TextButton(onClick = model::confirmDelete) {
                Text(stringResource(R.string.detail_delete), color = FigLock.colors.danger)
            }
        },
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
    val c = FigLock.colors
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.systemBarsPadding()) {
            SmallTopBar(
                stringResource(R.string.deleted_title),
                { model.showDeleted(false) },
                stringResource(R.string.deleted_back),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = FLSpace.s4)
                        .padding(bottom = FLSpace.s6),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
            ) {
                if (browser.deleted.isEmpty()) {
                    Text(
                        stringResource(R.string.deleted_empty),
                        style = flText(FLText.md, color = c.textSecondary),
                        modifier = Modifier.padding(horizontal = FLSpace.s1),
                    )
                }
                model.saveFailure?.let { ErrorText(stringResource(failureRes(it))) }
                if (browser.deleted.isNotEmpty()) {
                    GroupCard {
                        browser.deleted.forEachIndexed { index, item ->
                            key(item.id) {
                                Row(
                                    modifier =
                                        Modifier.fillMaxWidth().padding(
                                            start = FLSpace.s4,
                                            end = FLSpace.s2,
                                            top = FLSpace.s2,
                                            bottom = FLSpace.s2,
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
                                ) {
                                    IconTile(item.kind.icon())
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, style = flText(FLText.md, FLWeight.semibold))
                                        Text(item.subtitle, style = flText(FLText.base, color = c.textSecondary))
                                    }
                                    LinkText(stringResource(R.string.deleted_restore)) { model.restore(item.id) }
                                }
                            }
                            if (index != browser.deleted.lastIndex) RowDivider(68.dp)
                        }
                    }
                }
            }
        }
    }
}

/** A heading, its fields and the action that adds one, kept close together as one block of the form. */
@Composable
private fun FormGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FLSpace.s2), content = content)
}

/** A heading above a group of fields in a form. */
@Composable
private fun FormSectionTitle(text: String) {
    Text(
        text,
        style = flText(FLText.lg, FLWeight.semibold),
        modifier = Modifier.padding(top = FLSpace.s2).semantics { heading() },
    )
}

/** A link coloured action on its own line (add, remove, attach). */
@Composable
private fun LinkButton(
    text: String,
    onClick: () -> Unit,
) {
    Text(
        text,
        style = flText(FLText.md, FLWeight.semibold, FigLock.colors.textLink),
        modifier =
            Modifier
                .heightIn(min = FLSize.touchTarget)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = FLSpace.s3, horizontal = FLSpace.s1),
    )
}

/** A link coloured word in a bar: Cancel, Save, Restore. */
@Composable
fun LinkText(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .heightIn(min = FLSize.touchTarget)
                .alpha(if (enabled) 1f else 0.4f)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = FLSpace.s3),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = flText(FLText.md, FLWeight.semibold, FigLock.colors.textLink))
    }
}
