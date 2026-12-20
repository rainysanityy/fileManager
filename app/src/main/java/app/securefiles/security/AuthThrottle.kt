// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import android.content.Context

/**
 * Waiting times after failed or aborted unlock attempts. Pure logic, unit tested.
 *
 * The first [FREE_ATTEMPTS] failures cost nothing; after that every further
 * failure doubles the wait, from 30 seconds up to 15 minutes. The platform
 * already rate-limits biometrics and the device credential; this adds a
 * second, app-level brake for someone repeatedly poking at the prompt.
 */
object LockoutPolicy {
    const val FREE_ATTEMPTS = 3
    const val BASE_DELAY_MILLIS = 30_000L
    const val MAX_DELAY_MILLIS = 15 * 60_000L

    fun delayAfter(failures: Int): Long {
        if (failures < FREE_ATTEMPTS) return 0
        val doublings = minOf(failures - FREE_ATTEMPTS, 10)
        return minOf(BASE_DELAY_MILLIS shl doublings, MAX_DELAY_MILLIS)
    }

    /** Remaining wait, robust against the clock having been set back. */
    fun remaining(now: Long, lockedUntil: Long): Long = (lockedUntil - now).coerceIn(0, MAX_DELAY_MILLIS)
}

/** Persists the failure counter so that restarting the app does not reset the wait. */
class AuthThrottle(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("auth_throttle", Context.MODE_PRIVATE)

    fun remainingMillis(): Long =
        LockoutPolicy.remaining(System.currentTimeMillis(), prefs.getLong(KEY_UNTIL, 0))

    fun recordFailure() {
        val failures = prefs.getInt(KEY_FAILURES, 0) + 1
        prefs.edit()
            .putInt(KEY_FAILURES, failures)
            .putLong(KEY_UNTIL, System.currentTimeMillis() + LockoutPolicy.delayAfter(failures))
            .apply()
    }

    fun recordSuccess() {
        prefs.edit().remove(KEY_FAILURES).remove(KEY_UNTIL).apply()
    }

    private companion object {
        const val KEY_FAILURES = "failures"
        const val KEY_UNTIL = "locked_until"
    }
}
