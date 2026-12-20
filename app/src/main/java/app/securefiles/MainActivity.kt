package app.securefiles

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
                    Crossfade(targetState = vm.screen, label = "screen") { screen ->
                        when (screen) {
                            Screen.HOME -> HomeScreen(vm, snackbar, onPickFolder = { pickTree.launch(null) })
                            Screen.BROWSER -> BrowserScreen(
                                vm = vm,
                                snackbar = snackbar,
                                onOpen = { if (!SafeIntents.view(this, it)) vm.reportOpenFailed() },
                                onShare = { if (!SafeIntents.share(this, it)) vm.reportOpenFailed() },
                            )
                            Screen.SETTINGS -> SettingsScreen(
                                vm = vm,
                                lockAvailable = AppLock.isAvailable(this),
                                onToggleLock = ::toggleLock,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Re-lock as soon as the app is no longer visible. Rotation is not leaving.
        if (!isChangingConfigurations) vm.lockIfEnabled()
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
