// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import app.securefiles.security.ApkInspector
import app.securefiles.security.ApkReport
import app.securefiles.security.MetadataStripper
import app.securefiles.security.NameValidator
import app.securefiles.security.TypeSniffer
import app.securefiles.security.VaultCrypto
import app.securefiles.security.ZipGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/**
 * Single entry point for all file access.
 *
 * Three backends sit behind it: the Storage Access Framework (granted
 * folders), direct file access (opt-in "all files access") and the encrypted
 * vault. Rules that hold for all of them:
 *  * Names from listings and archives are untrusted and sanitised before reuse.
 *  * Every failure, including arbitrary RuntimeExceptions thrown by a foreign
 *    DocumentsProvider, surfaces as IOException (see [guard]).
 *  * Destructive steps happen last: a move deletes the source only after the
 *    copy has been written and synced. Nothing is ever overwritten.
 */
class DocumentRepository(context: Context) {

    private val appContext = context.applicationContext
    private val saf = SafBackend(appContext)
    private val local = LocalBackend(appContext)
    private val vault = VaultBackend(appContext)

    private val authority = appContext.packageName + ".files"
    private val sharedDir = File(appContext.cacheDir, "shared")
    private val inspectDir = File(appContext.cacheDir, "inspect")

    private fun backend(volume: Volume): Backend = when (volume) {
        is Volume.Saf -> saf
        is Volume.Local -> local
        Volume.Vault -> vault
    }

    // ---------------------------------------------------------------- roots

    fun hasAllFilesAccess(): Boolean = local.hasAccess()

    fun takeRoot(uri: Uri): Boolean = saf.takeRoot(uri)

    fun releaseRoot(volume: Volume) {
        if (volume is Volume.Saf) saf.releaseRoot(volume.treeUri)
    }

    /** Whole volumes first (if all files access is granted), then the granted folders. */
    suspend fun roots(): List<RootEntry> = withContext(Dispatchers.IO) {
        val volumes = try {
            local.roots()
        } catch (e: RuntimeException) {
            emptyList()
        }
        volumes + saf.roots().sortedBy { it.name.lowercase() }
    }

    /** Shortcuts to the standard folders (Downloads, Documents, ...); empty without all files access. */
    suspend fun quickFolders(): List<QuickFolder> = withContext(Dispatchers.IO) {
        try {
            guard { local.quickFolders() }
        } catch (e: IOException) {
            emptyList()
        }
    }

    // ---------------------------------------------------------------- vault

    val isVaultInitialized: Boolean get() = vault.isInitialized()
    val isVaultUnlocked: Boolean get() = vault.isUnlocked

    /** Requires that the user authenticated within the keystore's time window. */
    suspend fun unlockVault(): Unit = withContext(Dispatchers.IO) { guard { vault.unlock() } }

    fun lockVault() = vault.lock()

    // ---------------------------------------------------------------- trash

    suspend fun trash(entry: DocEntry): Unit = withContext(Dispatchers.IO) {
        if (entry.volume !is Volume.Local) throw IOException("trash is only available on local volumes")
        guard { local.trash(entry.volume, entry.documentId) }
    }

    suspend fun trashItems(): List<TrashItem> = withContext(Dispatchers.IO) {
        try {
            guard { local.trashItems() }
        } catch (e: IOException) {
            emptyList()
        }
    }

    suspend fun restore(item: TrashItem): Unit = withContext(Dispatchers.IO) { guard { local.restore(item) } }

    suspend fun purge(item: TrashItem): Unit = withContext(Dispatchers.IO) { guard { local.purge(item) } }

    suspend fun purgeExpiredTrash(maxAgeMillis: Long): Unit = withContext(Dispatchers.IO) {
        try {
            guard { local.purgeExpired(maxAgeMillis) }
        } catch (e: IOException) {
            // Housekeeping only.
        }
    }

    // -------------------------------------------------------------- listing

    suspend fun list(volume: Volume, parentId: String, showHidden: Boolean): List<DocEntry> =
        withContext(Dispatchers.IO) { guard { backend(volume).list(volume, parentId, showHidden) } }

    // ------------------------------------------------------------ mutations

    suspend fun create(volume: Volume, parentId: String, name: String, directory: Boolean): Unit =
        withContext(Dispatchers.IO) {
            requireValid(name)
            guard { backend(volume).create(volume, parentId, name, OCTET_STREAM, directory) }
        }

    suspend fun rename(entry: DocEntry, newName: String): Unit = withContext(Dispatchers.IO) {
        requireValid(newName)
        guard { backend(entry.volume).rename(entry, newName) }
    }

    suspend fun delete(entry: DocEntry): Unit = withContext(Dispatchers.IO) {
        guard { backend(entry.volume).delete(entry.volume, entry.documentId) }
    }

