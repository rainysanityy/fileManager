package app.securefiles.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract.Document
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import app.securefiles.security.PathGuard
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

/**
 * Direct file backend, active only while the user has granted "all files
 * access" (MANAGE_EXTERNAL_STORAGE) in the system settings.
 *
 * This is the one place in the app that handles real paths, so:
 *  * every ID is canonicalised and confined to a currently mounted volume
 *    reported by StorageManager (PathGuard) before it is touched,
 *  * symbolic links are neither listed nor followed,
 *  * creating, renaming and moving never replace an existing entry.
 */
internal class LocalBackend(context: Context) : Backend {

    private val appContext = context.applicationContext
    private val storage: StorageManager = appContext.getSystemService(StorageManager::class.java)
    private val authority = appContext.packageName + ".files"

    fun hasAccess(): Boolean = Environment.isExternalStorageManager()

    fun roots(): List<RootEntry> {
        if (!hasAccess()) return emptyList()
        return storage.storageVolumes.mapNotNull { v ->
            val mounted = v.state == Environment.MEDIA_MOUNTED
            if (!mounted && v.state != Environment.MEDIA_MOUNTED_READ_ONLY) return@mapNotNull null
            val path = try {
                v.directory?.canonicalPath
            } catch (e: IOException) {
                null
            } ?: return@mapNotNull null
            val stat = try {
                StatFs(path)
            } catch (e: IllegalArgumentException) {
                null
            }
            RootEntry(
                volume = Volume.Local(path),
                rootDocumentId = path,
                name = v.getDescription(appContext) ?: path,
                detail = path,
                writable = mounted,
                totalBytes = stat?.totalBytes ?: -1,
                freeBytes = stat?.availableBytes ?: -1,
            )
        }
    }

    /** The volume root, but only if access is still granted and the volume is still mounted. */
    private fun root(volume: Volume): File {
        val rootPath = (volume as Volume.Local).rootPath
        if (roots().none { it.rootDocumentId == rootPath }) throw IOException("volume not available")
        return File(rootPath)
    }

    private fun file(volume: Volume, id: String): File = PathGuard.confine(root(volume), id)

    private fun isLink(file: File): Boolean = Files.isSymbolicLink(file.toPath())

    private fun mimeOf(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension.isEmpty()) return OCTET_STREAM
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: OCTET_STREAM
    }

    override fun list(volume: Volume, parentId: String, showHidden: Boolean): List<DocEntry> {
        val dir = file(volume, parentId)
        // null also covers directories Android keeps private (Android/data, Android/obb).
        val children = dir.listFiles() ?: throw IOException("cannot list directory")
        val result = ArrayList<DocEntry>()
        for (child in children) {
            if (result.size >= MAX_ENTRIES) break
            if (!showHidden && child.name.startsWith(".")) continue
            if (isLink(child)) continue
            val directory = child.isDirectory
            result += DocEntry(
                volume = volume,
                documentId = child.path,
                name = child.name,
                mimeType = if (directory) Document.MIME_TYPE_DIR else mimeOf(child.name),
                size = if (directory) -1L else child.length(),
                lastModified = child.lastModified(),
                flags = 0,
            )
        }
        return result
    }

    override fun create(volume: Volume, parentId: String, name: String, mimeType: String, directory: Boolean): String {
        val parent = file(volume, parentId)
        for (attempt in 0..MAX_NAME_ATTEMPTS) {
            val candidate = PathGuard.child(parent, if (attempt == 0) name else PathGuard.numbered(name, attempt))
            // mkdir and createNewFile are atomic and fail on an existing entry.
            val created = if (directory) candidate.mkdir() else candidate.createNewFile()
            if (created) return candidate.path
            if (!candidate.exists()) throw IOException("create failed")
        }
        throw IOException("no free name")
    }

    override fun rename(entry: DocEntry, newName: String) {
        val source = file(entry.volume, entry.documentId)
        val parent = source.parentFile ?: throw IOException("no parent")
        if (source == root(entry.volume)) throw IOException("cannot rename a volume")
        val target = PathGuard.child(parent, newName)
        // rename(2) would silently replace an existing file, so refuse up front.
        if (target.exists()) throw IOException("target exists")
        if (!source.renameTo(target)) throw IOException("rename failed")
    }

    override fun delete(volume: Volume, id: String) {
        val target = file(volume, id)
        if (target == root(volume)) throw IOException("cannot delete a volume")
        deleteRecursive(target, 0)
    }

    private fun deleteRecursive(target: File, depth: Int) {
        if (depth > MAX_DEPTH) throw IOException("directory nesting too deep")
        // A link is removed as a link; its target is never descended into.
        if (!isLink(target) && target.isDirectory) {
            val children = target.listFiles() ?: throw IOException("cannot list directory")
            for (child in children) deleteRecursive(child, depth + 1)
        }
        if (!target.delete()) throw IOException("delete failed")
    }

    override fun move(entry: DocEntry, sourceParentId: String, destParentId: String): Boolean {
        val source = file(entry.volume, entry.documentId)
        if (source == root(entry.volume)) return false
        val target = File(file(entry.volume, destParentId), source.name)
        // An existing target means "fall back to copy", which picks a fresh name.
        if (target.exists()) return false
        return source.renameTo(target)
    }

    override fun openInput(entry: DocEntry): InputStream = FileInputStream(file(entry.volume, entry.documentId))

    override fun openOutput(volume: Volume, id: String): ParcelFileDescriptor = ParcelFileDescriptor.open(
        file(volume, id),
        ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE,
    )

    /** file:// URIs are never exposed; the non-exported FileProvider issues a per-file content:// URI. */
    override fun shareUri(entry: DocEntry): Uri =
        FileProvider.getUriForFile(appContext, authority, file(entry.volume, entry.documentId))

    private companion object {
        const val MAX_NAME_ATTEMPTS = 999
    }
}
