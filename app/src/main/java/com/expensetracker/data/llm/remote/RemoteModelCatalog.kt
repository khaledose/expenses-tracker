package com.expensetracker.data.llm.remote

import com.expensetracker.data.secret.SecretStore
import com.expensetracker.domain.model.BankProfile
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.parse.ParseInput
import com.expensetracker.domain.parse.llm.PromptBuilder
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Setup-screen helpers for the remote provider: model discovery and a
 * connection test.
 *
 * The connection test deliberately sends a synthetic bank-style message that
 * is defined here, never a stored user SMS. It also skips the consent gate
 * because it transmits no user data; the real parser still requires consent.
 * The API key is read from [SecretStore] per call and never retained.
 */
@Singleton
class RemoteModelCatalog @Inject constructor(
    private val client: OpenAiCompatibleClient,
    private val secretStore: SecretStore,
) {

    suspend fun listModels(settings: ParserSettings): RemoteModelsResult =
        client.listModels(
            baseUrl = settings.remoteBaseUrl,
            apiKey = secretStore.remoteLlmApiKey().orEmpty(),
        )

    suspend fun testConnection(settings: ParserSettings): RemoteConnectionTestResult {
        val modelId = settings.remoteModelId.trim()
        if (modelId.isEmpty()) {
            return RemoteConnectionTestResult.Failure(RemoteCallError.BlankModelId)
        }
        val apiKey = secretStore.remoteLlmApiKey()?.trim()
        if (apiKey.isNullOrEmpty()) {
            return RemoteConnectionTestResult.Failure(RemoteCallError.MissingApiKey)
        }

        val request = PromptBuilder().build(SYNTHETIC_INPUT)
        val startedNanos = System.nanoTime()

        return when (
            val result = client.chat(
                baseUrl = settings.remoteBaseUrl,
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = request.systemPrompt,
                userPrompt = request.userPrompt,
                mode = settings.structuredOutputMode,
            )
        ) {
            is RemoteChatResult.Success -> RemoteConnectionTestResult.Success(
                modelId = modelId,
                structuredOutputMode = result.structuredOutputMode,
                latencyMillis = (System.nanoTime() - startedNanos) / 1_000_000,
            )

            is RemoteChatResult.Failure -> RemoteConnectionTestResult.Failure(result.error)
        }
    }

    companion object {
        /**
         * Obviously artificial text. It is not one of the locked bank fixtures
         * and contains no user message content.
         */
        const val SYNTHETIC_SMS: String =
            "SYNTHETIC CONNECTION TEST - not a bank message. " +
                "Your test card ending with 0000 was charged for EGP 1.00 " +
                "at CONNECTION TEST on 01/01/2026 12:00."

        internal val SYNTHETIC_BANK: BankProfile = BankProfile(
            id = "SYNTHETIC",
            displayName = "Synthetic test bank",
            country = "EG",
            timezone = "Africa/Cairo",
            defaultCurrency = "EGP",
            senders = listOf("SYNTHETIC"),
            templates = emptyList(),
        )

        internal val SYNTHETIC_INPUT: ParseInput = ParseInput(
            sender = "SYNTHETIC",
            body = SYNTHETIC_SMS,
            receivedAt = Instant.parse("2026-01-01T10:00:00Z"),
            bank = SYNTHETIC_BANK,
        )
    }
}
