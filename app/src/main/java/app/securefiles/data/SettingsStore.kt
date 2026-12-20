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
)

/** A handful of booleans in app-private storage; excluded from every backup path by the manifest. */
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
            .apply()
        state = next
    }

    private companion object {
        const val KEY_SCREENSHOTS = "block_screenshots"
        const val KEY_LOCK = "app_lock"
        const val KEY_HIDDEN = "show_hidden"
        const val KEY_DYNAMIC = "dynamic_color"
        const val KEY_RECENTS = "hide_from_recents"
    }
}
