package app.securefiles

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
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
import java.security.MessageDigest

class MainActivity : ComponentActivity() {

    private val vm: FilesViewModel by viewModels()

    // The system picker is the only way a directory ever becomes accessible.
    private val pickTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.onTreePicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Harden the window before the first frame can be captured.
        WindowHardening.apply(this, mustBlockScreenshots())
        enableEdgeToEdge()

        setContent {
            val settings = vm.settings.state
            LaunchedEffect(settings.blockScreenshots, settings.appLock) {
                WindowHardening.setScreenshotBlocking(this@MainActivity, mustBlockScreenshots())
            }

            LaunchedEffect(settings.hideFromRecents) {
                WindowHardening.setHiddenFromRecents(this@MainActivity, settings.hideFromRecents)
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
                                onManageAllFiles = ::openAllFilesSettings,
                                versionName = versionName,
                                signingFingerprint = signingFingerprint,
                            )
                        }
                    }
                }
            }
        }
    }

    private val packageDetails by lazy {
        try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    private val versionName: String by lazy { packageDetails?.versionName.orEmpty() }

    /**
     * SHA-256 of the certificate this installation was signed with, as the system
     * reports it. Shown in the settings so the user can compare it with the
     * fingerprint published for the build.
     */
    private val signingFingerprint: String by lazy {
        val signer = packageDetails?.signingInfo?.apkContentsSigners?.firstOrNull()
        if (signer == null) {
            ""
        } else {
            MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
                .joinToString("") { "%02x".format(it) }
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

    /**
     * With the app lock on, capture is always blocked: otherwise the recents
     * thumbnail taken while leaving the app would show what the lock hides.
     */
    private fun mustBlockScreenshots(): Boolean = vm.settings.state.blockScreenshots || vm.settings.state.appLock

    private fun unlock() {
        if (!AppLock.isAvailable(this)) {
            val keyguard = getSystemService(KeyguardManager::class.java)
            if (keyguard != null && !keyguard.isDeviceSecure) {
                // The screen lock was removed, which itself required the device
                // credential. There is nothing left to authenticate against, so
                // the app lock is switched off instead of locking the user out.
                vm.settings.update { it.copy(appLock = false) }
                vm.unlock()
            }
            return
        }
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
