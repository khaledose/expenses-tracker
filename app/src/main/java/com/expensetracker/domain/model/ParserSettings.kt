package com.expensetracker.domain.model

/**
 * Non-secret parser, ingestion, notification, and sync configuration.
 * API keys and sync tokens live in
 * [com.expensetracker.data.secret.SecretStore] and are deliberately absent
 * from this model.
 *
 * [consentHost] stores the remote endpoint origin (`scheme://host[:port]`) that
 * the user approved, so scheme or port changes cannot silently reuse consent.
 * The remote provider accepts a legacy host-only value only for the canonical
 * HTTPS default-port origin.
 *
 * Numeric thresholds carry documented ranges. [com.expensetracker.data.settings.SettingsRepository]
 * clamps writes and reads into those ranges, so a legacy or externally written
 * value can never put the app into an invalid state. Non-finite
 * [confidenceThreshold] values fall back to [DEFAULT_CONFIDENCE_THRESHOLD].
 */
data class ParserSettings(
    val parserType: ParserType = ParserType.LOCAL,
    val localModelId: String = DEFAULT_LOCAL_MODEL_ID,
    val remoteBaseUrl: String = DEFAULT_REMOTE_BASE_URL,
    val remoteModelId: String = "",
    val structuredOutputMode: StructuredOutputMode = StructuredOutputMode.AUTO,
    val consentHost: String? = null,
    val syncBaseUrl: String = "",
    /** Rule/LLM confidence at or above which a parsed transaction is persisted. */
    val confidenceThreshold: Double = DEFAULT_CONFIDENCE_THRESHOLD,
    /** Whether unknown senders may auto-create banks and cards. */
    val autoCreateEnabled: Boolean = true,
    /** Default threshold for new budgets, in percent of the budget amount. */
    val defaultBudgetThresholdPercent: Int = DEFAULT_BUDGET_THRESHOLD_PERCENT,
    val budgetNearLimitEnabled: Boolean = true,
    val budgetExceededEnabled: Boolean = true,
    val invoiceDueEnabled: Boolean = true,
    val reviewAddedEnabled: Boolean = true,
    val parserFailureEnabled: Boolean = true,
    val newCardEnabled: Boolean = true,
    /** Default near-limit threshold used by notification evaluation. */
    val notificationThresholdPercent: Int = DEFAULT_NOTIFICATION_THRESHOLD_PERCENT,
    /** Whether the daily budget/invoice check worker runs. */
    val dailyCheckEnabled: Boolean = true,
) {
    companion object {
        const val DEFAULT_LOCAL_MODEL_ID: String = "gemma-4-E4B-it"
        const val DEFAULT_REMOTE_BASE_URL: String = "https://api.openai.com/v1"

        const val DEFAULT_CONFIDENCE_THRESHOLD: Double = 0.65
        const val MIN_CONFIDENCE_THRESHOLD: Double = 0.0
        const val MAX_CONFIDENCE_THRESHOLD: Double = 1.0

        const val DEFAULT_BUDGET_THRESHOLD_PERCENT: Int = 80
        const val DEFAULT_NOTIFICATION_THRESHOLD_PERCENT: Int = 80
        const val MIN_THRESHOLD_PERCENT: Int = 1
        const val MAX_THRESHOLD_PERCENT: Int = 100

        val DEFAULT: ParserSettings = ParserSettings()

        /**
         * Normalizes a confidence threshold. Finite values are clamped into
         * [MIN_CONFIDENCE_THRESHOLD]..[MAX_CONFIDENCE_THRESHOLD]; NaN and
         * infinity fall back to [DEFAULT_CONFIDENCE_THRESHOLD] because they
         * have no meaningful clamp.
         */
        fun normalizeConfidenceThreshold(value: Double): Double =
            if (value.isFinite()) {
                value.coerceIn(MIN_CONFIDENCE_THRESHOLD, MAX_CONFIDENCE_THRESHOLD)
            } else {
                DEFAULT_CONFIDENCE_THRESHOLD
            }

        /** Clamps a percent threshold into [MIN_THRESHOLD_PERCENT]..[MAX_THRESHOLD_PERCENT]. */
        fun normalizeThresholdPercent(value: Int): Int =
            value.coerceIn(MIN_THRESHOLD_PERCENT, MAX_THRESHOLD_PERCENT)
    }
}
