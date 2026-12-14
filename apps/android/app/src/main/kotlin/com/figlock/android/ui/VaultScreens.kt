package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLRadius
import com.figlock.android.theme.FLSize
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.ItemKind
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

/** The icon of a kind of item, the same ones the iPhone uses. */
fun ItemKind.icon(): ImageVector =
    when (this) {
        ItemKind.Login -> Icons.Filled.Public
        ItemKind.Token -> Icons.Filled.VpnKey
        ItemKind.Note -> Icons.Filled.StickyNote2
        ItemKind.Env -> Icons.Filled.Terminal
        ItemKind.Ssh -> Icons.Filled.Computer
        ItemKind.Document -> Icons.Filled.Description
    }

private val FILTERS =
    listOf(R.string.filter_all, R.string.filter_passwords, R.string.filter_notes, R.string.filter_other)

private fun inFilter(
    index: Int,
    item: VaultItem,
): Boolean =
    when (index) {
        1 -> item.kind == ItemKind.Login
        2 -> item.kind == ItemKind.Note
        3 -> item.kind != ItemKind.Login && item.kind != ItemKind.Note
        else -> true
    }

/** The vault and Settings, the two tabs of the app, as the floating pill at the foot of the screen. */
@Composable
fun TabbedPage(
    model: AppViewModel,
    inSettings: Boolean,
    content: @Composable () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
            Box(modifier = Modifier.fillMaxSize().padding(bottom = TAB_BAR_SPACE)) { content() }
            VaultTabs(model, inSettings, Modifier.align(Alignment.BottomCenter).padding(bottom = FLSpace.s2))
        }
    }
}

private val TAB_BAR_SPACE = 84.dp

@Composable
fun VaultTabs(
    model: AppViewModel,
    inSettings: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = FigLock.colors
    Row(
        modifier =
            modifier
                .clip(CircleShape)
                .background(c.surface)
                .border(1.dp, c.border, CircleShape)
                .padding(FLSpace.s1),
    ) {
        TabItem(
            icon = Icons.Filled.Lock,
            label = stringResource(R.string.tab_vault),
            selected = !inSettings,
            onClick = { model.showSettings(null) },
        )
        TabItem(
            icon = Icons.Filled.Settings,
            label = stringResource(R.string.tab_settings),
            selected = inSettings,
            onClick = { model.showSettings(SettingsPage.Main) },
        )
    }
}

@Composable
private fun TabItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = FigLock.colors
    Column(
        modifier =
            Modifier
                .width(TAB_WIDTH)
                .height(60.dp)
                .clip(CircleShape)
                .background(if (selected) c.bg else androidx.compose.ui.graphics.Color.Transparent)
                .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) c.primary else c.textSecondary,
            modifier = Modifier.size(24.dp),
        )
        Text(label, style = flText(FLText.sm, FLWeight.semibold, if (selected) c.primary else c.textSecondary))
    }
}

private val TAB_WIDTH = 118.dp

