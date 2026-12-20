// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import java.io.IOException
import java.io.InputStream

/**
 * Defences for unpacking untrusted archives. Pure JVM code, unit tested.
 *
 *  * Zip Slip: entry names are split into components; "..", absolute paths and
 *    drive prefixes reject the archive, every component is sanitised.
 *  * Zip bombs: caps on entry count, on total unpacked size and on the ratio
 *    of unpacked to actually consumed compressed bytes.
 */
class ZipGuard(
    private val maxEntries: Int = 20_000,
    private val maxTotalBytes: Long = 8L * 1024 * 1024 * 1024,
    private val maxRatio: Long = 200,
    private val ratioSlack: Long = 16L * 1024 * 1024,
) {
    private var entries = 0
    private var written = 0L

    fun countEntry() {
        if (++entries > maxEntries) throw IOException("archive has too many entries")
    }

    /** Call after writing [bytes] unpacked bytes, with the compressed bytes consumed so far. */
    fun onBytes(bytes: Int, compressedConsumed: Long) {
        written += bytes
        if (written > maxTotalBytes) throw IOException("archive unpacks to too much data")
        if (written > compressedConsumed * maxRatio + ratioSlack) {
            throw IOException("archive compression ratio is suspicious")
        }
    }

    /** Counts the bytes read from the raw archive, i.e. the compressed side. */
    class CountingInputStream(private val input: InputStream) : InputStream() {
        var count = 0L
            private set

        override fun read(): Int = input.read().also { if (it >= 0) count++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            input.read(b, off, len).also { if (it > 0) count += it }

        override fun close() = input.close()
    }

    companion object {
        const val MAX_DEPTH = 32

        /**
         * Turns an archive entry name into safe path components, or returns null
         * when the name tries to leave the extraction directory.
         */
        fun safeSegments(entryName: String): List<String>? {
            if (entryName.indexOf('\u0000') >= 0) return null
            if (entryName.startsWith("/") || entryName.startsWith("\\")) return null
            if (entryName.length >= 2 && entryName[1] == ':' && entryName[0].isLetter()) return null
            val segments = ArrayList<String>()
            for (raw in entryName.split('/', '\\')) {
                when (raw) {
                    "", "." -> Unit
                    ".." -> return null
                    else -> segments += NameValidator.sanitize(raw)
                }
            }
            if (segments.size > MAX_DEPTH) return null
            return segments
        }
    }
}
