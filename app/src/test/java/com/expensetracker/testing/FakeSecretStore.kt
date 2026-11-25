package com.expensetracker.testing

import com.expensetracker.data.secret.SecretStore

/**
 * In-memory secret store for unit tests. Never used by the production graph.
 */
class FakeSecretStore(
    initialPassphrase: ByteArray = ByteArray(SecretStore.PASSPHRASE_BYTES) { (it + 1).toByte() },
) : SecretStore {

    private var passphrase: ByteArray = initialPassphrase.copyOf()

    private var remoteLlmApiKeyValue: String? = null

    private var syncTokenValue: String? = null

    var databasePassphraseReads: Int = 0
        private set

    override fun databasePassphrase(): ByteArray {
        databasePassphraseReads += 1
        return passphrase.copyOf()
    }

    override fun remoteLlmApiKey(): String? = remoteLlmApiKeyValue

    override fun setRemoteLlmApiKey(value: String?) {
        remoteLlmApiKeyValue = value?.takeIf { it.isNotBlank() }
    }

    override fun syncToken(): String? = syncTokenValue

    override fun setSyncToken(value: String?) {
        syncTokenValue = value?.takeIf { it.isNotBlank() }
    }
}
