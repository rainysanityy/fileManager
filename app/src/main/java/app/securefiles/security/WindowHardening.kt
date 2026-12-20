// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import android.app.Activity
import android.app.ActivityManager
import android.os.Build
import android.view.WindowManager

/** Window-level defences against screen capture and overlay (tapjacking) attacks. */
object WindowHardening {

    /** Call once in onCreate, before content is set. */
    fun apply(activity: Activity, blockScreenshots: Boolean) {
        val window = activity.window
        // Non-system overlays are hidden while this window is visible, so no other
        // app can draw a fake button above "Delete" or "Grant folder".
        window.setHideOverlayWindows(true)
        // Second line of defence should an overlay still exist: drop obscured touches.
        window.decorView.filterTouchesWhenObscured = true
        setScreenshotBlocking(activity, blockScreenshots)
    }

    /** Removes the app's task from the recents list entirely (or puts it back). */
    fun setHiddenFromRecents(activity: Activity, hidden: Boolean) {
        val manager = activity.getSystemService(ActivityManager::class.java) ?: return
        for (task in manager.appTasks) task.setExcludeFromRecents(hidden)
    }

    /**
     * FLAG_SECURE keeps the content out of screenshots, screen recordings,
     * casting and non-secure displays; the recents thumbnail is blanked as well.
     */
    fun setScreenshotBlocking(activity: Activity, enabled: Boolean) {
        val window = activity.window
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(!enabled)
        }
    }
}
