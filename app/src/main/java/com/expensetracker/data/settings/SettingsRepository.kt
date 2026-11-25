package com.expensetracker.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * Non-secret settings persistence. All values are plain preferences; API keys
 * and tokens must go through [com.expensetracker.data.secret.SecretStore].
 */
@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {

    val settings: Flow<ParserSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { preferences -> preferences.toParserSettings() }

    suspend fun setParserType(value: ParserType) {
        dataStore.edit { it[KEY_PARSER_TYPE] = value.name }
    }

    suspend fun setLocalModelId(value: String) {
        if (value.isBlank()) {
            dataStore.edit { it.remove(KEY_LOCAL_MODEL_ID) }
        } else {
            dataStore.edit { it[KEY_LOCAL_MODEL_ID] = value.trim() }
        }
    }

    suspend fun setRemoteBaseUrl(value: String) {
        if (value.isBlank()) {
            dataStore.edit { it.remove(KEY_REMOTE_BASE_URL) }
        } else {
            dataStore.edit { it[KEY_REMOTE_BASE_URL] = value.trim() }
        }
    }

    suspend fun setRemoteModelId(value: String) {
        if (value.isBlank()) {
            dataStore.edit { it.remove(KEY_REMOTE_MODEL_ID) }
        } else {
            dataStore.edit { it[KEY_REMOTE_MODEL_ID] = value.trim() }
        }
    }

    suspend fun setStructuredOutputMode(value: StructuredOutputMode) {
        dataStore.edit { it[KEY_STRUCTURED_OUTPUT_MODE] = value.name }
    }

    suspend fun setConsentHost(value: String?) {
        if (value.isNullOrBlank()) {
            dataStore.edit { it.remove(KEY_CONSENT_HOST) }
        } else {
            dataStore.edit { it[KEY_CONSENT_HOST] = value.trim() }
        }
    }

    suspend fun setSyncBaseUrl(value: String) {
        if (value.isBlank()) {
            dataStore.edit { it.remove(KEY_SYNC_BASE_URL) }
        } else {
            dataStore.edit { it[KEY_SYNC_BASE_URL] = value.trim() }
        }
    }

    private fun Preferences.toParserSettings(): ParserSettings {
        val defaults = ParserSettings.DEFAULT
        return ParserSettings(
            parserType = this[KEY_PARSER_TYPE]
                ?.let { stored -> ParserType.entries.firstOrNull { it.name == stored } }
                ?: defaults.parserType,
            localModelId = this[KEY_LOCAL_MODEL_ID] ?: defaults.localModelId,
            remoteBaseUrl = this[KEY_REMOTE_BASE_URL] ?: defaults.remoteBaseUrl,
            remoteModelId = this[KEY_REMOTE_MODEL_ID] ?: defaults.remoteModelId,
            structuredOutputMode = this[KEY_STRUCTURED_OUTPUT_MODE]
                ?.let { stored -> StructuredOutputMode.entries.firstOrNull { it.name == stored } }
                ?: defaults.structuredOutputMode,
            consentHost = this[KEY_CONSENT_HOST]?.takeIf { it.isNotBlank() },
            syncBaseUrl = this[KEY_SYNC_BASE_URL] ?: defaults.syncBaseUrl,
        )
    }

    private companion object {
        val KEY_PARSER_TYPE = stringPreferencesKey("parser_type")
        val KEY_LOCAL_MODEL_ID = stringPreferencesKey("local_model_id")
        val KEY_REMOTE_BASE_URL = stringPreferencesKey("remote_base_url")
        val KEY_REMOTE_MODEL_ID = stringPreferencesKey("remote_model_id")
        val KEY_STRUCTURED_OUTPUT_MODE = stringPreferencesKey("structured_output_mode")
        val KEY_CONSENT_HOST = stringPreferencesKey("consent_host")
        val KEY_SYNC_BASE_URL = stringPreferencesKey("sync_base_url")
    }
}
