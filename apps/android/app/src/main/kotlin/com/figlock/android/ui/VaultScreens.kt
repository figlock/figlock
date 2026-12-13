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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.SyncProblem
import com.figlock.android.vault.VaultItem

/** The unlocked vault: the list, or one item's detail. */
@Composable
fun HomeScreen(model: AppViewModel) {
    val selected = model.selectedId?.let { id -> model.browser?.item(id) }
    val draft = model.draft
    when {
        draft != null -> ItemFormScreen(model, draft)
        model.settingsPage != null -> SettingsScreen(model)
        model.showingDeleted -> DeletedScreen(model)
        selected != null -> ItemDetailScreen(model, selected)
        else -> VaultListScreen(model)
    }
    if (model.pickingKind) KindPicker(model)
    if (model.confirmingDelete) DeleteDialog(model)
}

@Composable
fun VaultListScreen(model: AppViewModel) {
    val browser = model.browser ?: return
    var generating by remember { mutableStateOf(false) }
    if (generating) GeneratorSheet(copier = model.copier, onDismiss = { generating = false })
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.systemBarsPadding().imePadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.vault_title), style = MaterialTheme.typography.headlineMedium)
                Row {
                    TextButton(onClick = { generating = true }) { Text(stringResource(R.string.generator_title)) }
                    TextButton(onClick = model::lock) { Text(stringResource(R.string.vault_lock)) }
                }
            }
            SyncStatus(model)
            OutlinedTextField(
                value = browser.query,
                onValueChange = model::search,
                label = { Text(stringResource(R.string.vault_search)) },
                singleLine = true,
                trailingIcon =
                    if (browser.query.isNotEmpty()) {
                        {
                            TextButton(
                                onClick = { model.search("") },
                            ) { Text(stringResource(R.string.vault_search_clear)) }
                        }
                    } else {
                        null
                    },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = { model.pickKind(true) }) { Text(stringResource(R.string.vault_add)) }
                TextButton(
                    onClick = { model.showDeleted(true) },
                ) { Text(stringResource(R.string.vault_recently_deleted)) }
            }
            model.saveFailure?.let { ErrorText(stringResource(failureRes(it))) }
            if (browser.loadError) ErrorText(stringResource(R.string.vault_load_error))
            if (browser.damaged > 0) {
                ErrorText(pluralStringResource(R.plurals.vault_damaged, browser.damaged, browser.damaged))
            }
            if (browser.loadFailures.isNotEmpty()) {
                val count = browser.loadFailures.size
                ErrorText(pluralStringResource(R.plurals.vault_load_failures, count, count))
            }
            when {
                browser.loading -> {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp)) {
                        BusyRow(stringResource(R.string.vault_loading))
                    }
                }

                browser.visible.isEmpty() -> {
                    EmptyList(browser.query.trim())
                }

                else -> {
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        items(browser.visible, key = { it.id }) { item ->
                            ItemRow(item) { model.openItem(item.id) }
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 80.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                }
            }
            VaultTabs(model, inSettings = false)
        }
    }
}

