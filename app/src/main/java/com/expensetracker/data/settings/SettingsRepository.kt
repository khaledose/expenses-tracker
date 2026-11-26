package com.expensetracker.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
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
 *
 * Reads are defensive: a missing key, a value stored under the wrong type, or a
 * value outside the documented range never propagates. Numeric values are
 * clamped into range (non-finite confidence falls back to the default); wrong
 * types fall back to the default.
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

    suspend fun setConfidenceThreshold(value: Double) {
        dataStore.edit {
            it[KEY_CONFIDENCE_THRESHOLD] = ParserSettings.normalizeConfidenceThreshold(value)
        }
    }

    suspend fun setAutoCreateEnabled(value: Boolean) {
        dataStore.edit { it[KEY_AUTO_CREATE_ENABLED] = value }
    }

    suspend fun setDefaultBudgetThresholdPercent(value: Int) {
        dataStore.edit {
            it[KEY_DEFAULT_BUDGET_THRESHOLD_PERCENT] =
                ParserSettings.normalizeThresholdPercent(value)
        }
    }

    suspend fun setBudgetNearLimitEnabled(value: Boolean) {
        dataStore.edit { it[KEY_BUDGET_NEAR_LIMIT_ENABLED] = value }
    }

    suspend fun setBudgetExceededEnabled(value: Boolean) {
        dataStore.edit { it[KEY_BUDGET_EXCEEDED_ENABLED] = value }
    }

    suspend fun setInvoiceDueEnabled(value: Boolean) {
        dataStore.edit { it[KEY_INVOICE_DUE_ENABLED] = value }
    }

    suspend fun setReviewAddedEnabled(value: Boolean) {
        dataStore.edit { it[KEY_REVIEW_ADDED_ENABLED] = value }
    }

    suspend fun setParserFailureEnabled(value: Boolean) {
        dataStore.edit { it[KEY_PARSER_FAILURE_ENABLED] = value }
    }

    suspend fun setNewCardEnabled(value: Boolean) {
        dataStore.edit { it[KEY_NEW_CARD_ENABLED] = value }
    }

    suspend fun setNotificationThresholdPercent(value: Int) {
        dataStore.edit {
            it[KEY_NOTIFICATION_THRESHOLD_PERCENT] =
                ParserSettings.normalizeThresholdPercent(value)
        }
    }

    suspend fun setDailyCheckEnabled(value: Boolean) {
        dataStore.edit { it[KEY_DAILY_CHECK_ENABLED] = value }
    }

    /**
     * Removes every non-secret preference so the next read returns
     * [ParserSettings.DEFAULT]. Used only by the Data management reset, which
     * also clears [com.expensetracker.data.secret.SecretStore].
     */
    suspend fun clearAllSettings() {
        dataStore.edit { preferences -> preferences.clear() }
    }

    /**
     * Persists the notification toggles and threshold in one edit so a reset or
     * bulk change cannot be observed half-applied.
     */
    suspend fun setNotificationPreferences(
        budgetNearLimitEnabled: Boolean,
        budgetExceededEnabled: Boolean,
        invoiceDueEnabled: Boolean,
        reviewAddedEnabled: Boolean,
        parserFailureEnabled: Boolean,
        newCardEnabled: Boolean,
        thresholdPercent: Int,
        dailyCheckEnabled: Boolean,
    ) {
        dataStore.edit { preferences ->
            preferences[KEY_BUDGET_NEAR_LIMIT_ENABLED] = budgetNearLimitEnabled
            preferences[KEY_BUDGET_EXCEEDED_ENABLED] = budgetExceededEnabled
            preferences[KEY_INVOICE_DUE_ENABLED] = invoiceDueEnabled
            preferences[KEY_REVIEW_ADDED_ENABLED] = reviewAddedEnabled
            preferences[KEY_PARSER_FAILURE_ENABLED] = parserFailureEnabled
            preferences[KEY_NEW_CARD_ENABLED] = newCardEnabled
            preferences[KEY_NOTIFICATION_THRESHOLD_PERCENT] =
                ParserSettings.normalizeThresholdPercent(thresholdPercent)
            preferences[KEY_DAILY_CHECK_ENABLED] = dailyCheckEnabled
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
            confidenceThreshold = doubleValue(
                KEY_CONFIDENCE_THRESHOLD,
                defaults.confidenceThreshold,
            ),
            autoCreateEnabled = booleanValue(
                KEY_AUTO_CREATE_ENABLED,
                defaults.autoCreateEnabled,
            ),
            defaultBudgetThresholdPercent = percentValue(
                KEY_DEFAULT_BUDGET_THRESHOLD_PERCENT,
                defaults.defaultBudgetThresholdPercent,
            ),
            budgetNearLimitEnabled = booleanValue(
                KEY_BUDGET_NEAR_LIMIT_ENABLED,
                defaults.budgetNearLimitEnabled,
            ),
            budgetExceededEnabled = booleanValue(
                KEY_BUDGET_EXCEEDED_ENABLED,
                defaults.budgetExceededEnabled,
            ),
            invoiceDueEnabled = booleanValue(
                KEY_INVOICE_DUE_ENABLED,
                defaults.invoiceDueEnabled,
            ),
            reviewAddedEnabled = booleanValue(
                KEY_REVIEW_ADDED_ENABLED,
                defaults.reviewAddedEnabled,
            ),
            parserFailureEnabled = booleanValue(
                KEY_PARSER_FAILURE_ENABLED,
                defaults.parserFailureEnabled,
            ),
            newCardEnabled = booleanValue(
                KEY_NEW_CARD_ENABLED,
                defaults.newCardEnabled,
            ),
            notificationThresholdPercent = percentValue(
                KEY_NOTIFICATION_THRESHOLD_PERCENT,
                defaults.notificationThresholdPercent,
            ),
            dailyCheckEnabled = booleanValue(
                KEY_DAILY_CHECK_ENABLED,
                defaults.dailyCheckEnabled,
            ),
        )
    }

    /**
     * Type-checked lookups. [Preferences.Key] equality is name-only, so a value
     * stored under the wrong type would make the typed accessor throw; the
     * `as?` casts turn that into a safe fallback to the default.
     */
    private fun Preferences.booleanValue(key: Preferences.Key<Boolean>, fallback: Boolean): Boolean =
        asMap()[key] as? Boolean ?: fallback

    private fun Preferences.doubleValue(key: Preferences.Key<Double>, fallback: Double): Double =
        (asMap()[key] as? Double)
            ?.let { stored -> ParserSettings.normalizeConfidenceThreshold(stored) }
            ?: fallback

    private fun Preferences.percentValue(key: Preferences.Key<Int>, fallback: Int): Int =
        (asMap()[key] as? Int)
            ?.let { stored -> ParserSettings.normalizeThresholdPercent(stored) }
            ?: fallback

    private companion object {
        val KEY_PARSER_TYPE = stringPreferencesKey("parser_type")
        val KEY_LOCAL_MODEL_ID = stringPreferencesKey("local_model_id")
        val KEY_REMOTE_BASE_URL = stringPreferencesKey("remote_base_url")
        val KEY_REMOTE_MODEL_ID = stringPreferencesKey("remote_model_id")
        val KEY_STRUCTURED_OUTPUT_MODE = stringPreferencesKey("structured_output_mode")
        val KEY_CONSENT_HOST = stringPreferencesKey("consent_host")
        val KEY_SYNC_BASE_URL = stringPreferencesKey("sync_base_url")
        val KEY_CONFIDENCE_THRESHOLD = doublePreferencesKey("confidence_threshold")
        val KEY_AUTO_CREATE_ENABLED = booleanPreferencesKey("auto_create_enabled")
        val KEY_DEFAULT_BUDGET_THRESHOLD_PERCENT =
            intPreferencesKey("default_budget_threshold_percent")
        val KEY_BUDGET_NEAR_LIMIT_ENABLED = booleanPreferencesKey("budget_near_limit_enabled")
        val KEY_BUDGET_EXCEEDED_ENABLED = booleanPreferencesKey("budget_exceeded_enabled")
        val KEY_INVOICE_DUE_ENABLED = booleanPreferencesKey("invoice_due_enabled")
        val KEY_REVIEW_ADDED_ENABLED = booleanPreferencesKey("review_added_enabled")
        val KEY_PARSER_FAILURE_ENABLED = booleanPreferencesKey("parser_failure_enabled")
        val KEY_NEW_CARD_ENABLED = booleanPreferencesKey("new_card_enabled")
        val KEY_NOTIFICATION_THRESHOLD_PERCENT =
            intPreferencesKey("notification_threshold_percent")
        val KEY_DAILY_CHECK_ENABLED = booleanPreferencesKey("daily_check_enabled")
    }
}
