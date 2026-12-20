package app.securefiles.data

import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

/** A directory tree the user explicitly granted through the system picker. */
data class RootEntry(
    val treeUri: Uri,
    val rootDocumentId: String,
    val name: String,
    /** Authority of the backing DocumentsProvider, shown to the user for transparency. */
    val authority: String,
    val writable: Boolean,
)

/**
 * One document inside a granted tree.
 *
 * Every field originates from a DocumentsProvider, i.e. from another app, and
 * must be treated as untrusted input: it is only ever displayed or handed back
 * to the same provider, never interpreted as a file system path.
 */
data class DocEntry(
    val treeUri: Uri,
    val documentId: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val lastModified: Long,
    val flags: Int,
) {
    val isDirectory: Boolean get() = mimeType == Document.MIME_TYPE_DIR
    val isVirtual: Boolean get() = flags and Document.FLAG_VIRTUAL_DOCUMENT != 0
    val uri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    fun supports(flag: Int): Boolean = flags and flag != 0
}
