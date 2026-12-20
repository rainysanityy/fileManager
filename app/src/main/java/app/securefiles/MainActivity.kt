package app.securefiles

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntOffset
import app.securefiles.data.DocEntry
import app.securefiles.security.AppLock
import app.securefiles.security.SafeIntents
import app.securefiles.security.WindowHardening
import app.securefiles.ui.BrowserScreen
import app.securefiles.ui.FilesViewModel
import app.securefiles.ui.HomeScreen
import app.securefiles.ui.LockScreen
import app.securefiles.ui.Screen
import app.securefiles.ui.SettingsScreen
import app.securefiles.ui.theme.SecureFilesTheme

class MainActivity : ComponentActivity() {

    private val vm: FilesViewModel by viewModels()

    // The system picker is the only way a directory ever becomes accessible.
    private val pickTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.onTreePicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Harden the window before the first frame can be captured.
        WindowHardening.apply(this, vm.settings.state.blockScreenshots)
        enableEdgeToEdge()

        setContent {
            val settings = vm.settings.state
            LaunchedEffect(settings.blockScreenshots) {
                WindowHardening.setScreenshotBlocking(this@MainActivity, settings.blockScreenshots)
            }

            SecureFilesTheme(dynamicColor = settings.dynamicColor) {
                if (vm.locked) {
                    // Nothing below the lock screen is composed, so no file name
                    // is ever laid out while the app is locked.
                    LockScreen(onUnlock = ::unlock)
                } else {
                    val snackbar = remember { SnackbarHostState() }
                    LaunchedEffect(Unit) {
                        vm.messages.collect { snackbar.showSnackbar(it) }
                    }
                    // Screen changes slide with the expressive (springy) spatial spec.
                    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
                    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = vm.screen,
                        transitionSpec = {
                            val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                            (slideInHorizontally(spatial) { direction * it / 4 } + fadeIn(effects)) togetherWith
                                (slideOutHorizontally(spatial) { -direction * it / 4 } + fadeOut(effects))
                        },
                        label = "screen",
                    ) { screen ->
                        when (screen) {
                            Screen.HOME -> HomeScreen(
                                vm = vm,
                                snackbar = snackbar,
                                onPickFolder = { pickTree.launch(null) },
                                onManageAllFiles = ::openAllFilesSettings,
                            )
                            Screen.BROWSER -> BrowserScreen(
                                vm = vm,
                                snackbar = snackbar,
                                onOpen = { handOver(it, share = false) },
                                onShare = { handOver(it, share = true) },
                            )
                            Screen.SETTINGS -> SettingsScreen(
                                vm = vm,
                                lockAvailable = AppLock.isAvailable(this@MainActivity),
                                onToggleLock = ::toggleLock,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // "All files access" is granted and revoked in the system settings.
        vm.refreshRoots()
    }

    override fun onStop() {
        super.onStop()
        // Re-lock as soon as the app is no longer visible. Rotation is not leaving.
        if (!isChangingConfigurations) vm.lockIfEnabled()
    }

    private fun handOver(entry: DocEntry, share: Boolean) {
        val uri = vm.shareUri(entry)
        val started = uri != null && if (share) {
            SafeIntents.share(this, uri, entry.mimeType)
        } else {
            SafeIntents.view(this, uri, entry.mimeType)
        }
        if (!started) vm.reportOpenFailed()
    }

    /** The permission can only be toggled by the user on this system settings page. */
    private fun openAllFilesSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null)),
            )
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (e2: ActivityNotFoundException) {
                vm.reportOpenFailed()
            }
        }
    }

    private fun unlock() {
        AppLock.authenticate(this, getString(R.string.lock_prompt_title), onSuccess = vm::unlock)
    }

    /** Both enabling and disabling the lock require a successful authentication. */
    private fun toggleLock(enable: Boolean) {
        AppLock.authenticate(
            activity = this,
            title = getString(R.string.lock_prompt_title),
            onSuccess = { vm.settings.update { it.copy(appLock = enable) } },
        )
    }
}
