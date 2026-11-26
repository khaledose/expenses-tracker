package com.expensetracker.data.settings

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Validates the real file-backed DataStore on device. JVM unit tests use an
 * in-memory DataStore because Windows cannot atomically replace an existing
 * file with `File.renameTo` (see docs/DECISIONS.md).
 */
@RunWith(AndroidJUnit4::class)
class SettingsDataStoreInstrumentationTest {

    @Test
    fun fileBackedSettingsRoundTrip() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.preferencesDataStoreFile(DATASTORE_NAME)
        file.delete()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { file },
            )
            val repository = SettingsRepository(dataStore)

            val defaults = repository.settings.first()
            assertEquals(ParserType.LOCAL, defaults.parserType)
            assertNull(defaults.consentHost)
            assertEquals(0.65, defaults.confidenceThreshold, 0.0)
            assertEquals(80, defaults.notificationThresholdPercent)
            assertTrue(defaults.autoCreateEnabled)

            repository.setParserType(ParserType.REMOTE)
            repository.setRemoteBaseUrl("https://api.example.test/v1")
            repository.setRemoteModelId("test-model")
            repository.setStructuredOutputMode(StructuredOutputMode.JSON_OBJECT)
            repository.setConsentHost("api.example.test")
            repository.setSyncBaseUrl("https://sync.example.test")
            repository.setConfidenceThreshold(0.5)
            repository.setAutoCreateEnabled(false)
            repository.setDefaultBudgetThresholdPercent(70)
            repository.setBudgetNearLimitEnabled(false)
            repository.setNotificationThresholdPercent(60)
            repository.setDailyCheckEnabled(false)

            val stored = repository.settings.first()
            assertEquals(ParserType.REMOTE, stored.parserType)
            assertEquals("https://api.example.test/v1", stored.remoteBaseUrl)
            assertEquals("test-model", stored.remoteModelId)
            assertEquals(StructuredOutputMode.JSON_OBJECT, stored.structuredOutputMode)
            assertEquals("api.example.test", stored.consentHost)
            assertEquals("https://sync.example.test", stored.syncBaseUrl)
            assertEquals(0.5, stored.confidenceThreshold, 0.0)
            assertFalse(stored.autoCreateEnabled)
            assertEquals(70, stored.defaultBudgetThresholdPercent)
            assertFalse(stored.budgetNearLimitEnabled)
            assertEquals(60, stored.notificationThresholdPercent)
            assertFalse(stored.dailyCheckEnabled)

            assertTrue("settings file should exist on disk", file.isFile)
            assertTrue("settings file should not be empty", file.length() > 0)
        } finally {
            scope.cancel()
            File(file.path).delete()
        }
    }

    private companion object {
        const val DATASTORE_NAME = "settings-phase1-instrumentation"
    }
}
