// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import org.junit.Assert.assertEquals
import org.junit.Test

class LockoutPolicyTest {

    @Test
    fun firstAttemptsAreFree() {
        for (failures in 0 until LockoutPolicy.FREE_ATTEMPTS) assertEquals(0L, LockoutPolicy.delayAfter(failures))
    }

    @Test
    fun delayDoublesAndIsCapped() {
        assertEquals(30_000L, LockoutPolicy.delayAfter(3))
        assertEquals(60_000L, LockoutPolicy.delayAfter(4))
        assertEquals(120_000L, LockoutPolicy.delayAfter(5))
        assertEquals(LockoutPolicy.MAX_DELAY_MILLIS, LockoutPolicy.delayAfter(9))
        assertEquals(LockoutPolicy.MAX_DELAY_MILLIS, LockoutPolicy.delayAfter(1000))
        assertEquals(LockoutPolicy.MAX_DELAY_MILLIS, LockoutPolicy.delayAfter(Int.MAX_VALUE))
    }

    @Test
    fun remainingIsBoundedEvenIfTheClockMoved() {
        assertEquals(0L, LockoutPolicy.remaining(now = 2_000, lockedUntil = 1_000))
        assertEquals(500L, LockoutPolicy.remaining(now = 1_000, lockedUntil = 1_500))
        // Clock set far back: never wait longer than the maximum.
        assertEquals(LockoutPolicy.MAX_DELAY_MILLIS, LockoutPolicy.remaining(now = 0, lockedUntil = Long.MAX_VALUE / 2))
    }
}
