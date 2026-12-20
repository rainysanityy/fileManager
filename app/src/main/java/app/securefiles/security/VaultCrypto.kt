// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * File and name encryption of the vault. Pure JVM code, covered by unit tests.
 *
 * File format (version 1):
 *
 *     "SFV1" | salt (16 bytes) | chunk 0 | chunk 1 | ... | last chunk
 *
 * The per-file key is HKDF-SHA256(master key, salt, "file"), so no two files
 * share a key. The plaintext is split into 64 KiB chunks, each sealed with
 * AES-256-GCM. The nonce is `7 zero bytes | chunk counter (4, big endian) |
 * last flag (1)`. Because position and finality are part of the nonce,
 * reordering, dropping, duplicating or truncating chunks fails authentication.
 * Nothing is ever released from a chunk that did not verify.
 */
object VaultCrypto {

    const val CHUNK_SIZE = 64 * 1024
    const val TAG_SIZE = 16
    const val SALT_SIZE = 16
    const val KEY_SIZE = 32
    private val MAGIC = byteArrayOf('S'.code.toByte(), 'F'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())
    const val HEADER_SIZE = 4 + SALT_SIZE
    private const val NAME_NONCE_SIZE = 12
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val random = SecureRandom()

    fun newMasterKey(): ByteArray = ByteArray(KEY_SIZE).also(random::nextBytes)

