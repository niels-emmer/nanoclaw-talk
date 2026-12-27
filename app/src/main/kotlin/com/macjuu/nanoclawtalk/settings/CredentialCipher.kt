package com.macjuu.nanoclawtalk.settings

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Seals and opens the host access token.
 *
 * An interface because the Android Keystore does not exist off-device: the
 * repository's storage behaviour is tested with a fake cipher, while the real
 * implementation is a thin wrapper over a device-bound AES key.
 */
interface CredentialCipher {
    fun encrypt(plain: String): String?

    fun decrypt(encoded: String): String?
}

/**
 * AES-256-GCM with a non-exportable Android Keystore key.
 *
 * The stored form is `base64(iv):base64(ciphertext)`; the IV is fresh for every
 * encryption and GCM's tag rejects tampering. If the key is invalidated (factory
 * reset, or a restored backup) decrypt returns null and the user re-enters the
 * token — never a crash.
 */
class AndroidKeystoreCipher(
    private val alias: String = DEFAULT_ALIAS,
) : CredentialCipher {
    override fun encrypt(plain: String): String? =
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            val body = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            iv + SEPARATOR + body
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: RuntimeException) {
            // Keystore providers throw unchecked ProviderException on some devices.
            null
        }

    override fun decrypt(encoded: String): String? {
        val parts = encoded.split(SEPARATOR, limit = 2)
        if (parts.size != 2) return null
        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            // GCM here uses a 12-byte IV and a 16-byte tag; anything else is malformed input.
            if (iv.size != IV_SIZE_BYTES || ciphertext.size < GCM_TAG_BITS / 8) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec =
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val DEFAULT_ALIAS = "nanoclawtalk.settings.token"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val SEPARATOR = ":"
        private const val IV_SIZE_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val KEY_SIZE_BITS = 256
    }
}
