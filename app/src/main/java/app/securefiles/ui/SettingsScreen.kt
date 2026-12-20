// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.securefiles.R

/**
 * Settings double as the security overview: current status on top, the
 * switches below, then a plain-language account of what the app guarantees and
 * the signing fingerprint for verifying the installed build.
 */
@Composable
fun SettingsScreen(
    vm: FilesViewModel,
    lockAvailable: Boolean,
    onToggleLock: (Boolean) -> Unit,
    onManageAllFiles: () -> Unit,
    onOpenVault: () -> Unit,
    onSetUpVault: () -> Unit,
    /** "en", "de", "" for the system language, or null where the system offers no per-app language. */
    language: String?,
    onLanguage: (String) -> Unit,
    versionName: String,
    signingFingerprint: String,
) {
    BackHandler(onBack = vm::navigateUp)
    val settings = vm.settings.state
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = vm::navigateUp,
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            SecurityStatusCard(
                scoped = !vm.allFilesAccess,
                screenshotsBlocked = settings.blockScreenshots || settings.appLock,
                appLock = settings.appLock,
                hiddenFromRecents = settings.hideFromRecents,
            )

            SectionHeader(stringResource(R.string.settings_security))
            SwitchRow(
                index = 0,
                count = 6,
                title = stringResource(R.string.settings_screenshots),
                summary = stringResource(
                    if (settings.appLock) R.string.settings_screenshots_forced else R.string.settings_screenshots_summary,
                ),
                // The app lock implies capture blocking, so it cannot be switched off while locked.
                checked = settings.blockScreenshots || settings.appLock,
                enabled = !settings.appLock,
                onChange = { on -> vm.settings.update { it.copy(blockScreenshots = on) } },
            )
            SwitchRow(
                index = 1,
                count = 6,
                title = stringResource(R.string.settings_lock),
                summary = stringResource(
                    if (lockAvailable) R.string.settings_lock_summary else R.string.settings_lock_unavailable,
                ),
                checked = settings.appLock,
                enabled = lockAvailable || settings.appLock,
                // The switch only flips after the system credential prompt succeeded.
                onChange = onToggleLock,
            )
            SwitchRow(
                index = 2,
                count = 6,
                title = stringResource(R.string.settings_recents),
                summary = stringResource(R.string.settings_recents_summary),
                checked = settings.hideFromRecents,
                onChange = { on -> vm.settings.update { it.copy(hideFromRecents = on) } },
            )
            SwitchRow(
                index = 3,
                count = 6,
                title = stringResource(R.string.settings_history),
                summary = stringResource(R.string.settings_history_summary),
                checked = settings.rememberRecents,
                onChange = vm::setRememberRecents,
            )
            SwitchRow(
                index = 4,
                count = 6,
                title = stringResource(R.string.settings_incognito),
                summary = stringResource(R.string.settings_incognito_summary),
                checked = settings.incognitoKeyboard,
                onChange = { on -> vm.settings.update { it.copy(incognitoKeyboard = on) } },
            )
            Segment(index = 5, count = 6) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                    Text(stringResource(R.string.settings_autolock), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_autolock_summary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (minutes in listOf(0, 1, 5, 15)) {
                            FilterChip(
                                selected = settings.autoLockMinutes == minutes,
                                onClick = { vm.settings.update { it.copy(autoLockMinutes = minutes) } },
                                label = {
                                    Text(
                                        if (minutes == 0) {
                                            stringResource(R.string.autolock_off)
                                        } else {
                                            pluralStringResource(R.plurals.autolock_minutes, minutes, minutes)
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }

            SectionHeader(stringResource(R.string.settings_storage))
            Segment(index = 0, count = 1) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.allfiles_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = stringResource(
                            if (vm.allFilesAccess) R.string.allfiles_state_on else R.string.allfiles_state_off,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onManageAllFiles, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.allfiles_grant))
                    }
                }
            }

            SectionHeader(stringResource(R.string.vault_title))
            SwitchRow(
                index = 0,
                count = 2,
                title = stringResource(R.string.settings_hide_vault),
                summary = stringResource(R.string.settings_hide_vault_summary),
                checked = settings.hideVault,
                onChange = { on -> vm.settings.update { it.copy(hideVault = on) } },
            )
            Segment(index = 1, count = 2) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(
                            when {
                                vm.vaultUnlocked -> R.string.vault_state_open
                                vm.vaultInitialized -> R.string.vault_state_locked
                                else -> R.string.vault_state_new
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onOpenVault, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.vault_open))
                    }
                }
            }

            SectionHeader(stringResource(R.string.settings_display))
            SwitchRow(
                index = 0,
                count = 2,
                title = stringResource(R.string.settings_hidden),
                summary = stringResource(R.string.settings_hidden_summary),
                checked = settings.showHidden,
                onChange = { on -> vm.settings.update { it.copy(showHidden = on) } },
            )
            SwitchRow(
                index = 1,
                count = 2,
                title = stringResource(R.string.settings_dynamic),
                summary = stringResource(R.string.settings_dynamic_summary),
                checked = settings.dynamicColor,
                onChange = { on -> vm.settings.update { it.copy(dynamicColor = on) } },
            )
            Spacer(Modifier.height(9.dp))

            if (language != null) {
                Segment(index = 0, count = 1) {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                        Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val options = listOf(
                                "" to stringResource(R.string.language_system),
                                "en" to stringResource(R.string.language_english),
                                "de" to stringResource(R.string.language_german),
                            )
                            for ((tag, label) in options) {
                                FilterChip(
                                    selected = language == tag,
                                    onClick = { onLanguage(tag) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("language-$tag"),
                                )
                            }
                        }
                    }
                }
            }

            SectionHeader(stringResource(R.string.settings_how))
            val facts = listOf(
                R.string.info_network_t to R.string.info_network_b,
                R.string.info_scope_t to R.string.info_scope_b,
                R.string.info_paths_t to R.string.info_paths_b,
                R.string.info_vault_t to R.string.info_vault_b,
                R.string.info_overwrite_t to R.string.info_overwrite_b,
                R.string.info_share_t to R.string.info_share_b,
                R.string.info_names_t to R.string.info_names_b,
                R.string.info_overlay_t to R.string.info_overlay_b,
                R.string.info_backup_t to R.string.info_backup_b,
                R.string.info_limits_t to R.string.info_limits_b,
            )
            facts.forEachIndexed { index, (title, body) ->
                Segment(index = index, count = facts.size) {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            SectionHeader(stringResource(R.string.settings_about))
            Segment(index = 0, count = 3) {
                Row(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                    Text(
                        stringResource(R.string.about_version),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(versionName, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Segment(index = 1, count = 3) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                    Text(stringResource(R.string.about_license), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.about_license_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer {
                        Text(SOURCE_URL, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Segment(index = 2, count = 3) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                    Text(stringResource(R.string.about_fingerprint), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.about_fingerprint_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    SelectionContainer {
                        Text(
                            text = signingFingerprint.chunked(8).chunked(4).joinToString("\n") { it.joinToString(" ") },
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (vm.vaultSetupPrompt) {
        VaultSetupDialog(onDismiss = vm::dismissVaultSetup, onConfirm = onSetUpVault)
    }
}

/** Where the corresponding source code is offered, as the licence requires. */
private const val SOURCE_URL = "https://github.com/rainysanityy/fileManager"

/** Hero card: what currently holds, as status pills. */
@Composable
private fun SecurityStatusCard(
    scoped: Boolean,
    screenshotsBlocked: Boolean,
    appLock: Boolean,
    hiddenFromRecents: Boolean,
) {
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
                ShapeBadge(shape = MaterialShapes.Cookie12Sided.toShape(), container = colors.primary, size = 64.dp) {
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
                StatusPill(
                    hiddenFromRecents,
                    stringResource(R.string.posture_recents),
                    if (hiddenFromRecents) on else off,
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMediumEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 28.dp, bottom = 12.dp),
    )
}

/** One block of a segmented group. */
@Composable
private fun Segment(index: Int, count: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = segmentShape(index, count)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(bottom = 3.dp).clip(shape).then(modifier),
        content = content,
    )
}

@Composable
private fun SwitchRow(
    index: Int,
    count: Int,
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Segment(
        index = index,
        count = count,
        // The whole row is the switch: one large touch target, one semantics node.
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(16.dp))
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                thumbContent = if (checked) {
                    { Icon(Icons.Filled.Check, null, Modifier.size(SwitchDefaults.IconSize)) }
                } else {
                    null
                },
            )
        }
    }
}
