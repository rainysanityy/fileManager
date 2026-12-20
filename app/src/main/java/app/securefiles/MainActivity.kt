// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles

import android.Manifest
import android.app.KeyguardManager
import android.app.LocaleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.os.SystemClock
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
import app.securefiles.security.AppLock
import app.securefiles.security.AuthThrottle
import app.securefiles.security.SafeIntents
import app.securefiles.security.WindowHardening
import app.securefiles.ui.BrowserScreen
import app.securefiles.ui.FilesViewModel
import app.securefiles.ui.HandOver
import app.securefiles.ui.HomeScreen
import app.securefiles.ui.IncognitoKeyboard
import app.securefiles.ui.LockScreen
import app.securefiles.ui.Screen
import app.securefiles.ui.SettingsScreen
import app.securefiles.ui.TrashScreen
import app.securefiles.ui.theme.SecureFilesTheme
import kotlinx.coroutines.delay
import java.security.MessageDigest

class MainActivity : ComponentActivity() {

    private val vm: FilesViewModel by viewModels()

    /** Time of the last touch or key event, for the inactivity lock. */
    private var lastInteraction = SystemClock.elapsedRealtime()

    // The system picker is the only way a directory ever becomes accessible.
    private val pickTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.onTreePicked(uri)
    }

    // Only used to show the progress notification of background operations.
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private val throttle by lazy { AuthThrottle(this) }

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
            // Inactivity lock: locks the vault always and the app if its lock is on.
            // A running file operation counts as activity.
            LaunchedEffect(settings.autoLockMinutes) {
                val limit = settings.autoLockMinutes * 60_000L
                while (limit > 0) {
                    delay(5_000)
                    if (vm.isBusy) lastInteraction = SystemClock.elapsedRealtime()
                    if (SystemClock.elapsedRealtime() - lastInteraction >= limit) {
                        vm.lockVault()
                        vm.lockIfEnabled()
                    }
                }
            }
            LaunchedEffect(Unit) {
                vm.handOvers.collect(::handOver)
            }
            LaunchedEffect(Unit) {
                vm.backgroundStarted.collect { askForNotificationsOnce() }
            }

            SecureFilesTheme(dynamicColor = settings.dynamicColor) {
                IncognitoKeyboard(enabled = settings.incognitoKeyboard) {
                    if (vm.locked) {
                        // Nothing below the lock screen is composed, so no file name
                        // is ever laid out while the app is locked.
                        LockScreen(onUnlock = ::unlock, remainingLockout = throttle::remainingMillis)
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
                                    onOpenVault = ::openVault,
                                    onSetUpVault = ::authenticateForVault,
                                )
                                Screen.BROWSER -> BrowserScreen(vm = vm, snackbar = snackbar)
                                Screen.TRASH -> TrashScreen(vm = vm, snackbar = snackbar)
                                Screen.SETTINGS -> SettingsScreen(
                                    vm = vm,
                                    lockAvailable = AppLock.isAvailable(this@MainActivity),
                                    onToggleLock = ::toggleLock,
                                    onManageAllFiles = ::openAllFilesSettings,
                                    onOpenVault = ::openVault,
                                    onSetUpVault = ::authenticateForVault,
                                    language = currentLanguage(),
                                    onLanguage = ::setLanguage,
                                    versionName = versionName,
                                    signingFingerprint = signingFingerprint,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        lastInteraction = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        lastInteraction = SystemClock.elapsedRealtime()
        // Decrypted or metadata-free copies made for another app are removed as
        // soon as the user is back.
        vm.clearTemporaryFiles()
    }

    override fun onResume() {
        super.onResume()
        // "All files access" is granted and revoked in the system settings.
        vm.refreshRoots()
    }

    override fun onStop() {
        super.onStop()
        // As soon as the app is no longer visible: drop the vault key and
        // re-lock. Rotation is not leaving.
        if (!isChangingConfigurations) {
            vm.lockVault()
            vm.lockIfEnabled()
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

    private fun handOver(request: HandOver) {
        val started = if (request.share) {
            SafeIntents.shareAll(this, request.uris, request.mimeType)
        } else {
            SafeIntents.view(this, request.uris.first(), request.mimeType)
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

    // -------------------------------------------------------------- language
    //
    // The per-app language is a platform feature from Android 13 on: the system
    // stores the choice and restarts the activity in the new language. Nothing
    // is patched into the resources by hand. Null means "not available here".

    private fun currentLanguage(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val locales = getSystemService(LocaleManager::class.java)?.applicationLocales ?: return null
        return if (locales.isEmpty) "" else locales[0].language
    }

    /** [tag] is "en", "de" or "" for "follow the system". */
    private fun setLanguage(tag: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        getSystemService(LocaleManager::class.java)?.applicationLocales =
            if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
    }

    /** The notification permission is asked for once, the first time a background operation starts. */
    private fun askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || vm.settings.state.notificationsAsked) return
        vm.settings.update { it.copy(notificationsAsked = true) }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * Every unlock prompt goes through here. Cancelled or system-locked attempts
     * are counted; after three in a row a growing wait is enforced before the
     * next prompt may be shown.
     */
    private fun authenticate(title: String, onSuccess: () -> Unit) {
        val wait = throttle.remainingMillis()
        if (wait > 0) {
            vm.reportLockout(wait)
            return
        }
        AppLock.authenticate(
            activity = this,
            title = title,
            onSuccess = {
                throttle.recordSuccess()
                onSuccess()
            },
            onFailure = { counts -> if (counts) throttle.recordFailure() },
        )
    }

    // ----------------------------------------------------------------- vault

    private fun openVault() {
        when {
            vm.vaultUnlocked -> vm.openVault()
            // The vault key is bound to the device credential; without one there is no vault.
            !AppLock.isAvailable(this) -> vm.reportVaultNeedsScreenLock()
            !vm.vaultInitialized -> vm.showVaultSetup()
            else -> authenticateForVault()
        }
    }

    /** The keystore releases the vault key only for a short time after this prompt succeeded. */
    private fun authenticateForVault() {
        vm.dismissVaultSetup()
        authenticate(getString(R.string.vault_prompt_title), onSuccess = vm::unlockVault)
    }

    // -------------------------------------------------------------- app lock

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
        authenticate(getString(R.string.lock_prompt_title), onSuccess = vm::unlock)
    }

    /** Both enabling and disabling the lock require a successful authentication. */
    private fun toggleLock(enable: Boolean) {
        authenticate(getString(R.string.lock_prompt_title)) { vm.settings.update { it.copy(appLock = enable) } }
    }
}
