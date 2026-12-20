// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class ZipGuardTest {

    @Test
    fun acceptsNormalPaths() {
        assertEquals(listOf("a", "b", "c.txt"), ZipGuard.safeSegments("a/b/c.txt"))
        assertEquals(listOf("folder"), ZipGuard.safeSegments("folder/"))
        assertEquals(listOf("a", "b"), ZipGuard.safeSegments("./a//b"))
        assertEquals(listOf("win", "path.txt"), ZipGuard.safeSegments("win\\path.txt"))
        assertEquals(emptyList<String>(), ZipGuard.safeSegments(""))
    }

    @Test
    fun rejectsZipSlip() {
        assertNull(ZipGuard.safeSegments("../evil.txt"))
        assertNull(ZipGuard.safeSegments("a/../../evil.txt"))
        assertNull(ZipGuard.safeSegments("a\\..\\evil.txt"))
        assertNull(ZipGuard.safeSegments("/etc/passwd"))
        assertNull(ZipGuard.safeSegments("\\server\\share"))
        assertNull(ZipGuard.safeSegments("C:\\Windows\\evil.dll"))
        assertNull(ZipGuard.safeSegments("a/b\u0000.txt"))
        assertNull(ZipGuard.safeSegments((1..40).joinToString("/") { "d$it" }))
    }

    @Test
    fun sanitisesEveryComponent() {
        val segments = ZipGuard.safeSegments("dir?/inv\u202Efdp.exe/a:b")!!
        for (s in segments) assertNull(s, NameValidator.check(s))
    }

    private fun assertFails(block: () -> Unit) {
        try {
            block()
            fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
    }

    @Test
    fun limitsEntryCount() {
        val guard = ZipGuard(maxEntries = 3)
        repeat(3) { guard.countEntry() }
        assertFails { guard.countEntry() }
    }

    @Test
    fun limitsTotalSize() {
        val guard = ZipGuard(maxTotalBytes = 1000, ratioSlack = 1_000_000)
        guard.onBytes(900, compressedConsumed = 900)
        assertFails { guard.onBytes(200, compressedConsumed = 1100) }
    }

    @Test
    fun detectsBombByRatio() {
        val guard = ZipGuard(maxRatio = 100, ratioSlack = 1000)
        guard.onBytes(50_000, compressedConsumed = 1000) // ratio 50, fine
        assertFails { guard.onBytes(200_000, compressedConsumed = 1010) }
    }

    @Test
    fun countingStreamCountsWhatWasRead() {
        val stream = ZipGuard.CountingInputStream(ByteArrayInputStream(ByteArray(100)))
        stream.read()
        stream.read(ByteArray(40), 0, 40)
        assertEquals(41L, stream.count)
        stream.readBytes()
        assertEquals(100L, stream.count)
    }
}
