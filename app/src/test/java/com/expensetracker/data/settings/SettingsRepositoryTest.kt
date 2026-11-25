package com.expensetracker.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.testing.InMemoryPreferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals("Qwen3-0.6B", settings.localModelId)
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

        assertEquals("Qwen3-0.6B", repository.settings.first().localModelId)
    }
}
