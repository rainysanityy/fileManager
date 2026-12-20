// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.data

import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Blocking storage primitives. Implementations may throw IOException or any
 * RuntimeException; DocumentRepository normalises both.
 */
internal interface Backend {
    fun list(volume: Volume, parentId: String, showHidden: Boolean): List<DocEntry>

    /** Creates a new, empty entry and returns its ID. Must never overwrite an existing entry. */
    fun create(volume: Volume, parentId: String, name: String, mimeType: String, directory: Boolean): String

    fun rename(entry: DocEntry, newName: String)

    /** Deletes the entry, recursively for directories. */
    fun delete(volume: Volume, id: String)

    /** Fast move inside one volume. Returns false when the caller must fall back to copy + delete. */
    fun move(entry: DocEntry, sourceParentId: String, destParentId: String): Boolean

    fun openInput(entry: DocEntry): InputStream

    fun openOutput(volume: Volume, id: String): Sink

    /** A content:// URI for handing this one entry to another app. */
    fun shareUri(entry: DocEntry): Uri
}

/**
 * Destination of a write. [finish] must be called after the last byte: it
 * completes the file and forces it to stable storage. Closing without finish
 * means the write was aborted.
 */
internal interface Sink : Closeable {
    val stream: OutputStream
    fun finish()
}

/** Sink over a plain file descriptor (SAF documents and local files). */
internal class FdSink(private val pfd: ParcelFileDescriptor) : Sink {
    private val out = FileOutputStream(pfd.fileDescriptor)
    override val stream: OutputStream get() = out

    override fun finish() {
        out.flush()
        try {
            pfd.fileDescriptor.sync()
        } catch (e: IOException) {
            // Pipe-backed providers cannot sync; best effort.
        }
    }

    override fun close() {
        try {
            out.close()
        } finally {
            pfd.close()
        }
    }
}

internal const val OCTET_STREAM = "application/octet-stream"
internal const val MAX_ENTRIES = 50_000
internal const val MAX_DEPTH = 64
