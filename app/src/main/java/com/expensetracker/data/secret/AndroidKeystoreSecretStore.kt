package com.expensetracker.data.secret

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Secrets are stored as `base64(iv):base64(AES-GCM ciphertext)` in a private
 * SharedPreferences file. The AES-256 key never leaves AndroidKeyStore.
 *
 * Backups exclude the whole `sharedpref` domain (see `backup_rules.xml` and
 * `data_extraction_rules.xml`), so ciphertext and key cannot be restored onto
 * another device.
 */
@Singleton
class AndroidKeystoreSecretStore @Inject constructor(
    @ApplicationContext context: Context,
) : SecretStore {

    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val lock = Any()

    private val key: SecretKey by lazy { loadOrCreateKey() }

    override fun databasePassphrase(): ByteArray = synchronized(lock) {
        readBytes(KEY_DATABASE_PASSPHRASE)?.let { return it }
        val generated = ByteArray(SecretStore.PASSPHRASE_BYTES).also { SecureRandom().nextBytes(it) }
        writeBytes(KEY_DATABASE_PASSPHRASE, generated)
        generated
    }

    override fun remoteLlmApiKey(): String? = synchronized(lock) {
        readString(KEY_REMOTE_LLM_API_KEY)
    }

    override fun setRemoteLlmApiKey(value: String?) {
        synchronized(lock) { writeString(KEY_REMOTE_LLM_API_KEY, value) }
    }

    override fun syncToken(): String? = synchronized(lock) {
        readString(KEY_SYNC_TOKEN)
    }

    override fun setSyncToken(value: String?) {
        synchronized(lock) { writeString(KEY_SYNC_TOKEN, value) }
    }

    private fun readString(preferenceKey: String): String? =
        readBytes(preferenceKey)?.toString(Charsets.UTF_8)

    private fun writeString(preferenceKey: String, value: String?) {
        if (value.isNullOrBlank()) {
            preferences.edit().remove(preferenceKey).commit()
        } else {
            writeBytes(preferenceKey, value.toByteArray(Charsets.UTF_8))
        }
    }

    private fun readBytes(preferenceKey: String): ByteArray? {
        val encoded = preferences.getString(preferenceKey, null) ?: return null
        return try {
            decrypt(encoded)
        } catch (e: GeneralSecurityException) {
            // Never include ciphertext, plaintext, or key material in the message.
            throw IllegalStateException("Unable to decrypt stored secret", e)
        } catch (e: IllegalArgumentException) {
            throw IllegalStateException("Unable to decrypt stored secret", e)
        }
    }

    private fun writeBytes(preferenceKey: String, plaintext: ByteArray) {
        val encrypted = encrypt(plaintext)
        check(preferences.edit().putString(preferenceKey, encrypted).commit()) {
            "Unable to persist encrypted secret"
        }
    }

    private fun encrypt(plaintext: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        val encoder = Base64.getEncoder()
        return encoder.encodeToString(iv) + SEPARATOR + encoder.encodeToString(ciphertext)
    }

    private fun decrypt(encoded: String): ByteArray {
        val separatorIndex = encoded.indexOf(SEPARATOR)
        require(separatorIndex > 0) { "Malformed secret encoding" }
        val decoder = Base64.getDecoder()
        val iv = decoder.decode(encoded.substring(0, separatorIndex))
        val ciphertext = decoder.decode(encoded.substring(separatorIndex + 1))
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun loadOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) {
            return existing
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(AES_KEY_BITS)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFERENCES_NAME = "expense_secrets"
        const val KEY_DATABASE_PASSPHRASE = "database_passphrase"
        const val KEY_REMOTE_LLM_API_KEY = "remote_llm_api_key"
        const val KEY_SYNC_TOKEN = "sync_token"

        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "expense_tracker_secret_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val AES_KEY_BITS = 256
        const val GCM_TAG_BITS = 128
        const val SEPARATOR = ':'
    }
}
