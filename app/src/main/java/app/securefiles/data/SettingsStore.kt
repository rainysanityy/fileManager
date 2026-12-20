// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Secure by default: every protective switch starts enabled, every relaxing one disabled. */
data class Settings(
    val blockScreenshots: Boolean = true,
    val appLock: Boolean = false,
    val showHidden: Boolean = false,
    val dynamicColor: Boolean = true,
    val hideFromRecents: Boolean = false,
    /** Minutes without interaction before app and vault lock; 0 switches the timer off. */
    val autoLockMinutes: Int = 5,
    /** Ask the keyboard not to learn from or store what is typed in this app. */
    val incognitoKeyboard: Boolean = true,
    /** Keep the vault off the start page; it is then opened from the settings. */
    val hideVault: Boolean = false,
    /** Whether the notification permission was requested already (it is asked once). */
    val notificationsAsked: Boolean = false,
    /** Keep a short list of recently opened files for the start page. */
    val rememberRecents: Boolean = true,
)

/** A handful of switches in app-private storage; excluded from every backup path by the manifest. */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var state: Settings by mutableStateOf(load())
        private set

    private fun load(): Settings {
        val defaults = Settings()
        return Settings(
            blockScreenshots = prefs.getBoolean(KEY_SCREENSHOTS, defaults.blockScreenshots),
            appLock = prefs.getBoolean(KEY_LOCK, defaults.appLock),
            showHidden = prefs.getBoolean(KEY_HIDDEN, defaults.showHidden),
            dynamicColor = prefs.getBoolean(KEY_DYNAMIC, defaults.dynamicColor),
            hideFromRecents = prefs.getBoolean(KEY_RECENTS, defaults.hideFromRecents),
            autoLockMinutes = prefs.getInt(KEY_AUTO_LOCK, defaults.autoLockMinutes).coerceIn(0, 60),
            incognitoKeyboard = prefs.getBoolean(KEY_INCOGNITO, defaults.incognitoKeyboard),
            hideVault = prefs.getBoolean(KEY_HIDE_VAULT, defaults.hideVault),
            notificationsAsked = prefs.getBoolean(KEY_NOTIFICATIONS_ASKED, defaults.notificationsAsked),
            rememberRecents = prefs.getBoolean(KEY_REMEMBER_RECENTS, defaults.rememberRecents),
        )
    }

    fun update(transform: (Settings) -> Settings) {
        val next = transform(state)
        prefs.edit()
            .putBoolean(KEY_SCREENSHOTS, next.blockScreenshots)
            .putBoolean(KEY_LOCK, next.appLock)
            .putBoolean(KEY_HIDDEN, next.showHidden)
            .putBoolean(KEY_DYNAMIC, next.dynamicColor)
            .putBoolean(KEY_RECENTS, next.hideFromRecents)
            .putInt(KEY_AUTO_LOCK, next.autoLockMinutes)
            .putBoolean(KEY_INCOGNITO, next.incognitoKeyboard)
            .putBoolean(KEY_HIDE_VAULT, next.hideVault)
            .putBoolean(KEY_NOTIFICATIONS_ASKED, next.notificationsAsked)
            .putBoolean(KEY_REMEMBER_RECENTS, next.rememberRecents)
            .apply()
        state = next
    }

    private companion object {
        const val KEY_SCREENSHOTS = "block_screenshots"
        const val KEY_LOCK = "app_lock"
        const val KEY_HIDDEN = "show_hidden"
        const val KEY_DYNAMIC = "dynamic_color"
        const val KEY_RECENTS = "hide_from_recents"
        const val KEY_AUTO_LOCK = "auto_lock_minutes"
        const val KEY_INCOGNITO = "incognito_keyboard"
        const val KEY_HIDE_VAULT = "hide_vault"
        const val KEY_NOTIFICATIONS_ASKED = "notifications_asked"
        const val KEY_REMEMBER_RECENTS = "remember_recents"
    }
}
