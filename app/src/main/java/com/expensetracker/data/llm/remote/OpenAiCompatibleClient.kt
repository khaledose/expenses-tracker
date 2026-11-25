package com.expensetracker.data.llm.remote

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.StructuredOutputMode
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Request timeouts for the remote provider. */
data class RemoteHttpTimeouts(
    val connectMillis: Long = 10_000,
    val readMillis: Long = 30_000,
    val callMillis: Long = 60_000,
)

/**
 * Builds the dedicated LLM transport. Redirects are disabled in both clients
 * so an `Authorization` header can never be replayed to another host, and the
 * client has its own connection pool/timeouts independent of the sync client.
 */
internal fun buildRemoteLlmHttpClient(
    timeouts: RemoteHttpTimeouts = RemoteHttpTimeouts(),
): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(timeouts.connectMillis, TimeUnit.MILLISECONDS)
    .readTimeout(timeouts.readMillis, TimeUnit.MILLISECONDS)
    .callTimeout(timeouts.callMillis, TimeUnit.MILLISECONDS)
    .followRedirects(false)
    .followSslRedirects(false)
    .retryOnConnectionFailure(false)
    .build()

/**
 * OpenAI-compatible Chat Completions client.
 *
 * The client only speaks HTTP and returns raw model text. It never validates
 * the model's JSON, never persists prompts/responses, and never logs. API keys
 * are accepted per call and never stored on the instance.
 */