@Composable
fun VaultListScreen(model: AppViewModel) {
    val browser = model.browser ?: return
    var generating by remember { mutableStateOf(false) }
    var filter by remember { mutableIntStateOf(0) }
    if (generating) GeneratorSheet(copier = model.copier, onDismiss = { generating = false })
    val rows = browser.visible.filter { inFilter(filter, it) }
    TabbedPage(model, inSettings = false) {
        LazyColumn(modifier = Modifier.fillMaxSize().imePadding()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = FLSpace.s4, vertical = FLSpace.s2),
                    horizontalArrangement = Arrangement.End,
                ) {
                    ToolbarPill(
                        onMore = { /* the menu opens inside */ },
                        model = model,
                        onGenerator = { generating = true },
                    )
                }
            }
            item {
                Column(
                    modifier = Modifier.padding(horizontal = FLSpace.s4).padding(top = FLSpace.s1, bottom = FLSpace.s2),
                    verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(FLSpace.s1)) {
                        Text(
                            stringResource(R.string.vault_heading),
                            style = flText(FLText.xl4, FLWeight.bold),
                            modifier = Modifier.semantics { heading() },
                        )
                        SyncStatusLine(model)
                    }
                    SearchPill(browser.query, model::search)
                }
            }
            item {
                model.saveFailure?.let { Pad { ErrorText(stringResource(failureRes(it))) } }
                if (browser.loadError) Pad { ErrorText(stringResource(R.string.vault_load_error)) }
                if (browser.damaged > 0) {
                    Pad { ErrorText(pluralStringResource(R.plurals.vault_damaged, browser.damaged, browser.damaged)) }
                }
                if (browser.loadFailures.isNotEmpty()) {
                    val count = browser.loadFailures.size
                    Pad { ErrorText(pluralStringResource(R.plurals.vault_load_failures, count, count)) }
                }
            }
            if (browser.loading) {
                item { Pad { BusyRow(stringResource(R.string.vault_loading)) } }
            } else {
                item {
                    FilterRail(
                        chips = FILTERS.mapIndexed { i, res -> stringResource(res) to (i == filter) },
                        onSelect = { filter = it },
                    )
                }
                item {
                    if (rows.isNotEmpty() || browser.query.isNotBlank()) {
                        Text(
                            pluralStringResource(R.plurals.vault_items, rows.size, rows.size),
                            style = flText(FLText.base, color = FigLock.colors.textSecondary),
                            modifier = Modifier.padding(start = FLSpace.s5, top = FLSpace.s4, bottom = FLSpace.s2),
                        )
                    }
                }
                if (rows.isEmpty()) {
                    item { EmptyList(browser.query.trim(), hasItems = browser.visible.isNotEmpty()) }
                } else {
                    itemsIndexed(rows, key = { _, item -> item.id }) { index, item ->
                        val top = if (index == 0) FLRadius.lg else 0.dp
                        val bottom = if (index == rows.lastIndex) FLRadius.lg else 0.dp
                        Column(
                            modifier =
                                Modifier
                                    .padding(horizontal = FLSpace.s4)
                                    .fillMaxWidth()
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = top,
                                            topEnd = top,
                                            bottomStart = bottom,
                                            bottomEnd = bottom,
                                        ),
                                    ).background(FigLock.colors.surface),
                        ) {
                            ItemRow(item) { model.openItem(item.id) }
                            if (index != rows.lastIndex) RowDivider(startIndent = 68.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pad(content: @Composable () -> Unit) {
    Box(modifier = Modifier.padding(horizontal = FLSpace.s4, vertical = FLSpace.s1)) { content() }
}

/** The "..." and "+" of the iPhone's toolbar, in one capsule. "..." opens the menu, "+" the types of item. */
@Composable
private fun ToolbarPill(
    onMore: () -> Unit,
    model: AppViewModel,
    onGenerator: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val c = FigLock.colors
    Row(
        modifier = Modifier.clip(CircleShape).background(c.surface).border(1.dp, c.border, CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            RoundIconButton(Icons.Filled.MoreHoriz, stringResource(R.string.vault_more), { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_generator)) },
                    onClick = {
                        menu = false
                        onGenerator()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.vault_recently_deleted)) },
                    onClick = {
                        menu = false
                        model.showDeleted(true)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.vault_lock)) },
                    onClick = {
                        menu = false
                        model.lock()
                    },
                )
            }
        }
        RoundIconButton(Icons.Filled.Add, stringResource(R.string.vault_add), { model.pickKind(true) })
    }
}

/** The search box under the title: a rounded pill with a magnifier. */
@Composable
private fun SearchPill(
    query: String,
    onChange: (String) -> Unit,
) {
    val c = FigLock.colors
    val hint = stringResource(R.string.vault_search_hint)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = FLSize.touchTarget)
                .clip(RoundedCornerShape(FLRadius.lg))
                .background(c.surface)
                .padding(horizontal = FLSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s2),
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = c.textSecondary)
        Box(modifier = Modifier.weight(1f)) {
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = flText(FLText.md),
                cursorBrush = SolidColor(c.primary),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
            )
            if (query.isEmpty()) Text(hint, style = flText(FLText.md, color = c.textTertiary))
        }
        if (query.isNotEmpty()) {
            RoundIconButton(
                Icons.Filled.Close,
                stringResource(R.string.vault_search_clear),
                { onChange("") },
                tint = c.textTertiary,
            )
        }
    }
}

