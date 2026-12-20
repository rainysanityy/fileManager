package app.securefiles.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.securefiles.security.NameValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * All file access of the app, exclusively through the Storage Access Framework.
 *
 * Design rules:
 *  * The app never builds or parses file system paths. Document IDs are opaque
 *    tokens that are only handed back to the provider that issued them.
 *  * A DocumentsProvider is another app. Anything it returns or throws is
 *    untrusted: results are bounded, names are sanitised before reuse and every
 *    runtime exception is normalised to [IOException] by [guard].
 *  * Destructive steps happen last: a move deletes the source only after the
 *    copy has been written and synced.
 */
class DocumentRepository(context: Context) {

    private val resolver: ContentResolver = context.applicationContext.contentResolver

    // ---------------------------------------------------------------- roots

    fun isAcceptableTree(uri: Uri): Boolean =
        uri.scheme == ContentResolver.SCHEME_CONTENT &&
            !uri.authority.isNullOrEmpty() &&
            DocumentsContract.isTreeUri(uri)

    /** Persists the grant returned by the system picker. Returns false if it is not a real tree grant. */
    fun takeRoot(uri: Uri): Boolean {
        if (!isAcceptableTree(uri)) return false
        return try {
            resolver.takePersistableUriPermission(uri, RW_FLAGS)
            true
        } catch (e: SecurityException) {
            false
        }
    }

    fun releaseRoot(uri: Uri) {
        try {
            resolver.releasePersistableUriPermission(uri, RW_FLAGS)
        } catch (e: SecurityException) {
            // Already gone; nothing to release.
        }
    }

