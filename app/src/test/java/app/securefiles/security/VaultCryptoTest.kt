// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Random

class VaultCryptoTest {

    private val key = VaultCrypto.newMasterKey()

    private fun encrypt(plain: ByteArray, master: ByteArray = key, writeSize: Int = 7919): ByteArray {
        val out = ByteArrayOutputStream()
        val enc = VaultCrypto.Encryptor(master, out)
        var offset = 0
        while (offset < plain.size) {
            val n = minOf(writeSize, plain.size - offset)
            enc.write(plain, offset, n)
            offset += n
        }
        enc.finish()
        enc.close()
        return out.toByteArray()
    }

    private fun decrypt(cipher: ByteArray, master: ByteArray = key): ByteArray =
        VaultCrypto.Decryptor(master, ByteArrayInputStream(cipher)).use { it.readBytes() }

    private fun assertFails(block: () -> Unit) {
        try {
            block()
            fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
    }

    private fun data(size: Int) = ByteArray(size).also { Random(size.toLong()).nextBytes(it) }

    @Test
    fun roundTripsAcrossChunkBoundaries() {
        val c = VaultCrypto.CHUNK_SIZE
        for (size in listOf(0, 1, 15, c - 1, c, c + 1, 2 * c, 2 * c + 5, 200_000)) {
            val plain = data(size)
            val cipher = encrypt(plain)
            assertArrayEquals("size $size", plain, decrypt(cipher))
            assertEquals("size $size", size.toLong(), VaultCrypto.plaintextSize(cipher.size.toLong()))
        }
    }

    @Test
    fun ciphertextDoesNotContainPlaintext() {
        val plain = "TOP-SECRET-MARKER".repeat(100).toByteArray()
        val cipher = String(encrypt(plain), Charsets.ISO_8859_1)
        assertFalse(cipher.contains("TOP-SECRET-MARKER"))
    }

    @Test
    fun sameInputEncryptsDifferently() {
        val plain = data(1000)
        assertFalse(encrypt(plain).contentEquals(encrypt(plain)))
    }

    @Test
    fun rejectsWrongKey() {
        val cipher = encrypt(data(1000))
        assertFails { decrypt(cipher, VaultCrypto.newMasterKey()) }
    }

    @Test
    fun rejectsTampering() {
        val cipher = encrypt(data(100_000))
        for (index in listOf(0, 5, VaultCrypto.HEADER_SIZE, VaultCrypto.HEADER_SIZE + 70_000, cipher.size - 1)) {
            val bad = cipher.copyOf()
            bad[index] = (bad[index].toInt() xor 1).toByte()
            assertFails { decrypt(bad) }
        }
    }

    @Test
    fun rejectsTruncationAtAnyPoint() {
        val full = VaultCrypto.CHUNK_SIZE + VaultCrypto.TAG_SIZE
        val cipher = encrypt(data(3 * VaultCrypto.CHUNK_SIZE))
        val cuts = listOf(
            0, 3, VaultCrypto.HEADER_SIZE, VaultCrypto.HEADER_SIZE + 10,
            VaultCrypto.HEADER_SIZE + full, // exactly after chunk 0
            VaultCrypto.HEADER_SIZE + 2 * full, // exactly after chunk 1
            cipher.size - 1,
        )
        for (cut in cuts) assertFails { decrypt(cipher.copyOf(cut)) }
    }

    @Test
    fun rejectsReorderedAndAppendedChunks() {
        val full = VaultCrypto.CHUNK_SIZE + VaultCrypto.TAG_SIZE
        val h = VaultCrypto.HEADER_SIZE
        val cipher = encrypt(data(3 * VaultCrypto.CHUNK_SIZE))
        val swapped = cipher.copyOf()
        System.arraycopy(cipher, h + full, swapped, h, full)
        System.arraycopy(cipher, h, swapped, h + full, full)
        assertFails { decrypt(swapped) }
        assertFails { decrypt(cipher + cipher.copyOfRange(h, h + full)) }
    }

    @Test
    fun unfinishedStreamIsInvalid() {
        val out = ByteArrayOutputStream()
        val enc = VaultCrypto.Encryptor(key, out)
        enc.write(data(100_000))
        enc.close() // aborted: finish() never called
        assertFails { decrypt(out.toByteArray()) }
    }

    @Test
    fun namesRoundTripAndAreBoundToTheirId() {
        val blob = VaultCrypto.encryptName(key, "id-1", "Steuer 2026.pdf")
        assertEquals("Steuer 2026.pdf", VaultCrypto.decryptName(key, "id-1", blob))
        assertFalse(String(blob, Charsets.ISO_8859_1).contains("Steuer"))
        assertFails { VaultCrypto.decryptName(key, "id-2", blob) }
        assertFails { VaultCrypto.decryptName(VaultCrypto.newMasterKey(), "id-1", blob) }
        assertFails { VaultCrypto.decryptName(key, "id-1", ByteArray(5)) }
    }

    @Test
    fun hkdfMatchesRfc5869TestCase1() {
        // RFC 5869, A.1, first 32 bytes of OKM (L = 42 needs a second block; the first block is identical).
        fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val ikm = hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b")
        val salt = hex("000102030405060708090a0b0c")
        val info = String(hex("f0f1f2f3f4f5f6f7f8f9"), Charsets.ISO_8859_1)
        // info bytes are >= 0x80, so feed them through a Latin-1 round trip check instead of UTF-8.
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(javax.crypto.spec.SecretKeySpec(prk, "HmacSHA256"))
        mac.update(info.toByteArray(Charsets.ISO_8859_1))
        mac.update(1.toByte())
        val expected = hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf")
        assertArrayEquals(expected, mac.doFinal())
        // And the production function with an ASCII info string agrees with the same construction.
        mac.init(javax.crypto.spec.SecretKeySpec(salt, "HmacSHA256"))
        val prk2 = mac.doFinal(ikm)
        mac.init(javax.crypto.spec.SecretKeySpec(prk2, "HmacSHA256"))
        mac.update("file".toByteArray())
        mac.update(1.toByte())
        assertArrayEquals(mac.doFinal(), VaultCrypto.hkdf(ikm, salt, "file"))
    }
}
