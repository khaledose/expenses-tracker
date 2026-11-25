package com.expensetracker.data.secret

import com.expensetracker.testing.FakeSecretStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretStoreContractTest {

    @Test
    fun passphraseIsStableAndThirtyTwoBytes() {
        val store = FakeSecretStore()
        val first = store.databasePassphrase()
        val second = store.databasePassphrase()

        assertEquals(SecretStore.PASSPHRASE_BYTES, first.size)
        assertArrayEquals(first, second)
        assertEquals(2, store.databasePassphraseReads)
    }

    @Test
    fun returnedPassphraseIsADefensiveCopy() {
        val store = FakeSecretStore()
        val first = store.databasePassphrase()
        first.fill(0)

        assertTrue(store.databasePassphrase().any { it != 0.toByte() })
    }

    @Test
    fun apiKeyAndSyncTokenRoundTrip() {
        val store = FakeSecretStore()
        assertNull(store.remoteLlmApiKey())
        assertNull(store.syncToken())

        store.setRemoteLlmApiKey("sk-test-key")
        store.setSyncToken("sync-token")

        assertEquals("sk-test-key", store.remoteLlmApiKey())
        assertEquals("sync-token", store.syncToken())
    }

    @Test
    fun blankSecretsAreCleared() {
        val store = FakeSecretStore()
        store.setRemoteLlmApiKey("sk-test-key")
        store.setSyncToken("sync-token")

        store.setRemoteLlmApiKey("   ")
        store.setSyncToken(null)

        assertNull(store.remoteLlmApiKey())
        assertNull(store.syncToken())
        assertFalse(store.syncToken().orEmpty().isNotEmpty())
    }
}
