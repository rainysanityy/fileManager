package app.securefiles.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.securefiles.R

@Composable
fun SettingsScreen(vm: FilesViewModel, lockAvailable: Boolean, onToggleLock: (Boolean) -> Unit) {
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
            SectionHeader(stringResource(R.string.settings_security))
            SwitchRow(
                index = 0,
                count = 2,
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
                count = 2,
                title = stringResource(R.string.settings_lock),
                summary = stringResource(
                    if (lockAvailable) R.string.settings_lock_summary else R.string.settings_lock_unavailable,
                ),
                checked = settings.appLock,
                enabled = lockAvailable || settings.appLock,
                // The switch only flips after the system credential prompt succeeded.
                onChange = onToggleLock,
            )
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
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMediumEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 24.dp, bottom = 12.dp),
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
    val shape = segmentShape(index, count)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 3.dp)
            .clip(shape)
            // The whole row is the switch: one large touch target, one semantics node.
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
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