    fun randomId(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    /** HKDF-SHA256 (RFC 5869) with a single output block, i.e. 32 bytes. */
    fun hkdf(key: ByteArray, salt: ByteArray, info: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(KEY_SIZE) else salt, "HmacSHA256"))
        val pseudoRandomKey = mac.doFinal(key)
        mac.init(SecretKeySpec(pseudoRandomKey, "HmacSHA256"))
        mac.update(info.toByteArray(Charsets.UTF_8))
        mac.update(1.toByte())
        return mac.doFinal()
    }

    private fun chunkNonce(counter: Int, last: Boolean): ByteArray {
        val nonce = ByteArray(12)
        nonce[7] = (counter ushr 24).toByte()
        nonce[8] = (counter ushr 16).toByte()
        nonce[9] = (counter ushr 8).toByte()
        nonce[10] = counter.toByte()
        nonce[11] = if (last) 1 else 0
        return nonce
    }

    /** Plaintext length of an encrypted file of [cipherSize] bytes, or -1 if it cannot be valid. */
    fun plaintextSize(cipherSize: Long): Long {
        val body = cipherSize - HEADER_SIZE
        if (body < TAG_SIZE) return -1
        val fullChunk = (CHUNK_SIZE + TAG_SIZE).toLong()
        val chunks = (body + fullChunk - 1) / fullChunk
        return body - chunks * TAG_SIZE
    }

    // ------------------------------------------------------------------ files

    /**
     * Encrypting stream. [Encryptor.finish] seals the last chunk; a stream that
     * is closed without finish leaves a file that fails to decrypt, so an
     * aborted write can never pass for a complete one.
     */
    class Encryptor(masterKey: ByteArray, private val out: OutputStream) : OutputStream() {
        private val key: SecretKeySpec
        private val buffer = ByteArray(CHUNK_SIZE)
        private var filled = 0
        private var counter = 0
        private var finished = false

        init {
            val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
            key = SecretKeySpec(hkdf(masterKey, salt, "file"), "AES")
            out.write(MAGIC)
            out.write(salt)
        }

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (finished) throw IOException("stream already finished")
            var offset = off
            var remaining = len
            while (remaining > 0) {
                // A full buffer is only sealed once more data arrives, so the
                // final chunk can still be marked as final.
                if (filled == CHUNK_SIZE) seal(last = false)
                val n = minOf(remaining, CHUNK_SIZE - filled)
                System.arraycopy(b, offset, buffer, filled, n)
                filled += n
                offset += n
                remaining -= n
            }
        }

        private fun seal(last: Boolean) {
            if (counter == Int.MAX_VALUE) throw IOException("file too large")
            try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_SIZE * 8, chunkNonce(counter, last)))
                out.write(cipher.doFinal(buffer, 0, filled))
            } catch (e: GeneralSecurityException) {
                throw IOException("encryption failed", e)
            }
            counter++
            filled = 0
        }

        /** Seals the final chunk and flushes. Must be called exactly once for a valid file. */
        fun finish() {
            if (finished) return
            seal(last = true)
            finished = true
            buffer.fill(0)
            out.flush()
        }

        override fun flush() = out.flush()

        override fun close() {
            buffer.fill(0)
            out.close()
        }
    }

    /** Decrypting stream. Fails with IOException on any corruption or truncation. */
    class Decryptor(masterKey: ByteArray, private val input: InputStream) : InputStream() {
        private val key: SecretKeySpec
        private var current = ByteArray(0)
        private var position = 0
        private var next: ByteArray?
        private var counter = 0

        init {
            val header = ByteArray(HEADER_SIZE)
            if (readFully(header) != HEADER_SIZE || !header.copyOf(4).contentEquals(MAGIC)) {
                throw IOException("not a vault file")
            }
            key = SecretKeySpec(hkdf(masterKey, header.copyOfRange(4, HEADER_SIZE), "file"), "AES")
            next = readChunk() ?: throw IOException("vault file is truncated")
        }

        private fun readFully(target: ByteArray): Int {
            var total = 0
            while (total < target.size) {
                val n = input.read(target, total, target.size - total)
                if (n < 0) break
                total += n
            }
            return total
        }

        private fun readChunk(): ByteArray? {
            val buffer = ByteArray(CHUNK_SIZE + TAG_SIZE)
            val n = readFully(buffer)
            return when {
                n == 0 -> null
                n == buffer.size -> buffer
                else -> buffer.copyOf(n)
            }
        }

        /** Decrypts the next chunk into [current]. Returns false at the end of the file. */
        private fun advance(): Boolean {
            val chunk = next ?: return false
            // Whether this is the last chunk is decided by looking ahead, then
            // enforced cryptographically through the nonce.
            val following = readChunk()
            if (counter == Int.MAX_VALUE) throw IOException("file too large")
            current = try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    key,
                    GCMParameterSpec(TAG_SIZE * 8, chunkNonce(counter, last = following == null)),
                )
                cipher.doFinal(chunk)
            } catch (e: GeneralSecurityException) {
                throw IOException("vault file is corrupt", e)
            }
            counter++
            position = 0
            next = following
            return true
        }

        override fun read(): Int {
            while (position == current.size) if (!advance()) return -1
            return current[position++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (position == current.size) if (!advance()) return -1
            val n = minOf(len, current.size - position)
            System.arraycopy(current, position, b, off, n)
            position += n
            return n
        }

        override fun close() {
            current.fill(0)
            input.close()
        }
    }

    // ------------------------------------------------------------------ names

    private fun nameKey(masterKey: ByteArray) = SecretKeySpec(hkdf(masterKey, ByteArray(0), "names"), "AES")

    /** Encrypts a file name. The entry's on-disk ID is bound as associated data. */
    fun encryptName(masterKey: ByteArray, id: String, name: String): ByteArray = try {
        val nonce = ByteArray(NAME_NONCE_SIZE).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, nameKey(masterKey), GCMParameterSpec(TAG_SIZE * 8, nonce))
        cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
        nonce + cipher.doFinal(name.toByteArray(Charsets.UTF_8))
    } catch (e: GeneralSecurityException) {
        throw IOException("encryption failed", e)
    }

    fun decryptName(masterKey: ByteArray, id: String, blob: ByteArray): String = try {
        if (blob.size < NAME_NONCE_SIZE + TAG_SIZE) throw IOException("name record too short")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            nameKey(masterKey),
            GCMParameterSpec(TAG_SIZE * 8, blob, 0, NAME_NONCE_SIZE),
        )
        cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
        String(cipher.doFinal(blob, NAME_NONCE_SIZE, blob.size - NAME_NONCE_SIZE), Charsets.UTF_8)
    } catch (e: GeneralSecurityException) {
        throw IOException("name record is corrupt", e)
    }
}
