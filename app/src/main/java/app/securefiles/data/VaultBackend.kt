// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract.Document
import android.webkit.MimeTypeMap
import app.securefiles.security.NameValidator
import app.securefiles.security.PathGuard
import app.securefiles.security.VaultCrypto
import app.securefiles.security.VaultKeystore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The encrypted vault.
 *
 * Everything lives in app-private storage, which no other app can read:
 *
 *     files/vault/key.bin          master key, wrapped by the Android Keystore
 *     files/vault/data/<id>        file content (VaultCrypto format) or a directory
 *     files/vault/data/<id>.n      the entry's real name, encrypted
 *
 * On-disk names are random 128-bit IDs, so neither contents nor names nor
 * extensions are visible in the clear. The master key exists in memory only
 * between [unlock] and [lock].
 */
internal class VaultBackend(context: Context) : Backend {

    private val base = File(context.applicationContext.filesDir, "vault")
    private val keyFile = File(base, "key.bin")
    private val data = File(base, "data")

    @Volatile
    private var masterKey: ByteArray? = null

    val isUnlocked: Boolean get() = masterKey != null

    /** True once a vault has been set up on this installation. */
    fun isInitialized(): Boolean = keyFile.isFile

    /**
     * Loads the master key, creating the vault on first use. The caller must
     * have authenticated the user within the keystore's time window.
     */
    @Synchronized
    fun unlock() {
        if (masterKey != null) return
        if (keyFile.isFile) {
            masterKey = VaultKeystore.unwrap(keyFile.readBytes())
            return
        }
        // Never mint a new key over existing ciphertext: that data would be lost silently.
        if (data.list()?.isNotEmpty() == true) throw VaultKeystore.KeyLostException()
        if (!data.isDirectory && !data.mkdirs()) throw IOException("cannot create vault")
        val fresh = VaultCrypto.newMasterKey()
        val wrapped = VaultKeystore.wrapNew(fresh)
        val temp = File(base, "key.tmp")
        FileOutputStream(temp).use {
            it.write(wrapped)
            it.fd.sync()
        }
        if (!temp.renameTo(keyFile)) throw IOException("cannot store vault key")
        masterKey = fresh
    }

    @Synchronized
    fun lock() {
        masterKey?.fill(0)
        masterKey = null
    }

    private fun key(): ByteArray = masterKey ?: throw IOException("vault is locked")

    private fun leaf(id: String) = id.substringAfterLast('/')

    /** Maps an ID to its file. IDs consist solely of random hex components, so they cannot escape. */
    private fun resolve(id: String): File {
        if (id.isEmpty()) return data
        val parts = id.split('/')
        if (parts.size > MAX_DEPTH || parts.any { !ID_PATTERN.matches(it) }) throw IOException("invalid vault id")
        return File(data, id)
    }

    private fun sidecar(file: File) = File(file.parentFile, file.name + NAME_SUFFIX)

    private fun childId(parentId: String, name: String) = if (parentId.isEmpty()) name else "$parentId/$name"

    private fun writeName(file: File, name: String) {
        val temp = File(file.parentFile, file.name + ".t")
        FileOutputStream(temp).use {
            it.write(VaultCrypto.encryptName(key(), file.name, name))
            it.fd.sync()
        }
        if (!temp.renameTo(sidecar(file))) throw IOException("cannot store name")
    }

    private fun readName(file: File): String = try {
        VaultCrypto.decryptName(key(), file.name, sidecar(file).readBytes())
    } catch (e: IOException) {
        DAMAGED_NAME
    }