    /**
     * Copies [source] (recursively for directories) into [destParentId], also
     * across backends. [onItem] receives the name of each file as it starts.
     */
    suspend fun copy(source: DocEntry, destVolume: Volume, destParentId: String, onItem: (String) -> Unit): Unit =
        withContext(Dispatchers.IO) {
            copyRecursive(source, destVolume, destParentId, depth = 0, onItem = onItem)
        }

    /**
     * Moves [source]. Uses the backend's fast move inside one volume; otherwise
     * copies first and removes the source only after the copy succeeded.
     */
    suspend fun move(
        source: DocEntry,
        sourceParentId: String,
        destVolume: Volume,
        destParentId: String,
        onItem: (String) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        if (source.volume == destVolume) {
            onItem(source.name)
            val moved = try {
                backend(source.volume).move(source, sourceParentId, destParentId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (moved) return@withContext
        }
        copyRecursive(source, destVolume, destParentId, depth = 0, onItem = onItem)
        delete(source)
    }

    private suspend fun copyRecursive(
        source: DocEntry,
        destVolume: Volume,
        destParentId: String,
        depth: Int,
        onItem: (String) -> Unit,
    ) {
        coroutineContext.ensureActive()
        // A hostile provider could present an endless directory chain.
        if (depth > MAX_DEPTH) throw IOException("directory nesting too deep")
        val from = backend(source.volume)
        // The source name is untrusted: never reuse it unchecked.
        val safeName = NameValidator.sanitize(source.name)

        if (source.isDirectory) {
            // Snapshot the children before creating the copy, so that duplicating a
            // folder next to itself can never start consuming its own output.
            val children = guard { from.list(source.volume, source.documentId, showHidden = true) }
            val newDirId = guard {
                backend(destVolume).create(destVolume, destParentId, safeName, OCTET_STREAM, directory = true)
            }
            for (child in children) copyRecursive(child, destVolume, newDirId, depth + 1, onItem)
            return
        }

        if (source.isVirtual) throw IOException("virtual documents cannot be copied")
        onItem(source.name)
        writeNew(destVolume, destParentId, safeName, source.mimeType.ifBlank { OCTET_STREAM }) { out ->
            from.openInput(source).use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
            }
        }
    }

    /**
     * Creates a new file and fills it through [fill]. The file is synced before
     * this returns and removed again if anything fails, so a truncated file can
     * never be mistaken for a finished one.
     */
    private suspend fun writeNew(
        volume: Volume,
        parentId: String,
        name: String,
        mimeType: String,
        fill: suspend (OutputStream) -> Unit,
    ) {
        val to = backend(volume)
        val targetId = guard { to.create(volume, parentId, name, mimeType, directory = false) }
        try {
            val sink = guard { to.openOutput(volume, targetId) }
            try {
                try {
                    fill(sink.stream)
                } catch (e: RuntimeException) {
                    throw IOException(e.javaClass.simpleName, e)
                }
                guard { sink.finish() }
            } finally {
                try {
                    sink.close()
                } catch (e: Exception) {
                    // The outcome is decided by finish(), not by close().
                }
            }
        } catch (e: Throwable) {
            try {
                to.delete(volume, targetId)
            } catch (cleanup: Exception) {
                // Nothing more we can do.
            }
            throw e
        }
    }

    // ------------------------------------------------------------------- zip

    /**
     * Unpacks [zip] into a new folder inside [destParentId]. Entry paths are
     * validated against Zip Slip and the whole run is bounded against zip
     * bombs (see [ZipGuard]). On any failure the partly unpacked folder is
     * removed again.
     */
    suspend fun extractZip(zip: DocEntry, destVolume: Volume, destParentId: String, onItem: (String) -> Unit): Unit =
        withContext(Dispatchers.IO) {
            val to = backend(destVolume)
            val folderName = NameValidator.sanitize(zip.name.substringBeforeLast('.', zip.name))
            val rootId = guard { to.create(destVolume, destParentId, folderName, OCTET_STREAM, directory = true) }
            try {
                val limits = ZipGuard()
                val directories = HashMap<String, String>()
                directories[""] = rootId

                suspend fun directoryFor(segments: List<String>): String {
                    var path = ""
                    var id = rootId
                    for (segment in segments) {
                        val parent = id
                        path = "$path/$segment"
                        id = directories[path] ?: guard {
                            to.create(destVolume, parent, segment, OCTET_STREAM, directory = true)
                        }.also { directories[path] = it }
                    }
                    return id
                }

                var seen = 0
                val raw = ZipGuard.CountingInputStream(guard { backend(zip.volume).openInput(zip) })
                ZipInputStream(BufferedInputStream(raw)).use { archive ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val entry = guard { archive.nextEntry } ?: break
                        seen++
                        limits.countEntry()
                        val segments = ZipGuard.safeSegments(entry.name)
                            ?: throw IOException("archive contains an unsafe path")
                        if (segments.isEmpty()) continue
                        if (entry.isDirectory) {
                            directoryFor(segments)
                            continue
                        }
                        val parentId = directoryFor(segments.dropLast(1))
                        onItem(segments.last())
                        writeNew(destVolume, parentId, segments.last(), OCTET_STREAM) { out ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = archive.read(buffer)
                                if (read < 0) break
                                limits.onBytes(read, raw.count)
                                out.write(buffer, 0, read)
                            }
                        }
                    }
                }
                if (seen == 0) throw IOException("not a readable zip archive")
            } catch (e: Throwable) {
                try {
                    to.delete(destVolume, rootId)
                } catch (cleanup: Exception) {
                    // Nothing more we can do.
                }
                if (e is CancellationException || e is IOException) throw e
                throw IOException(e.javaClass.simpleName, e)
            }
        }

    // ---------------------------------------------------- inspection, hashing

    /** The first bytes of a file, for type detection. */
    suspend fun head(entry: DocEntry): ByteArray = withContext(Dispatchers.IO) {
        if (entry.isDirectory || entry.isVirtual) return@withContext ByteArray(0)
        guard {
            backend(entry.volume).openInput(entry).use { input ->
                val buffer = ByteArray(TypeSniffer.HEAD_SIZE)
                var total = 0
                while (total < buffer.size) {
                    val n = input.read(buffer, total, buffer.size - total)
                    if (n < 0) break
                    total += n
                }
                buffer.copyOf(total)
            }
        }
    }

    /**
     * Reads what an installation package declares, without installing it. The
     * package is copied into the private cache for the platform parser and
     * removed again right after.
     */
    suspend fun inspectApk(entry: DocEntry): ApkReport? = withContext(Dispatchers.IO) {
        if (entry.size > MAX_APK_BYTES) return@withContext null
        inspectDir.deleteRecursively()
        if (!inspectDir.mkdirs()) throw IOException("cannot create cache directory")
        val copy = File(inspectDir, VaultCrypto.randomId() + ".apk")
        try {
            guard {
                backend(entry.volume).openInput(entry).use { input ->
                    FileOutputStream(copy).use { out ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_APK_BYTES) throw IOException("package too large to inspect")
                            out.write(buffer, 0, read)
                        }
                    }
                }
                ApkInspector.inspect(appContext, copy)
            }
        } finally {
            inspectDir.deleteRecursively()
        }
    }

    /** Streams the file through SHA-256 and returns the lowercase hex digest. */
    suspend fun sha256(entry: DocEntry): String = withContext(Dispatchers.IO) {
        if (entry.isDirectory || entry.isVirtual) throw IOException("not a regular file")
        guard {
            val digest = MessageDigest.getInstance("SHA-256")
            backend(entry.volume).openInput(entry).use { input ->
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

    // -------------------------------------------------------------- sharing

    /**
     * content:// URI for handing exactly this file to another app.
     *
     * Granted folders and local files are shared in place. A copy in the
     * private cache is made in two cases: vault files (decrypted for the
     * receiver) and images whose metadata is to be removed ([strip]). Such
     * copies are deleted by [clearTemporaryFiles].
     */
    suspend fun shareUri(entry: DocEntry, strip: TypeSniffer.Kind?): Uri = withContext(Dispatchers.IO) {
        if (entry.isDirectory || entry.isVirtual) throw IOException("not a regular file")
        if (strip == null && entry.volume != Volume.Vault) {
            return@withContext guard { backend(entry.volume).shareUri(entry) }
        }
        val dir = File(sharedDir, VaultCrypto.randomId())
        if (!dir.mkdirs()) throw IOException("cannot create cache directory")
        val target = File(dir, NameValidator.sanitize(entry.name))
        try {
            guard {
                backend(entry.volume).openInput(entry).use { input ->
                    BufferedOutputStream(FileOutputStream(target)).use { out ->
                        if (strip != null) {
                            MetadataStripper.strip(strip, BufferedInputStream(input), out)
                        } else {
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                            }
                        }
                    }
                }
                FileProvider.getUriForFile(appContext, authority, target)
            }
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** Removes decrypted and stripped copies made for sharing. */
    fun clearTemporaryFiles() {
        sharedDir.deleteRecursively()
        inspectDir.deleteRecursively()
    }

    // --------------------------------------------------------------- helpers

    private fun requireValid(name: String) {
        if (!NameValidator.isValid(name)) throw IOException("invalid name")
    }

    /**
     * Collapses every failure into IOException, so callers have exactly one
     * failure path and a misbehaving provider can never crash the app.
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
        const val BUFFER_SIZE = 64 * 1024
        const val MAX_APK_BYTES = 1024L * 1024 * 1024
    }
}
