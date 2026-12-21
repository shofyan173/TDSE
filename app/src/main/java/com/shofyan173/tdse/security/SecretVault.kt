package com.shofyan173.tdse.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small encrypted-at-rest vault for TDSE secrets.
 *
 * The AES key is non-exportable and generated inside Android Keystore.
 * Ciphertext is stored only in app-private SharedPreferences. Never log values.
 * This class deliberately does not import or migrate another app's Telegram session.
 */
class SecretVault(context: Context) {
    private val preferences = context.getSharedPreferences("tdse_secret_vault", Context.MODE_PRIVATE)

    @Synchronized
    fun put(name: String, value: String) {
        require(name.matches(Regex("[a-zA-Z0-9_.-]{1,80}"))) { "Invalid secret name" }
        require(value.length <= MAX_SECRET_CHARS) { "Secret is too large" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(name.toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        check(preferences.edit().putString("$name.ciphertext", encoded)
            .putString("$name.iv", iv).commit()) { "Unable to persist encrypted secret" }
    }

    @Synchronized
    fun get(name: String): String? {
        require(name.matches(Regex("[a-zA-Z0-9_.-]{1,80}"))) { "Invalid secret name" }
        val encrypted = preferences.getString("$name.ciphertext", null)
        val iv = preferences.getString("$name.iv", null)
        if (encrypted == null && iv == null) return null
        check(encrypted != null && iv != null) { "Encrypted secret entry is incomplete" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getExistingKey(),
            GCMParameterSpec(TAG_LENGTH_BITS, Base64.decode(iv, Base64.NO_WRAP))
        )
        cipher.updateAAD(name.toByteArray(Charsets.UTF_8))
        return String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), Charsets.UTF_8)
    }

    @Synchronized
    fun remove(name: String) {
        require(name.matches(Regex("[a-zA-Z0-9_.-]{1,80}"))) { "Invalid secret name" }
        check(preferences.edit().remove("$name.ciphertext").remove("$name.iv").commit()) {
            "Unable to remove encrypted secret"
        }
    }

    private fun getExistingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw IllegalStateException("Keystore key is missing; encrypted secrets cannot be recovered")
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "tdse.local-secrets.v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_LENGTH_BITS = 128
        private const val MAX_SECRET_CHARS = 16_384
    }
}