class OpenAiCompatibleClient(
    private val httpClient: OkHttpClient = buildRemoteLlmHttpClient(),
    private val jsonCodec: Json = DEFAULT_JSON,
    private val capabilityCache: RemoteCapabilityCache = RemoteCapabilityCache(),
    val allowCleartextLoopback: Boolean = false,
    private val retryDelay: suspend (Long) -> Unit = { millis ->
        if (millis > 0) delay(millis)
    },
) {

    fun normalizeEndpoint(baseUrl: String): RemoteEndpointResult =
        RemoteEndpointParser.parse(baseUrl, allowCleartextLoopback)

    /** GET `{base}/models`; 404/405 is reported as "manual model required". */
    suspend fun listModels(baseUrl: String, apiKey: String): RemoteModelsResult {
        val key = apiKey.trim()
        if (key.isEmpty()) return RemoteModelsResult.Failure(RemoteCallError.MissingApiKey)

        val endpoint = when (val parsed = normalizeEndpoint(baseUrl)) {
            is RemoteEndpointResult.Invalid ->
                return RemoteModelsResult.Failure(RemoteCallError.InvalidBaseUrl(parsed.error))

            is RemoteEndpointResult.Valid -> parsed.endpoint
        }

        val request = Request.Builder()
            .url(endpoint.modelsUrl)
            .get()
            .header(HEADER_AUTHORIZATION, bearer(key))
            .header(HEADER_ACCEPT, JSON_CONTENT_TYPE)
            .build()

        return when (val wire = executeWithTransientRetry(request)) {
            Wire.Network -> RemoteModelsResult.Failure(RemoteCallError.NetworkFailure)
            Wire.Timeout -> RemoteModelsResult.Failure(RemoteCallError.Timeout)
            is Wire.Response -> when (wire.status) {
                in 200..299 -> parseModels(wire.body)
                401, 403 -> RemoteModelsResult.Failure(RemoteCallError.Authentication)
                404, 405 -> RemoteModelsResult.ManualModelRequired(wire.status)
                429 -> RemoteModelsResult.Failure(
                    RemoteCallError.RateLimited(wire.retryAfterSeconds),
                )

                in 500..599 -> RemoteModelsResult.Failure(
                    RemoteCallError.ServerFailure(wire.status),
                )

                else -> RemoteModelsResult.Failure(RemoteCallError.Rejected(wire.status))
            }
        }
    }

    /**
     * POST `{base}/chat/completions` and return only the model's text.
     *
     * [mode] is the user's preference; `AUTO` walks JSON Schema → json_object
     * → none, starting from a cached working mode when one exists. A 400/422
     * caused by optional parameters retries once without temperature/max
     * tokens and caches that capability.
     */
    suspend fun chat(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        mode: StructuredOutputMode = StructuredOutputMode.AUTO,
    ): RemoteChatResult {
        val key = apiKey.trim()
        if (key.isEmpty()) return RemoteChatResult.Failure(RemoteCallError.MissingApiKey)
        val model = modelId.trim()
        if (model.isEmpty()) return RemoteChatResult.Failure(RemoteCallError.BlankModelId)

        val endpoint = when (val parsed = normalizeEndpoint(baseUrl)) {
            is RemoteEndpointResult.Invalid ->
                return RemoteChatResult.Failure(RemoteCallError.InvalidBaseUrl(parsed.error))

            is RemoteEndpointResult.Valid -> parsed.endpoint
        }
        return chatTo(endpoint, key, model, systemPrompt, userPrompt, mode)
    }

    internal suspend fun chatTo(
        endpoint: RemoteEndpoint,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        requestedMode: StructuredOutputMode,
    ): RemoteChatResult {
        val cacheKey = endpoint.capabilityKey(modelId)
        val cached = capabilityCache.get(cacheKey)
        val modes = when (requestedMode) {
            StructuredOutputMode.AUTO -> autoModeChain(cached?.structuredOutputMode)
            else -> listOf(requestedMode)
        }

        var lastError: RemoteCallError = RemoteCallError.Rejected(400)

        for ((index, mode) in modes.withIndex()) {
            val hasMoreModes = index < modes.lastIndex
            var includeOptional = cached?.optionalParametersSupported != false
            var attemptsForMode = 0

            while (true) {
                attemptsForMode += 1
                if (attemptsForMode > MAX_ATTEMPTS_PER_MODE) {
                    // Defensive bound; the normal flow never reaches it.
                    lastError = RemoteCallError.Rejected(400)
                    break
                }

                val body = buildChatBody(
                    modelId = modelId,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    mode = mode,
                    includeOptionalParameters = includeOptional,
                )
                val request = Request.Builder()
                    .url(endpoint.chatCompletionsUrl)
                    .post(body.toRequestBody(JSON_MEDIA_TYPE))
                    .header(HEADER_AUTHORIZATION, bearer(apiKey))
                    .header(HEADER_CONTENT_TYPE, JSON_CONTENT_TYPE)
                    .header(HEADER_ACCEPT, JSON_CONTENT_TYPE)
                    .build()

                when (val wire = executeWithTransientRetry(request)) {
                    Wire.Network -> return RemoteChatResult.Failure(RemoteCallError.NetworkFailure)
                    Wire.Timeout -> return RemoteChatResult.Failure(RemoteCallError.Timeout)
                    is Wire.Response -> {
                        val status = wire.status
                        when {
                            status in 200..299 -> {
                                when (val content = extractContent(wire.body)) {
                                    is ContentResult.Text -> {
                                        capabilityCache.recordSuccess(
                                            key = cacheKey,
                                            structuredOutputMode = mode,
                                            optionalParametersSupported = includeOptional,
                                        )
                                        return RemoteChatResult.Success(content.value, mode)
                                    }

                                    ContentResult.Empty ->
                                        return RemoteChatResult.Failure(RemoteCallError.EmptyResponse)

                                    ContentResult.Malformed ->
                                        return RemoteChatResult.Failure(RemoteCallError.InvalidResponse)
                                }
                            }

                            status == 401 || status == 403 ->
                                return RemoteChatResult.Failure(RemoteCallError.Authentication)

                            status == 404 ->
                                return RemoteChatResult.Failure(RemoteCallError.NotFound)

                            status == 429 -> return RemoteChatResult.Failure(
                                RemoteCallError.RateLimited(wire.retryAfterSeconds),
                            )

                            status in 500..599 -> return RemoteChatResult.Failure(
                                RemoteCallError.ServerFailure(status),
                            )

                            status == 400 || status == 422 -> {
                                lastError = RemoteCallError.Rejected(status)
                                val hint = classifyRejection(wire.body)

                                // A temperature/max-token rejection is cheap to
                                // isolate: drop only the optional fields and retry
                                // in the same structured-output mode. Unknown 400
                                // bodies get the same probe because it is the
                                // single most common compatibility issue.
                                if (includeOptional &&
                                    (hint == RejectionHint.OPTIONAL_PARAMETER ||
                                        hint == RejectionHint.UNKNOWN)
                                ) {
                                    includeOptional = false
                                    continue
                                }

                                if (requestedMode == StructuredOutputMode.AUTO && hasMoreModes) {
                                    break
                                }

                                if (includeOptional) {
                                    includeOptional = false
                                    continue
                                }

                                return RemoteChatResult.Failure(lastError)
                            }

                            else -> return RemoteChatResult.Failure(RemoteCallError.Rejected(status))
                        }
                    }
                }
            }
        }

        return RemoteChatResult.Failure(lastError)
    }

    private fun parseModels(bodyText: String): RemoteModelsResult {
        val root = runCatching { jsonCodec.parseToJsonElement(bodyText) }.getOrNull() as? JsonObject
            ?: return RemoteModelsResult.Failure(RemoteCallError.InvalidResponse)
        val data = root["data"] as? JsonArray
            ?: return RemoteModelsResult.Failure(RemoteCallError.InvalidResponse)

        val ids = data.mapNotNull { element ->
            val objectElement = element as? JsonObject ?: return@mapNotNull null
            val idElement = objectElement["id"] as? JsonPrimitive ?: return@mapNotNull null
            if (!idElement.isString) return@mapNotNull null
            idElement.content.trim().takeIf { it.isNotEmpty() }
        }.distinct()

        return RemoteModelsResult.Success(ids)
    }

    private fun buildChatBody(
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        mode: StructuredOutputMode,
        includeOptionalParameters: Boolean,
    ): String = buildJsonObject {
        put("model", modelId)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "system")
                put("content", systemPrompt)
            }
            addJsonObject {
                put("role", "user")
                put("content", userPrompt)
            }
        }
        if (includeOptionalParameters) {
            put("temperature", 0)
            put("max_completion_tokens", MAX_OUTPUT_TOKENS)
        }
        if (mode != StructuredOutputMode.NONE) {
            put("response_format", responseFormat(mode))
        }
    }.toString()

    private fun responseFormat(mode: StructuredOutputMode): JsonObject = when (mode) {
        StructuredOutputMode.JSON_OBJECT -> buildJsonObject {
            put("type", "json_object")
        }

        StructuredOutputMode.JSON_SCHEMA -> buildJsonObject {
            put("type", "json_schema")
            putJsonObject("json_schema") {
                put("name", "expense_transaction")
                put("schema", transactionSchema())
            }
        }

        StructuredOutputMode.AUTO, StructuredOutputMode.NONE ->
            error("response_format is only valid for an explicit JSON mode")
    }

    private fun transactionSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            put("isTransaction", buildJsonObject { put("type", "boolean") })
            put("merchant", nullableString())
            put("amount", nullableString())
            put("currency", nullableString())
            put(
                "direction",
                buildJsonObject {
                    put("type", "string")
                    putJsonArray("enum") {
                        Direction.entries.forEach { add(JsonPrimitive(it.name)) }
                    }
                },
            )
            put(
                "category",
                buildJsonObject {
                    put("type", "string")
                    putJsonArray("enum") {
                        Category.entries.forEach { add(JsonPrimitive(it.name)) }
                    }
                },
            )
            put("date", nullableString())
            put("time", nullableString())
            put("instrumentLast4", nullableString())
            put("reference", nullableString())
        }
        putJsonArray("required") { add(JsonPrimitive("isTransaction")) }
    }

    private fun nullableString(): JsonObject = buildJsonObject {
        putJsonArray("type") {
            add(JsonPrimitive("string"))
            add(JsonPrimitive("null"))
        }
    }

    private fun extractContent(bodyText: String): ContentResult {
        val root = runCatching { jsonCodec.parseToJsonElement(bodyText) }.getOrNull() as? JsonObject
            ?: return ContentResult.Malformed
        val choices = root["choices"] as? JsonArray ?: return ContentResult.Malformed
        val first = choices.firstOrNull() as? JsonObject ?: return ContentResult.Empty
        val message = first["message"] as? JsonObject ?: return ContentResult.Malformed
        val content = message["content"] ?: return ContentResult.Empty

        if (content is JsonNull) return ContentResult.Empty

        return when (content) {
            is JsonPrimitive -> {
                if (!content.isString) return ContentResult.Malformed
                content.content.trim().let {
                    if (it.isEmpty()) ContentResult.Empty else ContentResult.Text(it)
                }
            }

            is JsonArray -> {
                val text = content.mapNotNull { part ->
                    val objectPart = part as? JsonObject ?: return@mapNotNull null
                    val textElement = objectPart["text"] as? JsonPrimitive
                        ?: return@mapNotNull null
                    if (textElement.isString) textElement.content else null
                }.joinToString("")
                if (text.isBlank()) ContentResult.Empty else ContentResult.Text(text.trim())
            }

            else -> ContentResult.Malformed
        }
    }

    private fun classifyRejection(bodyText: String): RejectionHint {
        val text = bodyText.take(MAX_ERROR_HINT_CHARS).lowercase()
        val optionalHint = OPTIONAL_PARAMETER_HINTS.any { text.contains(it) }
        val responseFormatHint = RESPONSE_FORMAT_HINTS.any { text.contains(it) }
        return when {
            optionalHint && !responseFormatHint -> RejectionHint.OPTIONAL_PARAMETER
            responseFormatHint -> RejectionHint.RESPONSE_FORMAT
            optionalHint -> RejectionHint.OPTIONAL_PARAMETER
            else -> RejectionHint.UNKNOWN
        }
    }

    private suspend fun executeWithTransientRetry(request: Request): Wire {
        val first = executeOnce(request)
        return when {
            first is Wire.Response && isTransient(first.status) -> {
                retryDelay(retryDelayMillis(first.retryAfterSeconds))
                executeOnce(request)
            }

            first is Wire.Timeout -> {
                retryDelay(DEFAULT_RETRY_DELAY_MILLIS)
                executeOnce(request)
            }

            else -> first
        }
    }

    private fun isTransient(status: Int): Boolean =
        status in TRANSIENT_STATUSES || status in 500..599

    private suspend fun executeOnce(request: Request): Wire = withContext(Dispatchers.IO) {
        try {
            httpClient.newCall(request).execute().use { response ->
                Wire.Response(
                    status = response.code,
                    body = response.body.string(),
                    retryAfterSeconds = parseRetryAfter(response.header(HEADER_RETRY_AFTER)),
                )
            }
        } catch (_: InterruptedIOException) {
            // SocketTimeoutException and OkHttp's call timeout both land here.
            Wire.Timeout
        } catch (_: IOException) {
            Wire.Network
        }
    }

    private fun retryDelayMillis(retryAfterSeconds: Long?): Long =
        retryAfterSeconds
            ?.times(1_000)
            ?.coerceIn(0, MAX_RETRY_DELAY_MILLIS)
            ?: DEFAULT_RETRY_DELAY_MILLIS

    private fun parseRetryAfter(raw: String?): Long? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        value.toLongOrNull()?.let { return it.coerceAtLeast(0) }

        val zoned = runCatching {
            ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
        }.getOrNull() ?: return null
        return Duration.between(Instant.now(), zoned.toInstant()).seconds.coerceAtLeast(0)
    }

    private fun bearer(key: String): String = "Bearer $key"

    private fun autoModeChain(
        cached: StructuredOutputMode?,
    ): List<StructuredOutputMode> = when (cached) {
        StructuredOutputMode.JSON_SCHEMA -> listOf(
            StructuredOutputMode.JSON_SCHEMA,
            StructuredOutputMode.JSON_OBJECT,
            StructuredOutputMode.NONE,
        )

        StructuredOutputMode.JSON_OBJECT -> listOf(
            StructuredOutputMode.JSON_OBJECT,
            StructuredOutputMode.NONE,
        )

        StructuredOutputMode.NONE -> listOf(StructuredOutputMode.NONE)
        StructuredOutputMode.AUTO, null -> listOf(
            StructuredOutputMode.JSON_SCHEMA,
            StructuredOutputMode.JSON_OBJECT,
            StructuredOutputMode.NONE,
        )
    }

    private sealed interface Wire {
        data class Response(
            val status: Int,
            val body: String,
            val retryAfterSeconds: Long?,
        ) : Wire

        data object Network : Wire

        data object Timeout : Wire
    }

    private sealed interface ContentResult {
        data class Text(val value: String) : ContentResult

        data object Empty : ContentResult

        data object Malformed : ContentResult
    }

    private enum class RejectionHint {
        OPTIONAL_PARAMETER,
        RESPONSE_FORMAT,
        UNKNOWN,
    }

    private companion object {
        const val HEADER_AUTHORIZATION = "Authorization"
        const val HEADER_CONTENT_TYPE = "Content-Type"
        const val HEADER_ACCEPT = "Accept"
        const val HEADER_RETRY_AFTER = "Retry-After"

        const val JSON_CONTENT_TYPE = "application/json"
        const val MAX_OUTPUT_TOKENS = 256

        const val MAX_ERROR_HINT_CHARS = 4_096
        const val MAX_ATTEMPTS_PER_MODE = 3

        const val DEFAULT_RETRY_DELAY_MILLIS = 250L
        const val MAX_RETRY_DELAY_MILLIS = 30_000L

        val TRANSIENT_STATUSES: Set<Int> = setOf(408, 409, 425, 429)

        val OPTIONAL_PARAMETER_HINTS: List<String> = listOf(
            "temperature",
            "max_completion_tokens",
            "max_tokens",
            "max tokens",
        )

        val RESPONSE_FORMAT_HINTS: List<String> = listOf(
            "response_format",
            "json_schema",
            "json schema",
            "structured output",
            "json mode",
        )

        val JSON_MEDIA_TYPE = JSON_CONTENT_TYPE.toMediaType()

        val DEFAULT_JSON: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
        }
    }
}
