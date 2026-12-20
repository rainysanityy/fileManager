package app.securefiles.ui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
                        Text(
                            text = if (selecting) {
                                pluralStringResource(R.plurals.selected_count, selected.size, selected.size)
                            } else {
                                NameValidator.displaySafe(vm.crumbs.lastOrNull()?.name.orEmpty())
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = vm::navigateUp) {
                            if (selecting) {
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
                        if (!selecting) {
                            IconButton(onClick = vm::reload) {
                                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh))
                            }
                        }
                    },
                )
                if (!selecting) Breadcrumbs(vm.crumbs, onJump = vm::jumpTo)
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
                    HorizontalFloatingToolbar(expanded = true) {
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
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                vm.loading -> LoadingIndicator(modifier = Modifier.align(Alignment.Center).size(64.dp))
                vm.loadFailed -> CenterMessage(stringResource(R.string.browser_load_failed))
                vm.entries.isEmpty() -> CenterMessage(stringResource(R.string.browser_empty))
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(vm.entries, key = { it.documentId }) { entry ->
                        EntryRow(
                            entry = entry,
                            selected = entry.documentId in vm.selection,
                            onClick = {
                                when {
                                    selecting -> vm.toggleSelection(entry)
                                    entry.isDirectory -> vm.openDirectory(entry)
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

    vm.busy?.let { BusyDialog(it, onCancel = vm::cancelOperation) }
    vm.hashResult?.let { HashDialog(it, onDismiss = vm::dismissHash) }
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
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EntryRow(
    entry: DocEntry,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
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
    val colors = MaterialTheme.colorScheme
    val badgeShape = if (entry.isDirectory) MaterialShapes.Cookie9Sided.toShape() else RoundedCornerShape(14.dp)

    ListItem(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = ListItemDefaults.colors(
            containerColor = if (selected) colors.secondaryContainer else Color.Transparent,
        ),
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(badgeShape)
                    .background(
                        when {
                            selected -> colors.primary
                            entry.isDirectory -> colors.tertiaryContainer
                            else -> colors.surfaceContainerHigh
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    selected -> Icon(Icons.Filled.Check, contentDescription = null, tint = colors.onPrimary)
                    entry.isDirectory -> Icon(
                        painterResource(R.drawable.ic_folder),
                        contentDescription = null,
                        tint = colors.onTertiaryContainer,
                    )
                    else -> Icon(
                        painterResource(R.drawable.ic_file),
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        },
        headlineContent = {
            Text(NameValidator.displaySafe(entry.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            when {
                // Never let a spoofed name pass silently.
                deceptive -> Text(stringResource(R.string.entry_deceptive), color = colors.error)
                meta.isNotEmpty() -> Text(meta)
            }
        },
        trailingContent = {
            if (deceptive) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.error)
            }
        },
    )
}