@Composable
private fun EmptyList(
    query: String,
    hasItems: Boolean,
) {
    val c = FigLock.colors
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = FLSpace.s8, horizontal = FLSpace.s4),
        verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            if (query.isNotEmpty()) Icons.Filled.Search else Icons.Filled.Lock,
            contentDescription = null,
            tint = c.textTertiary,
            modifier = Modifier.size(32.dp),
        )
        if (query.isNotEmpty()) {
            Text(stringResource(R.string.vault_no_match, query), style = flText(FLText.lg, FLWeight.semibold))
        } else if (!hasItems) {
            Text(stringResource(R.string.vault_empty_title), style = flText(FLText.lg, FLWeight.semibold))
            Text(
                stringResource(R.string.vault_empty_body),
                style = flText(FLText.base, color = c.textSecondary),
                textAlign = TextAlign.Center,
            )
        } else {
            Text(stringResource(R.string.vault_empty_filter), style = flText(FLText.lg, FLWeight.semibold))
        }
    }
}

@Composable
fun ItemRow(
    item: VaultItem,
    onClick: () -> Unit,
) {
    val c = FigLock.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = FLSpace.s4, vertical = FLSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
    ) {
        IconTile(item.kind.icon())
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item.title,
                style = flText(FLText.md, FLWeight.semibold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.subtitle,
                style = flText(FLText.base, color = c.textSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.textTertiary)
    }
}

@Composable
fun ItemDetailScreen(
    model: AppViewModel,
    item: VaultItem,
) {
    val reveal = model.reveal ?: return
    val copier = model.copier
    val c = FigLock.colors
    var menu by remember { mutableStateOf(false) }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.systemBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = FLSpace.s4, vertical = FLSpace.s2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(model::closeItem, stringResource(R.string.detail_back))
                Text(
                    item.title,
                    style = flText(FLText.md, FLWeight.semibold),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = FLSpace.s2),
                )
                Box {
                    Box(
                        modifier =
                            Modifier
                                .size(FLSize.touchTarget)
                                .clip(CircleShape)
                                .background(c.surface)
                                .border(1.dp, c.border, CircleShape)
                                .clickable { menu = true }
                                .semantics { contentDescription = "" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.MoreHoriz,
                            contentDescription = stringResource(R.string.detail_actions),
                            tint = c.text,
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.detail_edit)) },
                            leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                            onClick = {
                                menu = false
                                model.startEdit()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.detail_delete), color = c.danger) },
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = c.danger) },
                            onClick = {
                                menu = false
                                model.askDelete(true)
                            },
                        )
                    }
                }
            }
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = FLSpace.s4)
                        .padding(bottom = FLSpace.s6),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s4),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
                    modifier = Modifier.padding(top = FLSpace.s2),
                ) {
                    IconTile(item.kind.icon(), size = 56.dp, corner = FLRadius.md)
                    Column {
                        Text(
                            item.title,
                            style = flText(FLText.xl2, FLWeight.bold),
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(item.kind.displayName, style = flText(FLText.base, color = c.textSecondary))
                    }
                }
                if (item.detailRows.isNotEmpty() || item.textSecretFields.isNotEmpty()) {
                    GroupCard {
                        val total = item.detailRows.size + item.textSecretFields.size
                        item.detailRows.forEachIndexed { index, (label, value) ->
                            DetailRow(label, value, copiedHere = copier.copiedKey == item.id + "row$index") {
                                copier.copy(value, item.id + "row$index")
                            }
                            if (index != total - 1) RowDivider(FLSpace.s4)
                        }
                        item.textSecretFields.forEachIndexed { index, field ->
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
                            if (item.detailRows.size + index != total - 1) RowDivider(FLSpace.s4)
                        }
                    }
                }
                FileRows(item, reveal)
                model.saveFailure?.let { ErrorText(stringResource(failureRes(it))) }
                if (item.tags.isNotEmpty()) {
                    SectionTitleSmall(stringResource(R.string.detail_tags))
                    Text(item.tags.joinToString("  "), style = flText(FLText.md, color = c.textSecondary))
                }
            }
        }
    }
}