@Composable
private fun ColumnScope.EmptyList(query: String) {
    Column(
        modifier = Modifier.weight(1f).fillMaxWidth().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (query.isEmpty()) {
            Text(stringResource(R.string.vault_empty_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.vault_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(stringResource(R.string.vault_no_match, query), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
fun ItemRow(
    item: VaultItem,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                item.title.first().uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                item.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ItemDetailScreen(
    model: AppViewModel,
    item: VaultItem,
) {
    val reveal = model.reveal ?: return
    val copier = model.copier
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        ) {
            TextButton(onClick = model::closeItem, modifier = Modifier.padding(start = 8.dp)) {
                Text(stringResource(R.string.detail_back))
            }
            Column(modifier = Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, style = MaterialTheme.typography.headlineMedium)
                Text(
                    item.kind.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item.detailRows.forEachIndexed { index, (label, value) ->
                DetailRow(label, value, mono = false, copiedHere = copier.copiedKey == item.id + "row$index") {
                    copier.copy(value, item.id + "row$index")
                }
            }
            item.textSecretFields.forEach { field ->
                val label = item.labelForSecret(field)
                val shown = reveal.valueOf(field)
                SecretRow(
                    label = label,
                    value = shown,
                    failed = field in reveal.failed,
                    copiedHere = copier.copiedKey == item.id + field,
                    onToggle = { if (shown == null) reveal.show(field) else reveal.hide(field) },
                    onCopy = { reveal.valueForCopy(field)?.let { copier.copy(it, item.id + field) } },
                )
            }
            FileRows(item, reveal)
            model.saveFailure?.let { ErrorText(stringResource(failureRes(it))) }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = model::startEdit) { Text(stringResource(R.string.detail_edit)) }
                TextButton(onClick = { model.askDelete(true) }) { Text(stringResource(R.string.detail_delete)) }
            }
            if (item.tags.isNotEmpty()) {
                Text(
                    stringResource(R.string.detail_tags),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                )
                Text(item.tags.joinToString("  "), modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    mono: Boolean,
    copiedHere: Boolean,
    onCopy: () -> Unit,
) {
    val copyLabel = stringResource(R.string.detail_copy_field, label)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    value,
                    style = MaterialTheme.typography.bodyLarge,
                    fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                )
            }
            TextButton(onClick = onCopy, modifier = Modifier.semantics { contentDescription = copyLabel }) {
                Text(stringResource(R.string.detail_copy))
            }
        }
        if (copiedHere) CopiedNote()
    }
}

@Composable
private fun SecretRow(
    label: String,
    value: String?,
    failed: Boolean,
    copiedHere: Boolean,
    onToggle: () -> Unit,
    onCopy: () -> Unit,
) {
    val hiddenLabel = stringResource(R.string.detail_secret_hidden, label)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value ?: HIDDEN_SECRET,
            style = MaterialTheme.typography.bodyLarge,
            fontFamily = FontFamily.Monospace,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                    .padding(12.dp)
                    .semantics { if (value == null) contentDescription = hiddenLabel },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val toggleLabel =
                stringResource(if (value == null) R.string.detail_show_secret else R.string.detail_hide_secret, label)
            TextButton(onClick = onToggle, modifier = Modifier.semantics { contentDescription = toggleLabel }) {
                Text(stringResource(if (value == null) R.string.action_show else R.string.action_hide))
            }
            val copyLabel = stringResource(R.string.detail_copy_field, label)
            TextButton(onClick = onCopy, modifier = Modifier.semantics { contentDescription = copyLabel }) {
                Text(stringResource(R.string.detail_copy))
            }
        }
        if (failed) ErrorText(stringResource(R.string.detail_secret_failed))
        if (copiedHere) CopiedNote()
    }
}

@Composable
private fun CopiedNote() {
    Text(
        stringResource(R.string.detail_copied),
        style = MaterialTheme.typography.bodySmall,
        color = FigLock.colors.success,
    )
}

private const val HIDDEN_SECRET = "••••••••••••"

/** The line under the title: how syncing stands, with the one action it may need. Nothing when there is nothing to say. */
@Composable
private fun SyncStatus(model: AppViewModel) {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            model.turnOnDriveSync(result.data)
        }
    val signIn = { model.driveSignInIntentForSync()?.let(launcher::launch) ?: Unit }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val muted = MaterialTheme.typography.bodySmall
        when {
            !model.syncEnabled -> {
                if (model.driveSignInIntentForSync() != null) {
                    TextButton(onClick = { signIn() }) { Text(stringResource(R.string.sync_turn_on)) }
                }
            }

            model.syncLine == SyncLine.Syncing -> {
                Text(stringResource(R.string.sync_syncing), style = muted)
            }

            model.syncLine == SyncLine.Synced -> {
                Text(stringResource(R.string.sync_synced), style = muted, color = FigLock.colors.success)
            }

            model.syncLine == SyncLine.Offline -> {
                Text(stringResource(R.string.sync_offline), style = muted)
            }

            model.syncLine == SyncLine.Attention -> {
                val (text, action, onAction) =
                    when (model.syncProblem) {
                        SyncProblem.SignIn -> {
                            Triple(R.string.sync_sign_in_again, R.string.sync_sign_in_action, signIn)
                        }

                        SyncProblem.RemoteLost -> {
                            Triple(
                                R.string.sync_remote_lost,
                                R.string.sync_upload_again,
                            ) { model.requestSync(true) }
                        }

                        SyncProblem.ForeignVault -> {
                            Triple(R.string.sync_foreign, null, null)
                        }

                        SyncProblem.Damaged -> {
                            Triple(R.string.sync_damaged, null, null)
                        }

                        else -> {
                            Triple(R.string.sync_failed, null, null)
                        }
                    }
                Text(
                    stringResource(text),
                    style = muted,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                if (action != null &&
                    onAction != null
                ) {
                    TextButton(onClick = { onAction() }) { Text(stringResource(action)) }
                }
            }
        }
    }
}
