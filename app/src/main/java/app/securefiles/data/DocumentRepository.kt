package app.securefiles.data

import android.content.Context
import android.net.Uri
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
 * Single entry point for all file access.
 *
 * Two backends sit behind it: the Storage Access Framework (always available,
 * limited to granted folders) and direct file access (only with the opt-in
 * "all files access"). Rules that hold for both:
 *  * Names from listings are untrusted and sanitised before they are reused.
 *  * Every failure, including arbitrary RuntimeExceptions thrown by a foreign
 *    DocumentsProvider, surfaces as IOException (see [guard]).
 *  * Destructive steps happen last: a move deletes the source only after the
 *    copy has been written and synced. Nothing is ever overwritten.
 */
class DocumentRepository(context: Context) {

    private val saf = SafBackend(context)
    private val local = LocalBackend(context)

    private fun backend(volume: Volume): Backend = when (volume) {
        is Volume.Saf -> saf
        is Volume.Local -> local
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

    // -------------------------------------------------------------- listing

    suspend fun list(volume: Volume, parentId: String, showHidden: Boolean): List<DocEntry> =
        withContext(Dispatchers.IO) {
            guard { backend(volume).list(volume, parentId, showHidden) }.sortedWith(
                compareByDescending<DocEntry> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
            )
        }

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
        val to = backend(destVolume)
        // The source name is untrusted: never reuse it unchecked.
        val safeName = NameValidator.sanitize(source.name)

        if (source.isDirectory) {
            // Snapshot the children before creating the copy, so that duplicating a
            // folder next to itself can never start consuming its own output.
            val children = guard { from.list(source.volume, source.documentId, showHidden = true) }
            val newDirId = guard { to.create(destVolume, destParentId, safeName, OCTET_STREAM, directory = true) }
            for (child in children) copyRecursive(child, destVolume, newDirId, depth + 1, onItem)
            return
        }

        if (source.isVirtual) throw IOException("virtual documents cannot be copied")
        onItem(source.name)
        val mime = source.mimeType.ifBlank { OCTET_STREAM }
        val targetId = guard { to.create(destVolume, destParentId, safeName, mime, directory = false) }
        try {
            guard {
                to.openOutput(destVolume, targetId).use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).use { out ->
                        from.openInput(source).use { input ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                            }
                        }
                        out.flush()
                        // Durability: the bytes must be on stable storage before a move
                        // deletes the original. Pipe-backed providers cannot sync.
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
                to.delete(destVolume, targetId)
            } catch (cleanup: Exception) {
                // Nothing more we can do.
            }
            throw e
        }
    }

    // ------------------------------------------------------- hashing, sharing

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

    /** content:// URI for handing exactly this file to another app. */
    fun shareUri(entry: DocEntry): Uri {
        if (entry.isDirectory || entry.isVirtual) throw IOException("not a regular file")
        return guard { backend(entry.volume).shareUri(entry) }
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
    }
}
