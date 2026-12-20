package app.securefiles.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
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
                    IconButton(onClick = vm::openSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onPickFolder,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.home_grant_folder)) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "posture") {
                PostureCard(
                    scoped = !vm.allFilesAccess,
                    screenshotsBlocked = vm.settings.state.blockScreenshots,
                    appLock = vm.settings.state.appLock,
                )
            }
            if (!vm.allFilesAccess) {
                item(key = "allfiles") { AllFilesCard(onGrant = onManageAllFiles) }
            }
            item(key = "header") {
                Text(
                    text = stringResource(R.string.home_granted_header),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    modifier = Modifier.padding(top = 12.dp, start = 4.dp),
                )
            }
            if (vm.roots.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.home_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                    )
                }
            }
            items(vm.roots, key = { it.volume.toString() }) { root ->
                RootCard(
                    root = root,
                    onOpen = { vm.openRoot(root) },
                    // Folder grants are revoked here; all files access only in system settings.
                    onRevoke = { if (root.volume is Volume.Saf) revokeTarget = root else onManageAllFiles() },
                    modifier = Modifier.animateItem(),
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

/** At-a-glance summary of what the app can and cannot do right now. */
@Composable
private fun PostureCard(scoped: Boolean, screenshotsBlocked: Boolean, appLock: Boolean) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_shield), contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.posture_title), style = MaterialTheme.typography.titleLargeEmphasized)
            }
            PostureRow(true, stringResource(R.string.posture_no_network))
            PostureRow(scoped, stringResource(R.string.posture_scoped))
            PostureRow(true, stringResource(R.string.posture_no_backup))
            PostureRow(screenshotsBlocked, stringResource(R.string.posture_screenshots))
            PostureRow(appLock, stringResource(R.string.posture_lock))
        }
    }
}

/** Opt-in for whole-storage access; the default stays "granted folders only". */
@Composable
private fun AllFilesCard(onGrant: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.allfiles_title), style = MaterialTheme.typography.titleMediumEmphasized)
            Text(
                text = stringResource(R.string.allfiles_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onGrant) { Text(stringResource(R.string.allfiles_grant)) }
        }
    }
}

@Composable
private fun PostureRow(active: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (active) Icons.Filled.Check else Icons.Filled.Close,
            contentDescription = stringResource(if (active) R.string.posture_active else R.string.posture_inactive),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RootCard(root: RootEntry, onOpen: () -> Unit, onRevoke: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable(onClick = onOpen),
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_folder),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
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
                Spacer(Modifier.height(2.dp))
                // Provider authority or mount path: makes it obvious what backs this entry.
                Text(
                    text = root.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (root.volume is Volume.Local) {
                    Text(
                        text = stringResource(R.string.root_full_access),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!root.writable) {
                    Text(
                        text = stringResource(R.string.root_read_only),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            IconButton(onClick = onRevoke) {
                if (root.volume is Volume.Saf) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.revoke_title))
                } else {
                    Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.allfiles_manage))
                }
            }
        }
    }
}
