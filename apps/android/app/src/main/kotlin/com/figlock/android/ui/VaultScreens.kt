package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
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

        // An item opened from Password health shows over Settings; closing it returns to that page.
        selected != null && model.settingsPage != null -> ItemDetailScreen(model, selected)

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

/** The expanded large app bar: the 64 dp bar row plus one title line, so the heading sits close under the bar. */
private val LARGE_BAR_EXPANDED = 112.dp

/**
 * The vault and Settings, the two destinations of the app: a Material 3 large top app bar that collapses on scroll,
 * the bottom navigation bar, and an optional extended FAB.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabbedPage(
    model: AppViewModel,
    inSettings: Boolean,
    title: String,
    actions: @Composable RowScope.() -> Unit = {},
    fab: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val c = FigLock.colors
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(
                        title,
                        style = flText(FLText.xl3, FLWeight.bold),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                actions = actions,
                scrollBehavior = scroll,
                expandedHeight = LARGE_BAR_EXPANDED,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = c.bg,
                        scrolledContainerColor = c.bg,
                        titleContentColor = c.text,
                        actionIconContentColor = c.text,
                    ),
            )
        },
        bottomBar = { VaultTabs(model, inSettings) },
        floatingActionButton = { fab?.invoke() },
    ) { inner ->
        Box(modifier = Modifier.fillMaxSize().padding(inner)) { content() }
    }
}

@Composable
fun VaultTabs(
    model: AppViewModel,
    inSettings: Boolean,
) {
    val c = FigLock.colors
    val colors =
        NavigationBarItemDefaults.colors(
            selectedIconColor = c.primary,
            selectedTextColor = c.text,
            unselectedIconColor = c.textSecondary,
            unselectedTextColor = c.textSecondary,
            indicatorColor = c.primarySubtle,
        )
    NavigationBar(containerColor = c.bg, tonalElevation = 0.dp) {
        NavigationBarItem(
            selected = !inSettings,
            onClick = { model.showSettings(null) },
            icon = { Icon(if (inSettings) Icons.Outlined.Lock else Icons.Filled.Lock, contentDescription = null) },
            label = {
                Text(
                    stringResource(R.string.tab_vault),
                    style = flText(FLText.sm, FLWeight.medium, Color.Unspecified),
                )
            },
            colors = colors,
        )
        NavigationBarItem(
            selected = inSettings,
            onClick = { model.showSettings(SettingsPage.Main) },
            icon = {
                Icon(
                    if (inSettings) Icons.Filled.Settings else Icons.Outlined.Settings,
                    contentDescription = null,
                )
            },
            label = {
                Text(
                    stringResource(R.string.tab_settings),
                    style = flText(FLText.sm, FLWeight.medium, Color.Unspecified),
                )
            },
            colors = colors,
        )
    }
}

@Composable
fun VaultListScreen(model: AppViewModel) {
    // The generator opens as a full screen over the list, which keeps its search and scroll position.
    var generating by rememberSaveable { mutableStateOf(false) }
    Box {
        VaultList(model, onGenerator = { generating = true })
        if (generating) GeneratorScreen(copier = model.copier, onDismiss = { generating = false })
    }
}

@Composable
private fun VaultList(
    model: AppViewModel,
    onGenerator: () -> Unit,
) {
    val browser = model.browser ?: return
    var filter by remember { mutableIntStateOf(0) }
    val rows = browser.visible.filter { inFilter(filter, it) }
    val vaultIsEmpty = !browser.loading && browser.visible.isEmpty() && browser.query.isBlank()
    TabbedPage(
        model,
        inSettings = false,
        title = stringResource(R.string.vault_heading),
        actions = { VaultOverflow(model, onGenerator = onGenerator) },
        fab =
            if (!vaultIsEmpty) {
                {
                    ExtendedFloatingActionButton(
                        onClick = { model.pickKind(true) },
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        text = {
                            Text(
                                stringResource(R.string.vault_add),
                                style = flText(FLText.md, FLWeight.semibold, Color.Unspecified),
                            )
                        },
                        containerColor = FigLock.colors.primary,
                        contentColor = FigLock.colors.textOnPrimary,
                    )
                }
            } else {
                null
            },
    ) {
        LazyColumn(modifier = Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = FAB_SPACE)) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = FLSpace.s4).padding(bottom = FLSpace.s2),
                    verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
                ) {
                    SyncStatusLine(model)
                    if (!vaultIsEmpty) SearchPill(browser.query, model::search)
                }
            }
            item {
                browser.removedAtMs?.let { at ->
                    val day =
                        android.text.format.DateFormat
                            .getMediumDateFormat(LocalContext.current)
                            .format(at)
                    Pad { Notice(stringResource(R.string.vault_removed_banner, day), isError = true) }
                }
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
                if (!vaultIsEmpty) {
                    item {
                        FilterRail(
                            chips = FILTERS.mapIndexed { i, res -> stringResource(res) to (i == filter) },
                            onSelect = { filter = it },
                        )
                    }
                }
                item {
                    if (rows.isNotEmpty() || browser.query.isNotBlank()) {
                        Text(
                            pluralStringResource(R.plurals.vault_items, rows.size, rows.size),
                            style = flText(FLText.base, color = FigLock.colors.textSecondary),
                            modifier = Modifier.padding(start = FLSpace.s4, top = FLSpace.s2, bottom = FLSpace.s2),
                        )
                    }
                }
                if (rows.isEmpty()) {
                    item {
                        EmptyList(
                            browser.query.trim(),
                            hasItems = browser.visible.isNotEmpty(),
                            onAdd = { model.pickKind(true) },
                        )
                    }
                } else {
                    item {
                        GroupCard(modifier = Modifier.padding(horizontal = FLSpace.s4)) {
                            rows.forEachIndexed { index, item ->
                                val copyField = item.copyableSecretField
                                SwipeActionRow(
                                    actionLabel =
                                        copyField?.let {
                                            stringResource(
                                                R.string.detail_copy_field,
                                                item.labelForSecret(it).lowercase(),
                                            )
                                        },
                                    onAction = { model.copyListSecret(item) },
                                ) {
                                    ItemRow(item) { model.openItem(item.id) }
                                }
                                if (index != rows.lastIndex) RowDivider(startIndent = 68.dp)
                            }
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

private val FAB_SPACE = 96.dp

/** The top app bar's overflow menu: only the password generator and Recently deleted, icons at the start. */
@Composable
private fun VaultOverflow(
    model: AppViewModel,
    onGenerator: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        RoundIconButton(
            Icons.Filled.MoreVert,
            stringResource(R.string.vault_more),
            { menu = true },
            tint = FigLock.colors.text,
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_generator)) },
                leadingIcon = { Icon(Icons.Filled.AutoFixHigh, contentDescription = null) },
                onClick = {
                    menu = false
                    onGenerator()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.vault_recently_deleted)) },
                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                onClick = {
                    menu = false
                    model.showDeleted(true)
                },
            )
        }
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
                .clip(CircleShape)
                .background(c.surface)
                .border(1.dp, c.border, CircleShape)
                .padding(horizontal = FLSpace.s4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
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
    onAdd: () -> Unit,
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
            Spacer(Modifier.height(FLSpace.s2))
            PrimaryButton(stringResource(R.string.vault_add), onAdd, icon = Icons.Filled.Add, fillWidth = false)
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
                style = flText(FLText.md),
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
                modifier = Modifier.fillMaxWidth().padding(start = FLSpace.s1, end = FLSpace.s1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(model::closeItem, stringResource(R.string.detail_back))
                Text(
                    item.title,
                    style = flText(FLText.xl, FLWeight.medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = FLSpace.s2).semantics { heading() },
                )
                Box {
                    RoundIconButton(
                        Icons.Filled.MoreVert,
                        stringResource(R.string.detail_actions),
                        { menu = true },
                        tint = c.text,
                    )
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
                Spacer(Modifier.height(FLSpace.s1))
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
                    TagChips(item.tags)
                }
            }
        }
    }
}

@Composable
private fun SectionTitleSmall(text: String) {
    SectionTitle(text)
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
                .heightIn(min = 72.dp)
                .padding(start = FLSpace.s4, end = FLSpace.s1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(vertical = FLSpace.s3),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, style = flText(FLText.sm, color = c.textSecondary))
            Text(value, style = flText(FLText.md))
        }
        if (copiedHere) CopiedMark()
        RoundIconButton(Icons.Filled.ContentCopy, copyLabel, onCopy, tint = c.textSecondary)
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = FLSpace.s4, end = FLSpace.s1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(vertical = FLSpace.s3),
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
        RoundIconButton(Icons.Filled.ContentCopy, copyLabel, onCopy, tint = c.textSecondary)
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
    val signIn = {
        model.driveSignInIntentForSync()?.let {
            // Google's sign-in is another app's screen: leaving for it must not lock the vault and lose the result.
            model.systemScreenOpening()
            launcher.launch(it)
        } ?: Unit
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val muted = flText(FLText.base, FLWeight.medium, FigLock.colors.textSecondary)
        when {
            model.syncVerifying -> {
                Text(stringResource(R.string.sync_checking), style = muted)
            }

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
