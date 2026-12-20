package app.securefiles.data

import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.InputStream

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

    fun openOutput(volume: Volume, id: String): ParcelFileDescriptor

    /** A content:// URI for handing this one entry to another app. */
    fun shareUri(entry: DocEntry): Uri
}

internal const val OCTET_STREAM = "application/octet-stream"
internal const val MAX_ENTRIES = 50_000
internal const val MAX_DEPTH = 64
