// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.ui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.securefiles.R
import app.securefiles.data.QuickFolder
import app.securefiles.data.RecentFile
import app.securefiles.data.RootEntry
import app.securefiles.data.Volume
import app.securefiles.security.NameValidator

/**
 * Start page: storage first. Whole volumes appear as large cards with their
 * usage, granted folders as a segmented list below. Security details live in
 * the settings; here there is only a one-line entry point to them.
 */
@Composable
fun HomeScreen(
    vm: FilesViewModel,
    snackbar: SnackbarHostState,
    onPickFolder: () -> Unit,
    onManageAllFiles: () -> Unit,
    onOpenVault: () -> Unit,
    onSetUpVault: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var revokeTarget by remember { mutableStateOf<RootEntry?>(null) }
    val volumes = vm.roots.filter { it.volume is Volume.Local }
    val folders = vm.roots.filter { it.volume is Volume.Saf }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    FilledTonalIconButton(
                        onClick = vm::openSettings,
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            // With all files access every folder is reachable already; granting
            // single folders would only be redundant.
            if (!vm.allFilesAccess) {
                MediumExtendedFloatingActionButton(
                    onClick = onPickFolder,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.home_grant_folder)) },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
        ) {
            item(key = "security") { SecurityEntry(onClick = vm::openSettings) }

            items(volumes, key = { it.volume.toString() }) { volume ->
                Spacer(Modifier.height(12.dp))
                VolumeCard(
                    root = volume,
                    onOpen = { vm.openRoot(volume) },
                    modifier = Modifier.animateItem(),
                )
            }
            if (vm.quickFolders.isNotEmpty()) {
                item(key = "quick") {
                    Spacer(Modifier.height(12.dp))
                    QuickAccess(folders = vm.quickFolders, onOpen = vm::openQuickFolder)
                }
            }
            if (!vm.allFilesAccess) {
                item(key = "allfiles") {
                    Spacer(Modifier.height(12.dp))
                    AllFilesCard(onGrant = onManageAllFiles)
                }
            }

            val showVault = !vm.settings.state.hideVault
            val showTrash = vm.allFilesAccess
            if (showVault || showTrash) item(key = "tools") {
                Spacer(Modifier.height(12.dp))
                // The vault row can be hidden in the settings; it is then opened from there.
                if (showVault) ToolRow(
                    index = 0,
                    count = if (showTrash) 2 else 1,
                    tag = "vault",
                    icon = Icons.Filled.Lock,
                    title = stringResource(R.string.vault_title),
                    summary = stringResource(
                        when {
                            vm.vaultUnlocked -> R.string.vault_state_open
                            vm.vaultInitialized -> R.string.vault_state_locked
                            else -> R.string.vault_state_new
                        },
                    ),
                    onClick = onOpenVault,
                )
                if (showTrash) {
                    ToolRow(
                        index = if (showVault) 1 else 0,
                        count = if (showVault) 2 else 1,
                        tag = "trash",
                        icon = Icons.Filled.Delete,
                        title = stringResource(R.string.trash_title),
                        summary = pluralStringResource(R.plurals.trash_count, vm.trashItems.size, vm.trashItems.size),
                        onClick = vm::openTrash,
                    )
                }
            }

            val recents = vm.recents
            if (recents.isNotEmpty()) {
                item(key = "recents-header") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.recents_title),
                            style = MaterialTheme.typography.titleLargeEmphasized,
                            modifier = Modifier.weight(1f).padding(top = 28.dp, start = 8.dp, bottom = 12.dp),
                        )
                        TextButton(onClick = vm::clearRecents, modifier = Modifier.padding(top = 16.dp)) {
                            Text(stringResource(R.string.recents_clear))
                        }
                    }
                }
                itemsIndexed(recents, key = { _, r -> "recent:" + r.volume + r.documentId }) { index, recent ->
                    RecentRow(
                        recent = recent,
                        index = index,
                        count = recents.size,
                        onOpen = { vm.openRecent(recent) },
                        modifier = Modifier.animateItem().padding(bottom = 3.dp),
                    )
                }
            }

            // The section disappears with all files access. Grants made earlier stay
            // listed so they can still be revoked.
            if (!vm.allFilesAccess || folders.isNotEmpty()) {
                item(key = "header") { SectionTitle(stringResource(R.string.home_folders_header)) }
            }
            if (!vm.allFilesAccess && folders.isEmpty()) {
                item(key = "empty") { EmptyFolders() }
            }
            itemsIndexed(folders, key = { _, root -> root.volume.toString() }) { index, root ->
                FolderRow(
                    root = root,
                    index = index,
                    count = folders.size,
                    onOpen = { vm.openRoot(root) },
                    onRevoke = { revokeTarget = root },
                    modifier = Modifier.animateItem().padding(bottom = 3.dp),
                )
            }
        }
    }

    if (vm.vaultSetupPrompt) {
        VaultSetupDialog(onDismiss = vm::dismissVaultSetup, onConfirm = onSetUpVault)
    }

    revokeTarget?.let { root ->
        AlertDialog(
            onDismissRequest = { revokeTarget = null },
            title = { Text(stringResource(R.string.revoke_title)) },
            text = { Text(stringResource(R.string.revoke_body, NameValidator.displaySafe(root.name))) },
            confirmButton = {
                TextButton(onClick = {
                    vm.revokeRoot(root)
                    revokeTarget = null
                }) { Text(stringResource(R.string.revoke_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { revokeTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

private fun quickLabel(kind: QuickFolder.Kind): Int = when (kind) {
    QuickFolder.Kind.DOWNLOADS -> R.string.quick_downloads
    QuickFolder.Kind.DOCUMENTS -> R.string.quick_documents
    QuickFolder.Kind.PICTURES -> R.string.quick_pictures
    QuickFolder.Kind.CAMERA -> R.string.quick_camera
    QuickFolder.Kind.MUSIC -> R.string.quick_music
    QuickFolder.Kind.MOVIES -> R.string.quick_movies
}

/** Two-column tiles for the folders one needs all the time. */
@Composable
private fun QuickAccess(folders: List<QuickFolder>, onOpen: (QuickFolder, String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (pair in folders.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (folder in pair) {
                    val label = stringResource(quickLabel(folder.kind))
                    val shape = RoundedCornerShape(24.dp)
                    Surface(
                        shape = shape,
                        color = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .clickable { onOpen(folder, label) }
                            .testTag("quick-" + folder.kind.name),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_folder),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmallEmphasized,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                // Keep a lone last tile at half width.
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RecentRow(recent: RecentFile, index: Int, count: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = segmentShape(index, count)
    Surface(
        shape = shape,
        color = colors.surfaceContainer,
        modifier = modifier.fillMaxWidth().clip(shape).clickable(onClick = onOpen).testTag("recent"),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShapeBadge(shape = MaterialShapes.Square.toShape(), container = colors.surfaceContainerHighest) {
                Icon(painterResource(R.drawable.ic_file), contentDescription = null, tint = colors.onSurfaceVariant)
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = NameValidator.displaySafe(recent.name),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = DateUtils.getRelativeTimeSpanString(
                        recent.openedAt,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS,
                    ).toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

/** Vault and trash: one segmented group of entry points. */
@Composable
private fun ToolRow(
    index: Int,
    count: Int,
    tag: String,
    icon: ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = segmentShape(index, count)
    Surface(
        shape = shape,
        color = colors.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 3.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(tag),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShapeBadge(shape = MaterialShapes.Sunny.toShape(), container = colors.secondaryContainer, size = 52.dp) {
                Icon(icon, contentDescription = null, tint = colors.onSecondaryContainer)
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** One-line entry point to the security overview in the settings. */
@Composable
private fun SecurityEntry(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().clip(CircleShape).clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_shield), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.home_security_entry),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLargeEmphasized,
        modifier = Modifier.padding(top = 28.dp, start = 8.dp, bottom = 12.dp),
    )
}

/** A whole storage volume (all files access): name, usage and a wavy usage bar. */
@Composable
private fun VolumeCard(root: RootEntry, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val shape = RoundedCornerShape(36.dp)
    val known = root.totalBytes > 0 && root.freeBytes >= 0
    Surface(
        shape = shape,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        modifier = modifier.fillMaxWidth().clip(shape).clickable(onClick = onOpen).testTag("volume"),
    ) {
        Column(modifier = Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(shape = MaterialShapes.Cookie12Sided.toShape(), container = colors.primary, size = 64.dp) {
                    Icon(
                        painterResource(R.drawable.ic_folder),
                        contentDescription = null,
                        tint = colors.onPrimary,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = NameValidator.displaySafe(root.name),
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (known) {
                            stringResource(
                                R.string.volume_free,
                                Formatter.formatShortFileSize(context, root.freeBytes),
                                Formatter.formatShortFileSize(context, root.totalBytes),
                            )
                        } else {
                            root.detail
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
            if (known) {
                Spacer(Modifier.height(20.dp))
                val used = 1f - root.freeBytes.toFloat() / root.totalBytes.toFloat()
                LinearWavyProgressIndicator(
                    progress = { used.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.primary,
                    trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
                )
            }
            if (!root.writable) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.root_read_only), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Opt-in for whole-storage access; the default stays "granted folders only". */
@Composable
private fun AllFilesCard(onGrant: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(36.dp),
        color = colors.tertiaryContainer,
        contentColor = colors.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.allfiles_title), style = MaterialTheme.typography.titleLargeEmphasized)
            Text(text = stringResource(R.string.allfiles_body), style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = onGrant,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.tertiary,
                    contentColor = colors.onTertiary,
                ),
            ) { Text(stringResource(R.string.allfiles_grant)) }
        }
    }
}

@Composable
private fun EmptyFolders() {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShapeBadge(shape = MaterialShapes.SoftBurst.toShape(), container = colors.secondaryContainer, size = 72.dp) {
            Icon(
                painterResource(R.drawable.ic_folder),
                contentDescription = null,
                tint = colors.onSecondaryContainer,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        Text(
            text = stringResource(R.string.home_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun FolderRow(
    root: RootEntry,
    index: Int,
    count: Int,
    onOpen: () -> Unit,
    onRevoke: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = segmentShape(index, count)
    Surface(
        shape = shape,
        color = colors.surfaceContainer,
        modifier = modifier.fillMaxWidth().clip(shape).clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShapeBadge(
                shape = MaterialShapes.Cookie9Sided.toShape(),
                container = colors.tertiaryContainer,
                size = 52.dp,
            ) {
                Icon(
                    painterResource(R.drawable.ic_folder),
                    contentDescription = null,
                    tint = colors.onTertiaryContainer,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = NameValidator.displaySafe(root.name),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // The provider authority makes it obvious which app serves this folder.
                Text(
                    text = root.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!root.writable) {
                    Text(
                        text = stringResource(R.string.root_read_only),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.tertiary,
                    )
                }
            }
            FilledTonalIconButton(onClick = onRevoke, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.revoke_title))
            }
        }
    }
}