    private fun mimeOf(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension.isEmpty()) return OCTET_STREAM
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: OCTET_STREAM
    }

    override fun list(volume: Volume, parentId: String, showHidden: Boolean): List<DocEntry> {
        key()
        val dir = resolve(parentId)
        val children = dir.listFiles() ?: throw IOException("cannot list vault directory")
        val result = ArrayList<DocEntry>()
        for (child in children) {
            if (!ID_PATTERN.matches(child.name)) continue // sidecars and temp files
            val name = readName(child)
            if (!showHidden && name.startsWith(".")) continue
            val directory = child.isDirectory
            result += DocEntry(
                volume = volume,
                documentId = childId(parentId, child.name),
                name = name,
                mimeType = if (directory) Document.MIME_TYPE_DIR else mimeOf(name),
                size = if (directory) -1L else VaultCrypto.plaintextSize(child.length()),
                lastModified = child.lastModified(),
                flags = 0,
            )
        }
        return result
    }

    private fun freeName(volume: Volume, parentId: String, wanted: String): String {
        val taken = list(volume, parentId, showHidden = true).map { it.name }.toSet()
        if (wanted !in taken) return wanted
        for (attempt in 1..999) {
            val candidate = PathGuard.numbered(wanted, attempt)
            if (candidate !in taken) return candidate
        }
        throw IOException("no free name")
    }

    override fun create(volume: Volume, parentId: String, name: String, mimeType: String, directory: Boolean): String {
        if (!NameValidator.isValid(name)) throw IOException("invalid name")
        val parent = resolve(parentId)
        val finalName = freeName(volume, parentId, name)
        val file = File(parent, VaultCrypto.randomId())
        writeName(file, finalName)
        if (directory) {
            if (!file.mkdir()) throw IOException("create failed")
        } else {
            // A new file is a valid, empty encrypted file from the first moment.
            FileOutputStream(file).use { out ->
                val encryptor = VaultCrypto.Encryptor(key(), out)
                encryptor.finish()
                out.fd.sync()
            }
        }
        return childId(parentId, file.name)
    }

    override fun rename(entry: DocEntry, newName: String) {
        if (!NameValidator.isValid(newName)) throw IOException("invalid name")
        val file = resolve(entry.documentId)
        if (entry.documentId.isEmpty() || !file.exists()) throw IOException("rename failed")
        val parentId = entry.documentId.substringBeforeLast('/', "")
        val taken = list(entry.volume, parentId, showHidden = true)
            .filter { it.documentId != entry.documentId }
            .map { it.name }
        if (newName in taken) throw IOException("target exists")
        writeName(file, newName)
    }

    override fun delete(volume: Volume, id: String) {
        if (id.isEmpty()) throw IOException("cannot delete the vault root")
        val file = resolve(id)
        if (!file.deleteRecursively()) throw IOException("delete failed")
        sidecar(file).delete()
    }

    override fun move(entry: DocEntry, sourceParentId: String, destParentId: String): Boolean {
        if (entry.documentId.isEmpty()) return false
        val source = resolve(entry.documentId)
        val destDir = resolve(destParentId)
        val finalName = freeName(entry.volume, destParentId, entry.name)
        val target = File(destDir, source.name)
        if (target.exists()) return false
        val oldSidecar = sidecar(source)
        if (!source.renameTo(target)) return false
        // The name record is bound to the ID, which did not change; rewrite it in the new place.
        writeName(target, finalName)
        oldSidecar.delete()
        return true
    }

    override fun openInput(entry: DocEntry): InputStream =
        VaultCrypto.Decryptor(key(), FileInputStream(resolve(entry.documentId)))

    override fun openOutput(volume: Volume, id: String): Sink {
        if (id.isEmpty()) throw IOException("invalid vault id")
        val file = FileOutputStream(resolve(id))
        val encryptor = try {
            VaultCrypto.Encryptor(key(), file)
        } catch (e: IOException) {
            file.close()
            throw e
        }
        return object : Sink {
            override val stream: OutputStream get() = encryptor

            override fun finish() {
                encryptor.finish()
                file.fd.sync()
            }

            override fun close() = encryptor.close()
        }
    }

    /** Vault files are never exposed directly; DocumentRepository exports a decrypted copy on demand. */
    override fun shareUri(entry: DocEntry): Uri = throw IOException("vault entries have no direct URI")

    private companion object {
        val ID_PATTERN = Regex("[0-9a-f]{32}")
        const val NAME_SUFFIX = ".n"
        const val DAMAGED_NAME = "\uFFFD"
    }
}
