// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import app.securefiles.security.TypeSniffer.Kind
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Lossless removal of metadata from JPEG and PNG images: the pixels are not
 * re-encoded, only the metadata containers are left out. Pure JVM, unit tested.
 *
 * JPEG: drops EXIF (location, device, time, embedded thumbnail), XMP, IPTC,
 * comments, maker and vendor segments, and everything after the end-of-image
 * marker (appended motion-photo videos, secondary images). Kept are the JFIF
 * header, the ICC colour profile, the Adobe colour transform marker and, as a
 * freshly written minimal EXIF block, the orientation, so the picture does not
 * turn on its side.
 *
 * PNG: drops text chunks, EXIF, the timestamp and anything after IEND.
 */
object MetadataStripper {

    fun supports(kind: Kind?): Boolean = kind == Kind.JPEG || kind == Kind.PNG

    fun strip(kind: Kind, input: InputStream, output: OutputStream) {
        when (kind) {
            Kind.JPEG -> stripJpeg(DataInputStream(input), output)
            Kind.PNG -> stripPng(DataInputStream(input), output)
            else -> throw IOException("unsupported type")
        }
        output.flush()
    }

    // ------------------------------------------------------------------- JPEG

    private const val SOI = 0xD8
    private const val EOI = 0xD9
    private const val SOS = 0xDA
    private const val APP0 = 0xE0
    private const val APP1 = 0xE1
    private const val APP2 = 0xE2
    private const val APP14 = 0xEE
    private const val COM = 0xFE
    private const val MAX_HEADER_BYTES = 16 * 1024 * 1024

    private fun ByteArray.startsWithAscii(text: String): Boolean {
        if (size < text.length) return false
        for (i in text.indices) if (this[i] != text[i].code.toByte()) return false
        return true
    }

    private fun isStandalone(marker: Int) = marker == 0x01 || marker in 0xD0..0xD7

    private fun keepSegment(marker: Int, payload: ByteArray): Boolean = when {
        marker == APP2 -> payload.startsWithAscii("ICC_PROFILE\u0000")
        marker == APP14 -> payload.startsWithAscii("Adobe")
        marker in APP0..0xEF -> false
        marker == COM -> false
        else -> true // tables, frame headers, restart interval, ...
    }

    private fun segment(marker: Int, payload: ByteArray): ByteArray {
        val length = payload.size + 2
        val out = ByteArray(payload.size + 4)
        out[0] = 0xFF.toByte()
        out[1] = marker.toByte()
        out[2] = (length ushr 8).toByte()
        out[3] = length.toByte()
        System.arraycopy(payload, 0, out, 4, payload.size)
        return out
    }

    private fun readMarker(input: DataInputStream): Int {
        if (input.readUnsignedByte() != 0xFF) throw IOException("malformed JPEG")
        var marker = input.readUnsignedByte()
        while (marker == 0xFF) marker = input.readUnsignedByte() // fill bytes
        return marker
    }

    private fun readPayload(input: DataInputStream): ByteArray {
        val length = input.readUnsignedShort()
        if (length < 2) throw IOException("malformed JPEG")
        return ByteArray(length - 2).also(input::readFully)
    }

    /** Reads the EXIF orientation (1..8) from an APP1 payload, or 0 if absent or unreadable. */
    internal fun parseOrientation(payload: ByteArray): Int {
        val tiff = 6 // after "Exif\0\0"
        if (payload.size < tiff + 8) return 0
        val little = when {
            payload[tiff] == 'I'.code.toByte() && payload[tiff + 1] == 'I'.code.toByte() -> true
            payload[tiff] == 'M'.code.toByte() && payload[tiff + 1] == 'M'.code.toByte() -> false
            else -> return 0
        }
        fun u8(at: Int) = payload[at].toInt() and 0xFF
        fun u16(at: Int) = if (little) u8(at) or (u8(at + 1) shl 8) else (u8(at) shl 8) or u8(at + 1)
        fun u32(at: Int): Long =
            if (little) {
                u16(at).toLong() or (u16(at + 2).toLong() shl 16)
            } else {
                (u16(at).toLong() shl 16) or u16(at + 2).toLong()
            }
        if (u16(tiff + 2) != 42) return 0
        val ifdOffset = u32(tiff + 4)
        if (ifdOffset < 8 || ifdOffset > payload.size) return 0
        val ifd = tiff + ifdOffset.toInt()
        if (ifd + 2 > payload.size) return 0
        val count = u16(ifd)
        for (i in 0 until count) {
            val entry = ifd + 2 + i * 12
            if (entry + 12 > payload.size) return 0
            if (u16(entry) == 0x0112 && u16(entry + 2) == 3) {
                val value = u16(entry + 8)
                return if (value in 1..8) value else 0
            }
        }
        return 0
    }

