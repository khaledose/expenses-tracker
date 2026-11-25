package com.expensetracker.data.llm.remote

import com.expensetracker.data.secret.SecretStore
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.parse.llm.LlmDescriptor
import com.expensetracker.domain.parse.llm.LlmParseRequest
import com.expensetracker.domain.parse.llm.LlmParser
import com.expensetracker.domain.parse.llm.PromptBuilder
import com.expensetracker.domain.parse.llm.RawLlmResult
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remote [LlmParser] backed by an OpenAI-compatible Chat Completions endpoint.
 *
 * The parser holds only non-secret [ParserSettings]; the API key is read from
 * [SecretStore] on every call. Before any network activity it requires:
 *
 * 1. a non-blank model id;
 * 2. a valid TLS endpoint (the client applies the cleartext policy);
 * 3. [ParserSettings.consentHost] to cover the normalized endpoint origin;
 * 4. a non-blank API key in the secret store.
 *
 * It returns the model's raw text; `ParserPipeline` owns JSON extraction,
 * validation, and merge. Provider failures are raised as [RemoteLlmException]
 * with a typed, secret-free [RemoteCallError].
 */
class RemoteLlmParser(
    private val settings: ParserSettings,
    private val secretStore: SecretStore,
    private val client: OpenAiCompatibleClient,
) : LlmParser {

    override val descriptor: LlmDescriptor = LlmDescriptor(
        provider = PROVIDER,
        model = settings.remoteModelId.trim(),
        promptVersion = PromptBuilder.PROMPT_VERSION,
        parserMode = ParserMode.REMOTE_LLM,
    )

    override suspend fun parse(request: LlmParseRequest): RawLlmResult {
        val modelId = settings.remoteModelId.trim()
        if (modelId.isEmpty()) throw RemoteLlmException(RemoteCallError.BlankModelId)

        val endpoint = when (val parsed = client.normalizeEndpoint(settings.remoteBaseUrl)) {
            is RemoteEndpointResult.Invalid ->
                throw RemoteLlmException(RemoteCallError.InvalidBaseUrl(parsed.error))

            is RemoteEndpointResult.Valid -> parsed.endpoint
        }

        if (!RemoteEndpointParser.consentGranted(settings.consentHost, endpoint)) {
            throw RemoteLlmException(RemoteCallError.ConsentRequired)
        }

        val apiKey = secretStore.remoteLlmApiKey()?.trim()
        if (apiKey.isNullOrEmpty()) throw RemoteLlmException(RemoteCallError.MissingApiKey)

        val result = client.chatTo(
            endpoint = endpoint,
            apiKey = apiKey,
            modelId = modelId,
            systemPrompt = request.systemPrompt,
            userPrompt = request.userPrompt,
            requestedMode = settings.structuredOutputMode,
        )
        return when (result) {
            is RemoteChatResult.Success -> RawLlmResult(result.content)
            is RemoteChatResult.Failure -> throw RemoteLlmException(result.error)
        }
    }

    companion object {
        const val PROVIDER: String = "openai-compatible"
    }
}

/**
 * Builds parsers for a settings snapshot. Phase 3B's router can construct one
 * per parse without touching UI or persistence; the secret store and transport
 * stay singletons.
 */
@Singleton
class RemoteLlmParserFactory @Inject constructor(
    private val client: OpenAiCompatibleClient,
    private val secretStore: SecretStore,
) {
    fun create(settings: ParserSettings): RemoteLlmParser = RemoteLlmParser(
        settings = settings,
        secretStore = secretStore,
        client = client,
    )
}
