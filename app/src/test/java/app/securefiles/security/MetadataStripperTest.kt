// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import app.securefiles.security.TypeSniffer.Kind
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class MetadataStripperTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private fun seg(marker: Int, payload: ByteArray): ByteArray {
        val len = payload.size + 2
        return bytes(0xFF, marker, len ushr 8, len and 0xFF) + payload
    }

    /** EXIF block, little endian, with orientation plus some "private" bytes after the IFD. */
    private fun exif(orientation: Int): ByteArray =
        "Exif".toByteArray() + bytes(0, 0) +
            "II".toByteArray() + bytes(42, 0, 8, 0, 0, 0) +
            bytes(1, 0) + bytes(0x12, 0x01, 3, 0, 1, 0, 0, 0, orientation, 0, 0, 0) + bytes(0, 0, 0, 0) +
            "GPS-SECRET-52.52,13.40".toByteArray()

    private val entropy = bytes(0x11, 0x22, 0xFF, 0x00, 0x33, 0xFF, 0xD0, 0x44, 0x55)

    private fun jpeg(orientation: Int): ByteArray =
        bytes(0xFF, 0xD8) +
            seg(0xE0, "JFIF".toByteArray() + bytes(0, 1, 1, 0, 0, 1, 0, 1, 0, 0)) +
            seg(0xE1, exif(orientation)) +
            seg(0xE1, "http://ns.adobe.com/xap/1.0/".toByteArray() + bytes(0) + "XMP-SECRET".toByteArray()) +
            seg(0xE2, "ICC_PROFILE".toByteArray() + bytes(0, 1, 1) + "icc-data".toByteArray()) +
            seg(0xE2, "MPF".toByteArray() + bytes(0) + "MPF-SECRET".toByteArray()) +
            seg(0xED, "Photoshop 3.0 IPTC-SECRET".toByteArray()) +
            seg(0xFE, "COMMENT-SECRET".toByteArray()) +
            seg(0xDB, ByteArray(65) { 7 }) +
            seg(0xC0, bytes(8, 0, 1, 0, 1, 1, 1, 0x11, 0)) +
            seg(0xDA, bytes(1, 1, 0, 0, 0x3F, 0)) +
            entropy +
            bytes(0xFF, 0xD9) +
            "TRAILER-SECRET-motion-photo".toByteArray()

    private fun strip(kind: Kind, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        MetadataStripper.strip(kind, ByteArrayInputStream(data), out)
        return out.toByteArray()
    }

    private fun text(data: ByteArray) = String(data, Charsets.ISO_8859_1)

    @Test
    fun jpegLosesAllMetadataButKeepsImageData() {
        val result = strip(Kind.JPEG, jpeg(orientation = 6))
        val t = text(result)
        for (secret in listOf("GPS-SECRET", "XMP-SECRET", "MPF-SECRET", "IPTC-SECRET", "COMMENT-SECRET", "TRAILER-SECRET")) {
            assertFalse(secret, t.contains(secret))
        }
        assertTrue(t.contains("JFIF"))
        assertTrue(t.contains("icc-data"))
        assertTrue("entropy data must survive unchanged", t.contains(text(entropy)))
        assertArrayEquals(bytes(0xFF, 0xD8), result.copyOf(2))
        assertArrayEquals(bytes(0xFF, 0xD9), result.copyOfRange(result.size - 2, result.size))
    }

    @Test
    fun jpegKeepsOrientationOnly() {
        val result = strip(Kind.JPEG, jpeg(orientation = 6))
        val marker = text(result).indexOf("Exif")
        assertTrue(marker > 0)
        // The regenerated block is exactly the minimal one and parses back to the same orientation.
        val minimal = MetadataStripper.minimalExif(6)
        assertTrue(text(result).contains(text(minimal)))
        assertEquals(6, MetadataStripper.parseOrientation(minimal.copyOfRange(4, minimal.size)))
        // Upright images get no EXIF block at all.
        assertFalse(text(strip(Kind.JPEG, jpeg(orientation = 1))).contains("Exif"))
    }

    @Test
    fun strippingIsIdempotent() {
        val once = strip(Kind.JPEG, jpeg(orientation = 3))
        assertArrayEquals(once, strip(Kind.JPEG, once))
    }

    @Test
    fun malformedJpegFailsInsteadOfLeakingData() {
        for (bad in listOf(ByteArray(0), "not a jpeg".toByteArray(), jpeg(6).copyOf(40))) {
            try {
                strip(Kind.JPEG, bad)
                fail("expected IOException")
            } catch (e: IOException) {
                // expected
            }
        }
    }

    private fun chunk(type: String, data: ByteArray): ByteArray {
        val n = data.size
        return bytes(n ushr 24, n ushr 16, n ushr 8, n) + type.toByteArray() + data + bytes(1, 2, 3, 4)
    }

    @Test
    fun pngLosesTextExifAndTrailer() {
        val signature = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdr = chunk("IHDR", ByteArray(13) { 1 })
        val idat = chunk("IDAT", "pixel-data".toByteArray())
        val iend = chunk("IEND", ByteArray(0))
        val png = signature + ihdr +
            chunk("tEXt", "Author".toByteArray() + bytes(0) + "TEXT-SECRET".toByteArray()) +
            chunk("eXIf", "EXIF-SECRET".toByteArray()) +
            chunk("tIME", bytes(7, 0xEA, 12, 20, 10, 0, 0)) +
            idat + iend + "TRAILER-SECRET".toByteArray()
        val result = strip(Kind.PNG, png)
        assertArrayEquals(signature + ihdr + idat + iend, result)
    }
}