    /** A complete APP1 segment holding nothing but the orientation tag. */
    internal fun minimalExif(orientation: Int): ByteArray {
        val payload = byteArrayOf(
            'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0,
            'M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, // TIFF header, IFD at offset 8
            0, 1, // one entry
            0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, // Orientation, SHORT, count 1
            0, 0, 0, 0, // no further IFD
        )
        return segment(APP1, payload)
    }

    private fun stripJpeg(input: DataInputStream, out: OutputStream) {
        if (input.readUnsignedByte() != 0xFF || input.readUnsignedByte() != SOI) throw IOException("not a JPEG")

        // Phase 1: everything before the first scan is small; collect and filter it.
        val kept = ArrayList<ByteArray>()
        var keptBytes = 0
        var jfif: ByteArray? = null
        var orientation = 0
        var reachedScan = false
        while (!reachedScan) {
            val marker = readMarker(input)
            when {
                marker == SOS -> reachedScan = true
                marker == EOI -> {
                    out.write(byteArrayOf(0xFF.toByte(), SOI.toByte()))
                    for (s in kept) out.write(s)
                    out.write(byteArrayOf(0xFF.toByte(), EOI.toByte()))
                    return
                }
                isStandalone(marker) -> kept += byteArrayOf(0xFF.toByte(), marker.toByte())
                else -> {
                    val payload = readPayload(input)
                    when {
                        marker == APP0 && payload.startsWithAscii("JFIF\u0000") -> {
                            if (jfif == null) jfif = segment(marker, payload)
                        }
                        marker == APP1 && payload.startsWithAscii("Exif\u0000\u0000") -> {
                            if (orientation == 0) orientation = parseOrientation(payload)
                        }
                        keepSegment(marker, payload) -> {
                            keptBytes += payload.size
                            if (keptBytes > MAX_HEADER_BYTES) throw IOException("JPEG header too large")
                            kept += segment(marker, payload)
                        }
                    }
                }
            }
        }

        out.write(byteArrayOf(0xFF.toByte(), SOI.toByte()))
        jfif?.let(out::write)
        if (orientation in 2..8) out.write(minimalExif(orientation))
        for (s in kept) out.write(s)
        out.write(segment(SOS, readPayload(input)))

        // Phase 2: entropy-coded data, streamed. Markers inside it are either
        // byte stuffing / restart markers (copied) or real segments (filtered).
        while (true) {
            val b = input.readUnsignedByte()
            if (b != 0xFF) {
                out.write(b)
                continue
            }
            var marker = input.readUnsignedByte()
            while (marker == 0xFF) marker = input.readUnsignedByte()
            when {
                marker == 0x00 || marker in 0xD0..0xD7 -> {
                    out.write(0xFF)
                    out.write(marker)
                }
                marker == EOI -> {
                    out.write(0xFF)
                    out.write(EOI)
                    return // anything after the end-of-image marker is dropped
                }
                else -> {
                    val payload = readPayload(input)
                    if (marker == SOS || keepSegment(marker, payload)) out.write(segment(marker, payload))
                }
            }
        }
    }

    // -------------------------------------------------------------------- PNG

    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val PNG_DROPPED = setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")

    private fun stripPng(input: DataInputStream, out: OutputStream) {
        val signature = ByteArray(8).also(input::readFully)
        if (!signature.contentEquals(PNG_SIGNATURE)) throw IOException("not a PNG")
        out.write(signature)
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val length = input.readInt()
            if (length < 0) throw IOException("malformed PNG")
            val typeBytes = ByteArray(4).also(input::readFully)
            val type = String(typeBytes, Charsets.ISO_8859_1)
            val keep = type !in PNG_DROPPED
            if (keep) {
                out.write(length ushr 24)
                out.write(length ushr 16)
                out.write(length ushr 8)
                out.write(length)
                out.write(typeBytes)
            }
            var remaining = length.toLong() + 4 // data + CRC
            while (remaining > 0) {
                val n = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                if (n < 0) throw IOException("truncated PNG")
                if (keep) out.write(buffer, 0, n)
                remaining -= n
            }
            if (type == "IEND") return // anything after the image is dropped
        }
    }
}