@Composable
private fun SectionTitleSmall(text: String) {
    Text(text, style = flText(FLText.xl, FLWeight.semibold), modifier = Modifier.semantics { heading() })
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    copiedHere: Boolean,
    onCopy: () -> Unit,
) {
    val c = FigLock.colors
    val copyLabel = stringResource(R.string.detail_copy_field, label)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = FLSize.touchTarget)
                .clickable(onClick = onCopy)
                .semantics { contentDescription = copyLabel }
                .padding(horizontal = FLSpace.s4, vertical = FLSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = flText(FLText.sm, color = c.textSecondary))
            Text(value, style = flText(FLText.md))
        }
        if (copiedHere) CopiedMark()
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
    val c = FigLock.colors
    val hiddenLabel = stringResource(R.string.detail_secret_hidden, label)
    val copyLabel = stringResource(R.string.detail_copy_field, label)
    val toggleLabel =
        stringResource(if (value == null) R.string.detail_show_secret else R.string.detail_hide_secret, label)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = FLSize.touchTarget).padding(start = FLSpace.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .clickable(onClick = onCopy)
                    .semantics { contentDescription = copyLabel }
                    .padding(vertical = FLSpace.s3),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, style = flText(FLText.sm, color = c.textSecondary))
            Text(
                value ?: HIDDEN_SECRET,
                style = flText(FLText.md).copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.semantics { if (value == null) contentDescription = hiddenLabel },
            )
            if (failed) Text(stringResource(R.string.detail_secret_failed), style = flText(FLText.sm, color = c.danger))
        }
        if (copiedHere) CopiedMark()
        RoundIconButton(
            icon = if (value == null) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
            label = toggleLabel,
            onClick = onToggle,
        )
    }
}

@Composable
private fun CopiedMark() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(
            Icons.Filled.Check,
            contentDescription = null,
            tint = FigLock.colors.success,
            modifier = Modifier.size(16.dp),
        )
        Text(
            stringResource(R.string.detail_copied_short),
            style = flText(FLText.sm, FLWeight.medium, FigLock.colors.success),
        )
    }
}

private const val HIDDEN_SECRET = "••••••••••••"

/** The line under the title: how syncing stands, with the one action it may need. Nothing when there is nothing to say. */
@Composable
private fun SyncStatusLine(model: AppViewModel) {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            model.turnOnDriveSync(result.data)
        }
    val signIn = { model.driveSignInIntentForSync()?.let(launcher::launch) ?: Unit }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val muted = flText(FLText.base, FLWeight.medium, FigLock.colors.textSecondary)
        when {
            !model.syncEnabled -> {
                if (model.driveSignInIntentForSync() != null) {
                    Text(
                        stringResource(
                            R.string.sync_turn_on,
                        ),
                        style =
                            flText(
                                FLText.base,
                                FLWeight.semibold,
                                FigLock.colors.textLink,
                            ),
                        modifier =
                            Modifier
                                .clickable {
                                    signIn()
                                }.padding(vertical = 8.dp),
                    )
                }
            }

            model.syncLine == SyncLine.Syncing -> {
                Text(stringResource(R.string.sync_syncing), style = muted)
            }

            model.syncLine == SyncLine.Synced -> {
                Text(stringResource(R.string.sync_synced), style = muted.copy(color = FigLock.colors.success))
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
                    style = muted.copy(color = FigLock.colors.danger),
                    modifier = Modifier.weight(1f),
                )
                if (action != null && onAction != null) {
                    Text(
                        stringResource(action),
                        style = flText(FLText.base, FLWeight.semibold, FigLock.colors.textLink),
                        modifier = Modifier.clickable { onAction() }.padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}
