package com.expensetracker.domain.model

/**
 * Non-secret parser and sync configuration. API keys and sync tokens live in
 * [com.expensetracker.data.secret.SecretStore] and are deliberately absent
 * from this model.
 *
 * [consentHost] stores the remote endpoint origin (`scheme://host[:port]`) that
 * the user approved, so scheme or port changes cannot silently reuse consent.
 * The remote provider accepts a legacy host-only value only for the canonical
 * HTTPS default-port origin.
 */
data class ParserSettings(
    val parserType: ParserType = ParserType.LOCAL,
    val localModelId: String = DEFAULT_LOCAL_MODEL_ID,
    val remoteBaseUrl: String = DEFAULT_REMOTE_BASE_URL,
    val remoteModelId: String = "",
    val structuredOutputMode: StructuredOutputMode = StructuredOutputMode.AUTO,
    val consentHost: String? = null,
    val syncBaseUrl: String = "",
) {
    companion object {
        const val DEFAULT_LOCAL_MODEL_ID: String = "Qwen3-0.6B"
        const val DEFAULT_REMOTE_BASE_URL: String = "https://api.openai.com/v1"

        val DEFAULT: ParserSettings = ParserSettings()
    }
}
