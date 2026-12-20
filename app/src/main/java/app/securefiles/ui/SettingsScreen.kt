package app.securefiles.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.securefiles.R

@Composable
fun SettingsScreen(vm: FilesViewModel, lockAvailable: Boolean, onToggleLock: (Boolean) -> Unit) {
    BackHandler(onBack = vm::navigateUp)
    val settings = vm.settings.state

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = vm::navigateUp) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.settings_security))
            SwitchRow(
                title = stringResource(R.string.settings_screenshots),
                summary = stringResource(R.string.settings_screenshots_summary),
                checked = settings.blockScreenshots,
                onChange = { on -> vm.settings.update { it.copy(blockScreenshots = on) } },
            )
            SwitchRow(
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
                title = stringResource(R.string.settings_hidden),
                summary = stringResource(R.string.settings_hidden_summary),
                checked = settings.showHidden,
                onChange = { on -> vm.settings.update { it.copy(showHidden = on) } },
            )
            SwitchRow(
                title = stringResource(R.string.settings_dynamic),
                summary = stringResource(R.string.settings_dynamic_summary),
                checked = settings.dynamicColor,
                onChange = { on -> vm.settings.update { it.copy(dynamicColor = on) } },
            )
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) },
    )
}
