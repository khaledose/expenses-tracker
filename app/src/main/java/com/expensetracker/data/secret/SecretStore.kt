package com.expensetracker.data.secret

/**
 * Encrypted-at-rest storage for the three application secrets.
 *
 * Implementations must never log values, must keep them out of Room and
 * DataStore, and must persist the database passphrase so the same key reopens
 * the database after process death or reboot.
 */
interface SecretStore {

    /** Returns the 32-byte database passphrase, generating it on first use. */
    fun databasePassphrase(): ByteArray

    fun remoteLlmApiKey(): String?

    fun setRemoteLlmApiKey(value: String?)

    fun syncToken(): String?

    fun setSyncToken(value: String?)

    companion object {
        const val PASSPHRASE_BYTES: Int = 32
    }
}
