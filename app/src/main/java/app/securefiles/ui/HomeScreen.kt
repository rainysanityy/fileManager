package app.securefiles.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.securefiles.R
import app.securefiles.data.RootEntry
import app.securefiles.data.Volume
import app.securefiles.security.NameValidator

@Composable
fun HomeScreen(
    vm: FilesViewModel,
    snackbar: SnackbarHostState,
    onPickFolder: () -> Unit,
    onManageAllFiles: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var revokeTarget by remember { mutableStateOf<RootEntry?>(null) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                subtitle = {
                    Text(
                        stringResource(
                            if (vm.allFilesAccess) R.string.home_subtitle_full else R.string.home_subtitle_scoped,
                        ),
                    )
                },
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
            MediumExtendedFloatingActionButton(
                onClick = onPickFolder,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.home_grant_folder)) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        ) {
            item(key = "posture") {
                PostureCard(
                    scoped = !vm.allFilesAccess,
                    screenshotsBlocked = vm.settings.state.blockScreenshots || vm.settings.state.appLock,
                    appLock = vm.settings.state.appLock,
                )
            }
            if (!vm.allFilesAccess) {
                item(key = "allfiles") {
                    Spacer(Modifier.height(12.dp))
                    AllFilesCard(onGrant = onManageAllFiles)
                }
            }
            item(key = "header") {
                Text(
                    text = stringResource(R.string.home_granted_header),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    modifier = Modifier.padding(top = 28.dp, start = 8.dp, bottom = 12.dp),
                )
            }
            if (vm.roots.isEmpty()) {
                item(key = "empty") { EmptyRoots() }
            }
            itemsIndexed(vm.roots, key = { _, root -> root.volume.toString() }) { index, root ->
                RootRow(
                    root = root,
                    index = index,
                    count = vm.roots.size,
                    onOpen = { vm.openRoot(root) },
                    // Folder grants are revoked here; all files access only in system settings.
                    onRevoke = { if (root.volume is Volume.Saf) revokeTarget = root else onManageAllFiles() },
                    modifier = Modifier.animateItem().padding(bottom = 3.dp),
                )
            }
        }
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

/** Hero card: what the app can and cannot do right now, as status pills. */
@Composable
private fun PostureCard(scoped: Boolean, screenshotsBlocked: Boolean, appLock: Boolean) {
    val colors = MaterialTheme.colorScheme
    val on = stringResource(R.string.posture_active)
    val off = stringResource(R.string.posture_inactive)
    Surface(
        shape = RoundedCornerShape(36.dp),
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(
                    shape = MaterialShapes.Cookie12Sided.toShape(),
                    container = colors.primary,
                    size = 64.dp,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_shield),
                        contentDescription = null,
                        tint = colors.onPrimary,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.posture_title),
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
            }
            Spacer(Modifier.height(20.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusPill(true, stringResource(R.string.posture_no_network), on)
                StatusPill(scoped, stringResource(R.string.posture_scoped), if (scoped) on else off)
                StatusPill(true, stringResource(R.string.posture_no_backup), on)
                StatusPill(
                    screenshotsBlocked,
                    stringResource(R.string.posture_screenshots),
                    if (screenshotsBlocked) on else off,
                )
                StatusPill(appLock, stringResource(R.string.posture_lock), if (appLock) on else off)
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
private fun EmptyRoots() {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ShapeBadge(
            shape = MaterialShapes.SoftBurst.toShape(),
            container = colors.secondaryContainer,
            size = 112.dp,
        ) {
            Icon(
                painterResource(R.drawable.ic_folder),
                contentDescription = null,
                tint = colors.onSecondaryContainer,
                modifier = Modifier.size(44.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.home_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun RootRow(
    root: RootEntry,
    index: Int,
    count: Int,
    onOpen: () -> Unit,
    onRevoke: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val local = root.volume is Volume.Local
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
                shape = if (local) MaterialShapes.Gem.toShape() else MaterialShapes.Cookie9Sided.toShape(),
                container = if (local) colors.primaryContainer else colors.tertiaryContainer,
                size = 56.dp,
            ) {
                Icon(
                    painterResource(R.drawable.ic_folder),
                    contentDescription = null,
                    tint = if (local) colors.onPrimaryContainer else colors.onTertiaryContainer,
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
                // Provider authority or mount path: makes it obvious what backs this entry.
                Text(
                    text = root.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (local) {
                    Text(
                        text = stringResource(R.string.root_full_access),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                    )
                }
                if (!root.writable) {
                    Text(
                        text = stringResource(R.string.root_read_only),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.tertiary,
                    )
                }
            }
            FilledTonalIconButton(onClick = onRevoke, shapes = IconButtonDefaults.shapes()) {
                if (local) {
                    Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.allfiles_manage))
                } else {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.revoke_title))
                }
            }
        }
    }
}
