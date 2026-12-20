package app.securefiles.ui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.securefiles.R
import app.securefiles.data.DocEntry
import app.securefiles.security.NameValidator

private enum class NameDialogMode { NEW_FOLDER, NEW_FILE, RENAME }

@Composable
fun BrowserScreen(
    vm: FilesViewModel,
    snackbar: SnackbarHostState,
    onOpen: (DocEntry) -> Unit,
    onShare: (DocEntry) -> Unit,
) {
    BackHandler(onBack = vm::navigateUp)

    var fabExpanded by remember { mutableStateOf(false) }
    var nameDialog by remember { mutableStateOf<NameDialogMode?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var riskyOpen by remember { mutableStateOf<DocEntry?>(null) }
    val visible = vm.visibleEntries

    val selecting = vm.selection.isNotEmpty()
    val selected = if (selecting) vm.selectedEntries() else emptyList()
    val single = selected.singleOrNull()
    val paste = vm.pendingPaste

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        if (vm.searching && !selecting) {
                            SearchField(query = vm.query, onChange = vm::updateQuery)
                        } else {
                            Text(
                                style = MaterialTheme.typography.titleLargeEmphasized,
                                text = if (selecting) {
                                    pluralStringResource(R.plurals.selected_count, selected.size, selected.size)
                                } else {
                                    NameValidator.displaySafe(vm.crumbs.lastOrNull()?.name.orEmpty())
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    navigationIcon = {
                        FilledTonalIconButton(
                            onClick = vm::navigateUp,
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                        ) {
                            if (selecting || vm.searching) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                            } else {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                )
                            }
                        }
                    },
                    actions = {
                        when {
                            selecting -> TextButton(onClick = vm::selectAll) {
                                Text(stringResource(R.string.action_select_all))
                            }
                            vm.searching -> Unit
                            else -> {
                                IconButton(onClick = vm::openSearch) {
                                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.action_search))
                                }
                                IconButton(onClick = { sortMenu = true }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.action_more))
                                }
                                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                    SortItem(R.string.sort_name, SortMode.NAME, vm.sortMode) {
                                        vm.sortBy(it)
                                        sortMenu = false
                                    }
                                    SortItem(R.string.sort_date, SortMode.DATE, vm.sortMode) {
                                        vm.sortBy(it)
                                        sortMenu = false
                                    }
                                    SortItem(R.string.sort_size, SortMode.SIZE, vm.sortMode) {
                                        vm.sortBy(it)
                                        sortMenu = false
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_refresh)) },
                                        leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                        onClick = {
                                            sortMenu = false
                                            vm.reload()
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
                if (!selecting && !vm.searching) Breadcrumbs(vm.crumbs, onJump = vm::jumpTo)
            }
        },
        floatingActionButton = {
            when {
                selecting -> Unit
                paste != null -> Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ExtendedFloatingActionButton(
                        onClick = vm::cancelPaste,
                        icon = { Icon(Icons.Filled.Close, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_cancel)) },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                    ExtendedFloatingActionButton(
                        onClick = vm::paste,
                        icon = { Icon(Icons.Filled.Check, contentDescription = null) },
                        text = {
                            Text(
                                pluralStringResource(
                                    if (paste.move) R.plurals.paste_move else R.plurals.paste_copy,
                                    paste.items.size,
                                    paste.items.size,
                                ),
                            )
                        },
                    )
                }
                else -> FloatingActionButtonMenu(
                    expanded = fabExpanded,
                    button = {
                        ToggleFloatingActionButton(
                            checked = fabExpanded,
                            onCheckedChange = { fabExpanded = it },
                        ) {
                            Icon(
                                imageVector = if (fabExpanded) Icons.Filled.Close else Icons.Filled.Add,
                                contentDescription = stringResource(R.string.action_new),
                            )
                        }
                    },
                ) {
                    FloatingActionButtonMenuItem(
                        onClick = {
                            fabExpanded = false
                            nameDialog = NameDialogMode.NEW_FOLDER
                        },
                        icon = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
                        text = { Text(stringResource(R.string.new_folder)) },
                    )
                    FloatingActionButtonMenuItem(
                        onClick = {
                            fabExpanded = false
                            nameDialog = NameDialogMode.NEW_FILE
                        },
                        icon = { Icon(painterResource(R.drawable.ic_file), contentDescription = null) },
                        text = { Text(stringResource(R.string.new_file)) },
                    )
                }
            }
        },
        bottomBar = {
            if (selecting) {
                Box(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    HorizontalFloatingToolbar(
                        expanded = true,
                        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                    ) {
                        IconButton(onClick = { vm.stageSelection(move = false) }) {
                            Icon(painterResource(R.drawable.ic_copy), stringResource(R.string.action_copy))
                        }
                        IconButton(onClick = { vm.stageSelection(move = true) }) {
                            Icon(painterResource(R.drawable.ic_move), stringResource(R.string.action_move))
                        }
                        if (single != null) {
                            IconButton(onClick = { nameDialog = NameDialogMode.RENAME }) {
                                Icon(Icons.Filled.Edit, stringResource(R.string.action_rename))
                            }
                            if (!single.isDirectory && !single.isVirtual) {
                                IconButton(onClick = {
                                    vm.clearSelection()
                                    onShare(single)
                                }) {
                                    Icon(Icons.Filled.Share, stringResource(R.string.action_share))
                                }
                                IconButton(onClick = { vm.computeHash(single) }) {
                                    Icon(Icons.Filled.Info, stringResource(R.string.action_hash))
                                }
                            }
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(
                                Icons.Filled.Delete,
                                stringResource(R.string.action_delete),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                vm.loading -> LoadingIndicator(modifier = Modifier.align(Alignment.Center).size(96.dp))
                vm.loadFailed -> CenterMessage(stringResource(R.string.browser_load_failed))
                vm.entries.isEmpty() -> CenterMessage(stringResource(R.string.browser_empty))
                visible.isEmpty() -> CenterMessage(stringResource(R.string.search_no_results))
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    itemsIndexed(visible, key = { _, entry -> entry.documentId }) { index, entry ->
                        EntryRow(
                            entry = entry,
                            index = index,
                            count = visible.size,
                            selected = entry.documentId in vm.selection,
                            onClick = {
                                when {
                                    selecting -> vm.toggleSelection(entry)
                                    entry.isDirectory -> vm.openDirectory(entry)
                                    // Spoofed names and installable packages need a deliberate second tap.
                                    isRisky(entry) -> riskyOpen = entry
                                    else -> onOpen(entry)
                                }
                            },
                            onLongClick = { vm.toggleSelection(entry) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- dialogs

    when (val mode = nameDialog) {
        null -> Unit
        NameDialogMode.RENAME -> if (single != null) {
            NameDialog(
                title = stringResource(R.string.action_rename),
                initial = single.name,
                onDismiss = { nameDialog = null },
                onConfirm = {
                    nameDialog = null
                    vm.rename(single, it)
                },
            )
        } else {
            nameDialog = null
        }
        else -> NameDialog(
            title = stringResource(if (mode == NameDialogMode.NEW_FOLDER) R.string.new_folder else R.string.new_file),
            initial = "",
            onDismiss = { nameDialog = null },
            onConfirm = {
                nameDialog = null
                vm.create(it, directory = mode == NameDialogMode.NEW_FOLDER)
            },
        )
    }

    if (confirmDelete) {
        DeleteDialog(
            entries = selected,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                vm.deleteSelected()
            },
        )
    }

    riskyOpen?.let { entry ->
        val deceptive = NameValidator.isDeceptive(entry.name)
        AlertDialog(
            onDismissRequest = { riskyOpen = null },
            icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.risky_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(NameValidator.displaySafe(entry.name), style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(if (deceptive) R.string.risky_deceptive_body else R.string.risky_apk_body))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    riskyOpen = null
                    onOpen(entry)
                }) { Text(stringResource(R.string.action_open_anyway), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { riskyOpen = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    vm.busy?.let { BusyDialog(it, onCancel = vm::cancelOperation) }
    vm.hashResult?.let { HashDialog(it, onDismiss = vm::dismissHash) }
}

private const val APK_MIME = "application/vnd.android.package-archive"
private val PACKAGE_EXTENSIONS = setOf("apk", "apks", "apkm", "xapk")

/** Files whose opening can mislead the user or start an installation. */
private fun isRisky(entry: DocEntry): Boolean =
    NameValidator.isDeceptive(entry.name) ||
        entry.mimeType == APK_MIME ||
        entry.name.substringAfterLast('.', "").lowercase() in PACKAGE_EXTENSIONS

@Composable
private fun SortItem(label: Int, mode: SortMode, current: SortMode, onPick: (SortMode) -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = {
            if (mode == current) Icon(Icons.Filled.Check, contentDescription = null)
        },
        onClick = { onPick(mode) },
    )
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.search_hint)) },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        textStyle = MaterialTheme.typography.titleMedium,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
}

@Composable
private fun Breadcrumbs(crumbs: List<Crumb>, onJump: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        crumbs.forEachIndexed { index, crumb ->
            AssistChip(
                onClick = { onJump(index) },
                label = { Text(NameValidator.displaySafe(crumb.name), maxLines = 1) },
                enabled = index != crumbs.lastIndex,
            )
        }
    }
}

@Composable
private fun CenterMessage(text: String) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ShapeBadge(shape = MaterialShapes.Clover8Leaf.toShape(), container = colors.secondaryContainer, size = 128.dp) {
            Icon(
                painterResource(R.drawable.ic_folder),
                contentDescription = null,
                tint = colors.onSecondaryContainer,
                modifier = Modifier.size(48.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(text = text, style = MaterialTheme.typography.titleMediumEmphasized, color = colors.onSurfaceVariant)
    }
}

/** One row of the segmented file list. Shape and colour of the badge encode the kind of entry. */
@Composable
private fun EntryRow(
    entry: DocEntry,
    index: Int,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val deceptive = NameValidator.isDeceptive(entry.name)
    val meta = remember(entry) {
        buildString {
            if (!entry.isDirectory && entry.size >= 0) {
                append(Formatter.formatShortFileSize(context, entry.size))
            }
            if (entry.lastModified > 0) {
                if (isNotEmpty()) append(" · ")
                append(
                    DateUtils.formatDateTime(
                        context,
                        entry.lastModified,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
                    ),
                )
            }
        }
    }

    val mime = entry.mimeType
    val badgeShape = when {
        selected -> MaterialShapes.Sunny.toShape()
        entry.isDirectory -> MaterialShapes.Cookie9Sided.toShape()
        mime.startsWith("image/") -> MaterialShapes.Flower.toShape()
        mime.startsWith("video/") -> MaterialShapes.Slanted.toShape()
        mime.startsWith("audio/") -> MaterialShapes.Clover4Leaf.toShape()
        mime.startsWith("text/") || mime == "application/pdf" -> MaterialShapes.Arch.toShape()
        else -> MaterialShapes.Square.toShape()
    }
    val badgeColor = when {
        selected -> colors.primary
        entry.isDirectory -> colors.primaryContainer
        mime.startsWith("image/") || mime.startsWith("video/") -> colors.tertiaryContainer
        mime.startsWith("audio/") -> colors.secondaryContainer
        else -> colors.surfaceContainerHighest
    }
    val iconTint = when {
        selected -> colors.onPrimary
        entry.isDirectory -> colors.onPrimaryContainer
        mime.startsWith("image/") || mime.startsWith("video/") -> colors.onTertiaryContainer
        mime.startsWith("audio/") -> colors.onSecondaryContainer
        else -> colors.onSurfaceVariant
    }
    val rowColor by animateColorAsState(
        targetValue = if (selected) colors.secondaryContainer else colors.surfaceContainer,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "rowColor",
    )
    val shape = segmentShape(index, count, selected)

    Surface(
        shape = shape,
        color = rowColor,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShapeBadge(shape = badgeShape, container = badgeColor) {
                when {
                    selected -> Icon(Icons.Filled.Check, contentDescription = null, tint = iconTint)
                    entry.isDirectory -> Icon(painterResource(R.drawable.ic_folder), null, tint = iconTint)
                    else -> Icon(painterResource(R.drawable.ic_file), null, tint = iconTint)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = NameValidator.displaySafe(entry.name),
                    style = if (entry.isDirectory) {
                        MaterialTheme.typography.titleMediumEmphasized
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when {
                    // Never let a spoofed name pass silently.
                    deceptive -> Text(
                        stringResource(R.string.entry_deceptive),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                    )
                    meta.isNotEmpty() -> Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (deceptive) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.error)
            }
        }
    }
}
