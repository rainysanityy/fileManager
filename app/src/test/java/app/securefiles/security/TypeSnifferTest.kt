// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import app.securefiles.security.TypeSniffer.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TypeSnifferTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun detectsCommonTypes() {
        assertEquals(Kind.PDF, TypeSniffer.detect("%PDF-1.7".toByteArray()))
        assertEquals(Kind.ZIP, TypeSniffer.detect(bytes(0x50, 0x4B, 0x03, 0x04, 0, 0)))
        assertEquals(Kind.PNG, TypeSniffer.detect(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertEquals(Kind.JPEG, TypeSniffer.detect(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals(Kind.ELF, TypeSniffer.detect(bytes(0x7F, 0x45, 0x4C, 0x46)))
        assertEquals(Kind.DEX, TypeSniffer.detect("dex\n039".toByteArray()))
        assertEquals(Kind.WINDOWS_EXE, TypeSniffer.detect("MZ......".toByteArray()))
        assertEquals(Kind.MP4, TypeSniffer.detect(bytes(0, 0, 0, 0x18) + "ftypmp42".toByteArray()))
        assertEquals(Kind.WEBP, TypeSniffer.detect("RIFF".toByteArray() + bytes(1, 2, 3, 4) + "WEBP".toByteArray()))
        assertNull(TypeSniffer.detect("just some text".toByteArray()))
        assertNull(TypeSniffer.detect(ByteArray(0)))
    }

    @Test
    fun flagsDisguisedFiles() {
        assertTrue(TypeSniffer.isMismatch("invoice.pdf", Kind.ZIP))
        assertTrue(TypeSniffer.isMismatch("photo.jpg", Kind.ELF))
        assertTrue(TypeSniffer.isMismatch("holiday.PNG", Kind.JPEG))
        assertTrue(TypeSniffer.isMismatch("notes.txt", Kind.DEX))
        assertTrue(TypeSniffer.isMismatch("noextension", Kind.WINDOWS_EXE))
    }

    @Test
    fun acceptsHonestFilesAndUnknownContent() {
        assertFalse(TypeSniffer.isMismatch("invoice.pdf", Kind.PDF))
        assertFalse(TypeSniffer.isMismatch("app.apk", Kind.ZIP))
        assertFalse(TypeSniffer.isMismatch("report.DOCX", Kind.ZIP))
        assertFalse(TypeSniffer.isMismatch("clip.mov", Kind.MP4))
        assertFalse(TypeSniffer.isMismatch("notes.txt", null))
        assertFalse(TypeSniffer.isMismatch("invoice.pdf", null))
        assertFalse(TypeSniffer.isMismatch("backup.bin", Kind.ZIP))
    }
}
