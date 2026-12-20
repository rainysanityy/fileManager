// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.InputStream

/**
 * Storage Access Framework backend: access to exactly the directory trees the
 * user granted. Document IDs are opaque tokens that are only ever handed back
 * to the provider that issued them; no path is built or parsed here.
 */
internal class SafBackend(context: Context) : Backend {

    private val resolver: ContentResolver = context.applicationContext.contentResolver

    private fun tree(volume: Volume): Uri = (volume as Volume.Saf).treeUri
    private fun uri(volume: Volume, id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree(volume), id)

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

    fun roots(): List<RootEntry> = resolver.persistedUriPermissions
        .filter { it.isReadPermission && isAcceptableTree(it.uri) }
        .map { grant ->
            val rootId = DocumentsContract.getTreeDocumentId(grant.uri)
            RootEntry(
                volume = Volume.Saf(grant.uri),
                rootDocumentId = rootId,
                name = queryName(grant.uri, rootId) ?: rootId,
                detail = grant.uri.authority.orEmpty(),
                writable = grant.isWritePermission,
            )
        }

    private fun queryName(treeUri: Uri, documentId: String): String? = try {
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    } catch (e: Exception) {
        null // Provider uninstalled, medium ejected, ...
    }

    override fun list(volume: Volume, parentId: String, showHidden: Boolean): List<DocEntry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree(volume), parentId)
        val result = ArrayList<DocEntry>()
        val cursor = resolver.query(children, PROJECTION, null, null, null)
            ?: throw IOException("provider returned no cursor")
        cursor.use { c ->
            while (c.moveToNext() && result.size < MAX_ENTRIES) {
                if (c.isNull(0)) continue
                val name = if (c.isNull(1)) "" else c.getString(1)
                if (!showHidden && name.startsWith(".")) continue
                result += DocEntry(
                    volume = volume,
                    documentId = c.getString(0),
                    name = name,
                    mimeType = if (c.isNull(2)) OCTET_STREAM else c.getString(2),
                    size = if (c.isNull(3)) -1L else c.getLong(3),
                    lastModified = if (c.isNull(4)) 0L else c.getLong(4),
                    flags = if (c.isNull(5)) 0 else c.getInt(5),
                )
            }
        }
        return result
    }

    override fun create(volume: Volume, parentId: String, name: String, mimeType: String, directory: Boolean): String {
        val mime = if (directory) Document.MIME_TYPE_DIR else mimeType
        // On a name collision the provider picks a fresh name; it never overwrites.
        val created = DocumentsContract.createDocument(resolver, uri(volume, parentId), mime, name)
            ?: throw IOException("create failed")
        return DocumentsContract.getDocumentId(created)
    }

    override fun rename(entry: DocEntry, newName: String) {
        DocumentsContract.renameDocument(resolver, uri(entry.volume, entry.documentId), newName)
            ?: throw IOException("rename failed")
    }

    override fun delete(volume: Volume, id: String) {
        if (!DocumentsContract.deleteDocument(resolver, uri(volume, id))) throw IOException("delete failed")
    }

    override fun move(entry: DocEntry, sourceParentId: String, destParentId: String): Boolean {
        if (!entry.supports(Document.FLAG_SUPPORTS_MOVE)) return false
        return DocumentsContract.moveDocument(
            resolver,
            uri(entry.volume, entry.documentId),
            uri(entry.volume, sourceParentId),
            uri(entry.volume, destParentId),
        ) != null
    }

    override fun openInput(entry: DocEntry): InputStream =
        resolver.openInputStream(uri(entry.volume, entry.documentId)) ?: throw IOException("open failed")

    override fun openOutput(volume: Volume, id: String): Sink =
        FdSink(resolver.openFileDescriptor(uri(volume, id), "w") ?: throw IOException("open failed"))

    override fun shareUri(entry: DocEntry): Uri = uri(entry.volume, entry.documentId)

    private companion object {
        const val RW_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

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
