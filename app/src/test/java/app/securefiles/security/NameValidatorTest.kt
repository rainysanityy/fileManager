// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import app.securefiles.security.NameValidator.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NameValidatorTest {

    @Test
    fun acceptsOrdinaryNames() {
        for (name in listOf("notes.txt", "Urlaub 2026", ".hidden", "größe.pdf", "日本語.md", "a")) {
            assertNull(name, NameValidator.check(name))
        }
    }

    @Test
    fun rejectsTraversal() {
        assertEquals(Problem.RESERVED, NameValidator.check(".."))
        assertEquals(Problem.RESERVED, NameValidator.check("."))
        assertEquals(Problem.SEPARATOR, NameValidator.check("../etc/passwd"))
        assertEquals(Problem.SEPARATOR, NameValidator.check("a\\b"))
        assertEquals(Problem.CONTROL, NameValidator.check("a\u0000.txt"))
    }

    @Test
    fun rejectsEmptyAndWhitespaceEdges() {
        assertEquals(Problem.EMPTY, NameValidator.check(""))
        assertEquals(Problem.EMPTY, NameValidator.check("   "))
        assertEquals(Problem.EDGE_WHITESPACE, NameValidator.check(" a"))
        assertEquals(Problem.EDGE_WHITESPACE, NameValidator.check("a "))
        assertEquals(Problem.EDGE_WHITESPACE, NameValidator.check("a."))
    }

    @Test
    fun rejectsBidiSpoofing() {
        val spoof = "invoice\u202Efdp.apk"
        assertEquals(Problem.DECEPTIVE, NameValidator.check(spoof))
        assertTrue(NameValidator.isDeceptive(spoof))
        assertEquals("invoice\uFFFDfdp.apk", NameValidator.displaySafe(spoof))
        assertFalse(NameValidator.isDeceptive("invoice.pdf"))
    }

    @Test
    fun rejectsForbiddenCharsAndOverlongNames() {
        assertEquals(Problem.FORBIDDEN_CHAR, NameValidator.check("a:b"))
        assertEquals(Problem.FORBIDDEN_CHAR, NameValidator.check("what?"))
        assertNull(NameValidator.check("a".repeat(255)))
        assertEquals(Problem.TOO_LONG, NameValidator.check("a".repeat(256)))
        // 128 two-byte characters are 256 bytes.
        assertEquals(Problem.TOO_LONG, NameValidator.check("ä".repeat(128)))
    }

    @Test
    fun sanitizeAlwaysYieldsValidNames() {
        val hostile = listOf(
            "", ".", "..", "   ", "../../x", "a\u0000b", "inv\u202Efdp.apk",
            "a:b*c?", "trailing. ", "ä".repeat(400), "😀".repeat(200), "\u202E",
        )
        for (name in hostile) {
            val clean = NameValidator.sanitize(name)
            assertNull("sanitize($name) -> $clean", NameValidator.check(clean))
        }
        assertEquals("notes.txt", NameValidator.sanitize("notes.txt"))
    }
}
