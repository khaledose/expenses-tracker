package com.expensetracker.data.secret

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.data.local.ExpensesDatabase
import java.util.Base64
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Validates the production Keystore-backed secret store on device: the
 * passphrase is stable across instances, never stored as plaintext, and opens
 * a SQLCipher database.
 */
@RunWith(AndroidJUnit4::class)
class KeystoreSecretStoreInstrumentationTest {

    @Test
    fun passphrasePersistsEncryptedAndOpensSqlCipher() {
        System.loadLibrary("sqlcipher")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        context.deleteDatabase(DATABASE_NAME)

        try {
            val first = AndroidKeystoreSecretStore(context).databasePassphrase()
            val second = AndroidKeystoreSecretStore(context).databasePassphrase()

            assertEquals(SecretStore.PASSPHRASE_BYTES, first.size)
            assertArrayEquals(first, second)

            val stored = preferences.getString("database_passphrase", null)
            assertNotNull("passphrase ciphertext must be persisted", stored)
            assertTrue("stored value must be iv:ciphertext", stored!!.contains(":"))
            assertFalse(
                "passphrase must not be stored as plaintext",
                stored.contains(Base64.getEncoder().encodeToString(first)),
            )

            val database = Room.databaseBuilder(context, ExpensesDatabase::class.java, DATABASE_NAME)
                .openHelperFactory(SupportOpenHelperFactory(second.copyOf()))
                .build()
            try {
                // Force SQLCipher to open and create schema v1.
                assertNotNull(database.openHelper.writableDatabase)
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(DATABASE_NAME)
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun apiKeyRoundTripsThroughKeystore() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        preferences.edit().clear().commit()

        try {
            val store = AndroidKeystoreSecretStore(context)
            assertNull(store.remoteLlmApiKey())
            store.setRemoteLlmApiKey("sk-test-value")

            assertEquals("sk-test-value", AndroidKeystoreSecretStore(context).remoteLlmApiKey())

            store.setRemoteLlmApiKey(null)
            assertNull(AndroidKeystoreSecretStore(context).remoteLlmApiKey())
        } finally {
            preferences.edit().clear().commit()
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "expense_secrets"
        const val DATABASE_NAME = "keystore-sqlcipher-test.db"
    }
}