    suspend fun roots(): List<RootEntry> = withContext(Dispatchers.IO) {
        resolver.persistedUriPermissions
            .filter { it.isReadPermission && isAcceptableTree(it.uri) }
            .map { grant ->
                val rootId = DocumentsContract.getTreeDocumentId(grant.uri)
                RootEntry(
                    treeUri = grant.uri,
                    rootDocumentId = rootId,
                    name = queryName(grant.uri, rootId) ?: rootId,
                    authority = grant.uri.authority.orEmpty(),
                    writable = grant.isWritePermission,
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    private fun queryName(treeUri: Uri, documentId: String): String? = try {
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    } catch (e: Exception) {
        null // Provider uninstalled, medium ejected, ...
    }

    // -------------------------------------------------------------- listing

    suspend fun list(treeUri: Uri, parentId: String, showHidden: Boolean): List<DocEntry> =
        withContext(Dispatchers.IO) {
            guard {
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
                val result = ArrayList<DocEntry>()
                resolver.query(children, PROJECTION, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        coroutineContext.ensureActive()
                        if (result.size >= MAX_ENTRIES) break
                        if (c.isNull(0)) continue
                        val name = if (c.isNull(1)) "" else c.getString(1)
                        if (!showHidden && name.startsWith(".")) continue
                        result += DocEntry(
                            treeUri = treeUri,
                            documentId = c.getString(0),
                            name = name,
                            mimeType = if (c.isNull(2)) OCTET_STREAM else c.getString(2),
                            size = if (c.isNull(3)) -1L else c.getLong(3),
                            lastModified = if (c.isNull(4)) 0L else c.getLong(4),
                            flags = if (c.isNull(5)) 0 else c.getInt(5),
                        )
                    }
                } ?: throw IOException("provider returned no cursor")
                result.sortedWith(
                    compareByDescending<DocEntry> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
            }
        }

    // ------------------------------------------------------------ mutations

    suspend fun create(treeUri: Uri, parentId: String, name: String, directory: Boolean): Uri =
        withContext(Dispatchers.IO) {
            requireValid(name)
            guard {
                val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
                val mime = if (directory) Document.MIME_TYPE_DIR else OCTET_STREAM
                DocumentsContract.createDocument(resolver, parent, mime, name)
                    ?: throw IOException("create failed")
            }
        }

    suspend fun rename(entry: DocEntry, newName: String): Unit = withContext(Dispatchers.IO) {
        requireValid(newName)
        guard {
            DocumentsContract.renameDocument(resolver, entry.uri, newName)
                ?: throw IOException("rename failed")
        }
    }

    suspend fun delete(entry: DocEntry): Unit = withContext(Dispatchers.IO) {
        guard {
            if (!DocumentsContract.deleteDocument(resolver, entry.uri)) throw IOException("delete failed")
        }
    }

    /**
     * Copies [source] (recursively for directories) into [destParentId].
     * [onItem] is called with the display name of each file as it starts.
     */
    suspend fun copy(source: DocEntry, destTree: Uri, destParentId: String, onItem: (String) -> Unit): Unit =
        withContext(Dispatchers.IO) {
            copyRecursive(source, destTree, destParentId, depth = 0, onItem = onItem)
        }

    /**
     * Moves [source]. Uses the provider's atomic move when both ends live in the
     * same tree; otherwise copies first and removes the source only on success.
     */
    suspend fun move(
        source: DocEntry,
        sourceParentId: String,
        destTree: Uri,
        destParentId: String,
        onItem: (String) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        if (source.treeUri == destTree && source.supports(Document.FLAG_SUPPORTS_MOVE)) {
            val moved = try {
                onItem(source.name)
                DocumentsContract.moveDocument(
                    resolver,
                    source.uri,
                    DocumentsContract.buildDocumentUriUsingTree(destTree, sourceParentId),
                    DocumentsContract.buildDocumentUriUsingTree(destTree, destParentId),
                ) != null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (moved) return@withContext
        }
        copyRecursive(source, destTree, destParentId, depth = 0, onItem = onItem)
        delete(source)
    }

    private suspend fun copyRecursive(
        source: DocEntry,
        destTree: Uri,
        destParentId: String,
        depth: Int,
        onItem: (String) -> Unit,
    ) {
        coroutineContext.ensureActive()
        // A hostile provider could present an endless directory chain.
        if (depth > MAX_DEPTH) throw IOException("directory nesting too deep")
        val destParent = DocumentsContract.buildDocumentUriUsingTree(destTree, destParentId)
        // The source name is provider-controlled: never reuse it unchecked.
        val safeName = NameValidator.sanitize(source.name)

        if (source.isDirectory) {
            val newDir = guard {
                DocumentsContract.createDocument(resolver, destParent, Document.MIME_TYPE_DIR, safeName)
                    ?: throw IOException("create failed")
            }
            val newDirId = guard { DocumentsContract.getDocumentId(newDir) }
            // Snapshot the children before writing, so copying a folder into a
            // sibling can never start consuming its own output.
            val children = list(source.treeUri, source.documentId, showHidden = true)
            for (child in children) copyRecursive(child, destTree, newDirId, depth + 1, onItem)
            return
        }

        if (source.isVirtual) throw IOException("virtual documents cannot be copied")
        onItem(source.name)
        val target = guard {
            DocumentsContract.createDocument(resolver, destParent, source.mimeType.ifBlank { OCTET_STREAM }, safeName)
                ?: throw IOException("create failed")
        }
        try {
            guard {
                val pfd = resolver.openFileDescriptor(target, "w") ?: throw IOException("open failed")
                pfd.use {
                    FileOutputStream(pfd.fileDescriptor).use { out ->
                        val input = resolver.openInputStream(source.uri) ?: throw IOException("open failed")
                        input.use {
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                            }
                        }
                        out.flush()
                        // Durability: make sure the bytes are on stable storage before a
                        // move deletes the original. Pipe-backed providers cannot sync.
                        try {
                            pfd.fileDescriptor.sync()
                        } catch (e: IOException) {
                            // Best effort.
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            // Never leave a truncated file behind that looks like a finished copy.
            try {
                DocumentsContract.deleteDocument(resolver, target)
            } catch (cleanup: Exception) {
                // Nothing more we can do.
            }
            throw e
        }
    }

    // --------------------------------------------------------------- hashing

    /** Streams the document through SHA-256 and returns the lowercase hex digest. */
    suspend fun sha256(entry: DocEntry): String = withContext(Dispatchers.IO) {
        if (entry.isDirectory || entry.isVirtual) throw IOException("not a regular file")
        guard {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = resolver.openInputStream(entry.uri) ?: throw IOException("open failed")
            input.use {
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    // --------------------------------------------------------------- helpers

    private fun requireValid(name: String) {
        if (!NameValidator.isValid(name)) throw IOException("invalid name")
    }

    /**
     * Providers run in other processes and can make our call throw anything
     * (SecurityException, IllegalArgumentException, NullPointerException, ...).
     * Collapse all of it into IOException so callers have exactly one failure
     * path and a misbehaving provider can never crash the app.
     */
    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: RuntimeException) {
        throw IOException(e.javaClass.simpleName, e)
    }

    private companion object {
        const val RW_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        const val OCTET_STREAM = "application/octet-stream"
        const val MAX_ENTRIES = 50_000
        const val MAX_DEPTH = 64
        const val BUFFER_SIZE = 64 * 1024

        val PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
        )
    }
}
