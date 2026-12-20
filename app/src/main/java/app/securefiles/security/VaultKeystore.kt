// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed wrapping of the vault master key.
 *
 * The master key that encrypts the vault never touches the disk in the clear:
 * it is wrapped by an AES-256-GCM key that lives in the Android Keystore
 * (StrongBox secure element when the device has one, otherwise the TEE). That
 * key cannot be exported, and the keystore refuses to use it unless the user
 * authenticated with a strong biometric or the device credential within the
 * last [AUTH_WINDOW_SECONDS] and the device is unlocked.
 *
 * Consequence the UI spells out: removing the screen lock, clearing app data
 * or uninstalling destroys this key, and with it access to the vault.
 */
object VaultKeystore {

    const val AUTH_WINDOW_SECONDS = 30
    private const val ALIAS = "securefiles.vault.kek.v1"
    private const val PROVIDER = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    /** Thrown when the key was destroyed by the system; the vault content is unrecoverable. */
    class KeyLostException : IOException("vault key is gone")

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    fun exists(): Boolean = try {
        keyStore().containsAlias(ALIAS)
    } catch (e: GeneralSecurityException) {
        false
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(
                AUTH_WINDOW_SECONDS,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            )
            // Enrolling another fingerprint must not destroy the vault; the
            // device credential stays the root of trust.
            .setInvalidatedByBiometricEnrollment(false)
            .setUnlockedDeviceRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(spec)
        return generator.generateKey()
    }

    /** Creates the keystore key and returns [masterKey] wrapped by it. Requires a recent authentication. */
    fun wrapNew(masterKey: ByteArray): ByteArray = try {
        val key = try {
            generate(strongBox = true)
        } catch (e: ProviderException) {
            // No StrongBox (StrongBoxUnavailableException is a ProviderException): use the TEE.
            generate(strongBox = false)
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val sealed = cipher.doFinal(masterKey)
        val iv = cipher.iv
        byteArrayOf(iv.size.toByte()) + iv + sealed
    } catch (e: GeneralSecurityException) {
        throw IOException("cannot create vault key", e)
    } catch (e: ProviderException) {
        throw IOException("cannot create vault key", e)
    }

    /** Unwraps the master key. Requires a recent authentication. */
    fun unwrap(blob: ByteArray): ByteArray = try {
        val key = keyStore().getKey(ALIAS, null) as? SecretKey ?: throw KeyLostException()
        val ivSize = blob.firstOrNull()?.toInt() ?: throw IOException("key record is empty")
        if (ivSize !in 12..16 || blob.size < 1 + ivSize + 16) throw IOException("key record is malformed")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 1, ivSize))
        cipher.doFinal(blob, 1 + ivSize, blob.size - 1 - ivSize)
    } catch (e: KeyPermanentlyInvalidatedException) {
        throw KeyLostException()
    } catch (e: GeneralSecurityException) {
        throw IOException("cannot unlock vault", e)
    } catch (e: ProviderException) {
        throw IOException("cannot unlock vault", e)
    }

    fun delete() {
        try {
            keyStore().deleteEntry(ALIAS)
        } catch (e: GeneralSecurityException) {
            // Nothing to delete.
        }
    }
}
