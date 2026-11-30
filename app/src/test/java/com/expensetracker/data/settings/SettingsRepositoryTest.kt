package com.expensetracker.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.testing.InMemoryPreferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SettingsRepositoryTest {

    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: SettingsRepository

    @Before
    fun setUp() {
        dataStore = InMemoryPreferencesDataStore()
        repository = SettingsRepository(dataStore)
    }

    @Test
    fun defaultsMatchProductDecisions() = runBlocking {
        val settings = repository.settings.first()

        assertEquals(ParserSettings.DEFAULT, settings)
        assertEquals(ParserType.LOCAL, settings.parserType)
        assertEquals("gemma-4-E4B-it", settings.localModelId)
        assertEquals("https://api.openai.com/v1", settings.remoteBaseUrl)
        assertEquals("", settings.remoteModelId)
        assertEquals(StructuredOutputMode.AUTO, settings.structuredOutputMode)
        assertNull(settings.consentHost)
        assertEquals("", settings.syncBaseUrl)
    }

    @Test
    fun everySettingRoundTrips() = runBlocking {
        repository.setParserType(ParserType.REMOTE)
        repository.setLocalModelId("  local-model  ")
        repository.setRemoteBaseUrl("  https://example.test/v1  ")
        repository.setRemoteModelId("gpt-4.1-mini")
        repository.setStructuredOutputMode(StructuredOutputMode.JSON_SCHEMA)
        repository.setConsentHost("  example.test  ")
        repository.setSyncBaseUrl("https://sync.example.test")

        val settings = repository.settings.first()

        assertEquals(ParserType.REMOTE, settings.parserType)
        assertEquals("local-model", settings.localModelId)
        assertEquals("https://example.test/v1", settings.remoteBaseUrl)
        assertEquals("gpt-4.1-mini", settings.remoteModelId)
        assertEquals(StructuredOutputMode.JSON_SCHEMA, settings.structuredOutputMode)
        assertEquals("example.test", settings.consentHost)
        assertEquals("https://sync.example.test", settings.syncBaseUrl)
    }

    @Test
    fun clearingOptionalSettingsFallsBackToDefaults() = runBlocking {
        repository.setConsentHost("example.test")
        repository.setRemoteModelId("gpt-4.1-mini")
        repository.setRemoteBaseUrl("https://example.test/v1")
        repository.setSyncBaseUrl("https://sync.example.test")

        repository.setConsentHost(null)
        repository.setRemoteModelId("   ")
        repository.setRemoteBaseUrl("")
        repository.setSyncBaseUrl("")

        val settings = repository.settings.first()

        assertNull(settings.consentHost)
        assertEquals("", settings.remoteModelId)
        assertEquals(ParserSettings.DEFAULT_REMOTE_BASE_URL, settings.remoteBaseUrl)
        assertEquals("", settings.syncBaseUrl)
    }

    @Test
    fun unknownStoredEnumFallsBackToDefault() = runBlocking {
        dataStore.edit { preferences ->
            preferences[stringPreferencesKey("parser_type")] = "FROM_THE_FUTURE"
            preferences[stringPreferencesKey("structured_output_mode")] = "SOMETHING_ELSE"
        }

        val settings = repository.settings.first()

        assertEquals(ParserType.LOCAL, settings.parserType)
        assertEquals(StructuredOutputMode.AUTO, settings.structuredOutputMode)
    }

    @Test
    fun localModelIdCanBeRestoredToDefault() = runBlocking {
        repository.setLocalModelId("custom-model")
        repository.setLocalModelId("")

        assertEquals("gemma-4-E4B-it", repository.settings.first().localModelId)
    }

    @Test
    fun v5DefaultsMatchProductDecisions() = runBlocking {
        val settings = repository.settings.first()

        assertEquals(0.65, settings.confidenceThreshold, 0.0)
        assertTrue(settings.autoCreateEnabled)
        assertEquals(80, settings.defaultBudgetThresholdPercent)
        assertTrue(settings.budgetNearLimitEnabled)
        assertTrue(settings.budgetExceededEnabled)
        assertTrue(settings.invoiceDueEnabled)
        assertTrue(settings.reviewAddedEnabled)
        assertTrue(settings.parserFailureEnabled)
        assertTrue(settings.newCardEnabled)
        assertEquals(80, settings.notificationThresholdPercent)
        assertTrue(settings.dailyCheckEnabled)
        assertEquals(ParserSettings.DEFAULT, settings)
    }

    @Test
    fun v5SettingsRoundTripAndSurviveReload() = runBlocking {
        repository.setConfidenceThreshold(0.42)
        repository.setAutoCreateEnabled(false)
        repository.setDefaultBudgetThresholdPercent(70)
        repository.setBudgetNearLimitEnabled(false)
        repository.setBudgetExceededEnabled(false)
        repository.setInvoiceDueEnabled(false)
        repository.setReviewAddedEnabled(false)
        repository.setParserFailureEnabled(false)
        repository.setNewCardEnabled(false)
        repository.setNotificationThresholdPercent(55)
        repository.setDailyCheckEnabled(false)

        // A second repository instance forces a fresh read of the stored values.
        val reloaded = SettingsRepository(dataStore).settings.first()

        assertEquals(0.42, reloaded.confidenceThreshold, 0.0)
        assertFalse(reloaded.autoCreateEnabled)
        assertEquals(70, reloaded.defaultBudgetThresholdPercent)
        assertFalse(reloaded.budgetNearLimitEnabled)
        assertFalse(reloaded.budgetExceededEnabled)
        assertFalse(reloaded.invoiceDueEnabled)
        assertFalse(reloaded.reviewAddedEnabled)
        assertFalse(reloaded.parserFailureEnabled)
        assertFalse(reloaded.newCardEnabled)
        assertEquals(55, reloaded.notificationThresholdPercent)
        assertFalse(reloaded.dailyCheckEnabled)
    }

    @Test
    fun v5TogglesCanBeTurnedBackOn() = runBlocking {
        repository.setAutoCreateEnabled(false)
        repository.setBudgetNearLimitEnabled(false)
        repository.setBudgetExceededEnabled(false)
        repository.setInvoiceDueEnabled(false)
        repository.setReviewAddedEnabled(false)
        repository.setParserFailureEnabled(false)
        repository.setNewCardEnabled(false)
        repository.setDailyCheckEnabled(false)

        repository.setAutoCreateEnabled(true)
        repository.setBudgetNearLimitEnabled(true)
        repository.setBudgetExceededEnabled(true)
        repository.setInvoiceDueEnabled(true)
        repository.setReviewAddedEnabled(true)
        repository.setParserFailureEnabled(true)
        repository.setNewCardEnabled(true)
        repository.setDailyCheckEnabled(true)

        val settings = repository.settings.first()

        assertTrue(settings.autoCreateEnabled)
        assertTrue(settings.budgetNearLimitEnabled)
        assertTrue(settings.budgetExceededEnabled)
        assertTrue(settings.invoiceDueEnabled)
        assertTrue(settings.reviewAddedEnabled)
        assertTrue(settings.parserFailureEnabled)
        assertTrue(settings.newCardEnabled)
        assertTrue(settings.dailyCheckEnabled)
    }

    @Test
    fun confidenceThresholdIsClampedIntoRange() = runBlocking {
        repository.setConfidenceThreshold(-0.4)
        assertEquals(0.0, repository.settings.first().confidenceThreshold, 0.0)

        repository.setConfidenceThreshold(1.4)
        assertEquals(1.0, repository.settings.first().confidenceThreshold, 0.0)

        repository.setConfidenceThreshold(Double.NaN)
        assertEquals(
            ParserSettings.DEFAULT_CONFIDENCE_THRESHOLD,
            repository.settings.first().confidenceThreshold,
            0.0,
        )

        repository.setConfidenceThreshold(Double.POSITIVE_INFINITY)
        assertEquals(
            ParserSettings.DEFAULT_CONFIDENCE_THRESHOLD,
            repository.settings.first().confidenceThreshold,
            0.0,
        )
    }

    @Test
    fun percentThresholdsAreClampedIntoRange() = runBlocking {
        repository.setDefaultBudgetThresholdPercent(0)
        repository.setNotificationThresholdPercent(-5)

        val low = repository.settings.first()
        assertEquals(ParserSettings.MIN_THRESHOLD_PERCENT, low.defaultBudgetThresholdPercent)
        assertEquals(ParserSettings.MIN_THRESHOLD_PERCENT, low.notificationThresholdPercent)

        repository.setDefaultBudgetThresholdPercent(101)
        repository.setNotificationThresholdPercent(500)

        val high = repository.settings.first()
        assertEquals(ParserSettings.MAX_THRESHOLD_PERCENT, high.defaultBudgetThresholdPercent)
        assertEquals(ParserSettings.MAX_THRESHOLD_PERCENT, high.notificationThresholdPercent)
    }

    @Test
    fun legacyOutOfRangeStoredValuesAreClampedOnRead() = runBlocking {
        dataStore.edit { preferences ->
            preferences[doublePreferencesKey("confidence_threshold")] = 2.5
            preferences[intPreferencesKey("default_budget_threshold_percent")] = 0
            preferences[intPreferencesKey("notification_threshold_percent")] = 250
        }

        val settings = repository.settings.first()

        assertEquals(ParserSettings.MAX_CONFIDENCE_THRESHOLD, settings.confidenceThreshold, 0.0)
        assertEquals(ParserSettings.MIN_THRESHOLD_PERCENT, settings.defaultBudgetThresholdPercent)
        assertEquals(ParserSettings.MAX_THRESHOLD_PERCENT, settings.notificationThresholdPercent)
    }

    @Test
    fun nonFiniteStoredConfidenceFallsBackToDefault() = runBlocking {
        dataStore.edit { preferences ->
            preferences[doublePreferencesKey("confidence_threshold")] = Double.NaN
        }

        assertEquals(
            ParserSettings.DEFAULT_CONFIDENCE_THRESHOLD,
            repository.settings.first().confidenceThreshold,
            0.0,
        )
    }

    @Test
    fun wronglyTypedStoredValuesFallBackToDefaults() = runBlocking {
        dataStore.edit { preferences ->
            preferences[stringPreferencesKey("confidence_threshold")] = "0.9"
            preferences[stringPreferencesKey("auto_create_enabled")] = "false"
            preferences[stringPreferencesKey("default_budget_threshold_percent")] = "70"
            preferences[stringPreferencesKey("budget_near_limit_enabled")] = "false"
            preferences[stringPreferencesKey("budget_exceeded_enabled")] = "false"
            preferences[stringPreferencesKey("invoice_due_enabled")] = "false"
            preferences[stringPreferencesKey("review_added_enabled")] = "false"
            preferences[stringPreferencesKey("parser_failure_enabled")] = "false"
            preferences[stringPreferencesKey("new_card_enabled")] = "false"
            preferences[stringPreferencesKey("notification_threshold_percent")] = "55"
            preferences[stringPreferencesKey("daily_check_enabled")] = "false"
        }

        assertEquals(ParserSettings.DEFAULT, repository.settings.first())
    }

    @Test
    fun legacyMissingKeysKeepDefaultsAlongsideWrittenValues() = runBlocking {
        // Only one v5 key is present; every other key must still resolve to its
        // default instead of failing the whole read.
        dataStore.edit { preferences ->
            preferences[booleanPreferencesKey("auto_create_enabled")] = false
        }

        val settings = repository.settings.first()

        assertFalse(settings.autoCreateEnabled)
        assertEquals(ParserSettings.DEFAULT.copy(autoCreateEnabled = false), settings)
    }
}
