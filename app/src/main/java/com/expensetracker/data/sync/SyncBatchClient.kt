package com.expensetracker.data.sync

import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.Transaction
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Request timeouts for the sync API. The client is separate from the LLM clients. */
data class SyncHttpTimeouts(
    val connectMillis: Long = 15_000,
    val readMillis: Long = 30_000,
    val callMillis: Long = 60_000,
)

/**
 * Dedicated sync transport. Redirects are disabled so an `Authorization`
 * header can never be replayed to another host, and the client has its own
 * connection pool and timeouts independent of the LLM providers.
 */
fun buildSyncHttpClient(timeouts: SyncHttpTimeouts = SyncHttpTimeouts()): OkHttpClient =
    OkHttpClient.Builder()
        .connectTimeout(timeouts.connectMillis, TimeUnit.MILLISECONDS)
        .readTimeout(timeouts.readMillis, TimeUnit.MILLISECONDS)
        .callTimeout(timeouts.callMillis, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

/** A per-item acceptance returned by the sync API. [serverId] may be absent. */
data class SyncAcceptedItem(
    val clientId: String,
    val serverId: String?,
)

/** A per-item rejection. [retryable] defaults to true when the field is absent. */
data class SyncRejectedItem(
    val clientId: String,
    val code: String,
    val retryable: Boolean,
)

/**
 * Wire result of one batch request. Status handling is explicit so the engine
 * never has to inspect raw HTTP codes:
 *
 * - `2xx` -> [Parsed];
 * - `401`/`403` -> [AuthFailure];
 * - `409` -> [Conflict] (the server already upserted the batch);
 * - `400`/`422` -> [WholeBatchRejected] (the engine splits the batch);
 * - `429` -> [RateLimited];
 * - `408`/`425`/`5xx` -> [ServerFailure];
 * - anything else -> [UnexpectedStatus];
 * - a malformed `2xx` body -> [MalformedResponse];
 * - transport failures -> [Timeout] / [NetworkFailure].
 */
sealed interface SyncBatchResult {
    data class Parsed(
        val accepted: List<SyncAcceptedItem>,
        val rejected: List<SyncRejectedItem>,
    ) : SyncBatchResult

    data object Conflict : SyncBatchResult

    data object AuthFailure : SyncBatchResult

    data class WholeBatchRejected(val statusCode: Int) : SyncBatchResult

    data class RateLimited(val retryAfterSeconds: Long?) : SyncBatchResult

    data class ServerFailure(val statusCode: Int) : SyncBatchResult

    data class UnexpectedStatus(val statusCode: Int) : SyncBatchResult

    data object MalformedResponse : SyncBatchResult

    data object Timeout : SyncBatchResult

    data object NetworkFailure : SyncBatchResult
}

/**
 * Narrow seam used by the sync engine; tests substitute a fake sender.
 *
 * Each entity kind has its own endpoint so a profile/category payload can never
 * be posted to the transaction endpoint. All three share the same status and
 * per-item response contract.
 */
interface SyncBatchSender {
    fun normalizeEndpoint(baseUrl: String): SyncEndpointResult

    suspend fun sendTransactions(
        endpoint: SyncEndpoint,
        token: String,
        transactions: List<Transaction>,
    ): SyncBatchResult

    suspend fun sendProfiles(
        endpoint: SyncEndpoint,
        token: String,
        profiles: List<Profile>,
    ): SyncBatchResult

    suspend fun sendCategories(
        endpoint: SyncEndpoint,
        token: String,
        categories: List<CategoryRecord>,
    ): SyncBatchResult
}

/**
 * HTTP client for `POST {base}/{transactions,profiles,categories}:batch`.
 *
 * Request bodies contain only parsed entity data:
 * - transactions: no raw SMS, card/account suffix, card sender id, API key, or
 *   sync token;
 * - profiles: no last4 and no SMS sender ids;
 * - categories: id/name/icon/color plus the soft-delete tombstone flag.
 *
 * The client does not log requests, responses, or error bodies.
 */
class SyncBatchClient(
    private val httpClient: OkHttpClient = buildSyncHttpClient(),
    private val jsonCodec: Json = DEFAULT_JSON,
    val allowCleartextLoopback: Boolean = false,
) : SyncBatchSender {

    override fun normalizeEndpoint(baseUrl: String): SyncEndpointResult =
        SyncEndpointParser.parse(baseUrl, allowCleartextLoopback)

    override suspend fun sendTransactions(
        endpoint: SyncEndpoint,
        token: String,
        transactions: List<Transaction>,
    ): SyncBatchResult = post(
        url = endpoint.urlFor(OutboxEntityType.TRANSACTION),
        token = token,
        body = buildTransactionsBody(transactions),
    )

    override suspend fun sendProfiles(
        endpoint: SyncEndpoint,
        token: String,
        profiles: List<Profile>,
    ): SyncBatchResult = post(
        url = endpoint.urlFor(OutboxEntityType.PROFILE),
        token = token,
        body = buildProfilesBody(profiles),
    )

    override suspend fun sendCategories(
        endpoint: SyncEndpoint,
        token: String,
        categories: List<CategoryRecord>,
    ): SyncBatchResult = post(
        url = endpoint.urlFor(OutboxEntityType.CATEGORY),
        token = token,
        body = buildCategoriesBody(categories),
    )

    private suspend fun post(url: String, token: String, body: String): SyncBatchResult {
        val trimmedToken = token.trim()
        if (trimmedToken.isEmpty()) return SyncBatchResult.AuthFailure

        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .header(HEADER_AUTHORIZATION, bearer(trimmedToken))
            .header(HEADER_CONTENT_TYPE, JSON_CONTENT_TYPE)
            .header(HEADER_ACCEPT, JSON_CONTENT_TYPE)
            .header(HEADER_IDEMPOTENCY_KEY, UUID.randomUUID().toString())
            .build()

        return when (val wire = executeOnce(request)) {
            Wire.Network -> SyncBatchResult.NetworkFailure
            Wire.Timeout -> SyncBatchResult.Timeout
            is Wire.Response -> mapResponse(wire)
        }
    }

    private fun mapResponse(wire: Wire.Response): SyncBatchResult {
        val status = wire.status
        return when {
            status in 200..299 -> parseBatchResponse(wire.body)
            status == 401 || status == 403 -> SyncBatchResult.AuthFailure
            status == 409 -> SyncBatchResult.Conflict
            status == 400 || status == 422 -> SyncBatchResult.WholeBatchRejected(status)
            status == 429 -> SyncBatchResult.RateLimited(wire.retryAfterSeconds)
            status == 408 || status == 425 || status in 500..599 ->
                SyncBatchResult.ServerFailure(status)

            else -> SyncBatchResult.UnexpectedStatus(status)
        }
    }

    private fun parseBatchResponse(bodyText: String): SyncBatchResult {
        val root = runCatching { jsonCodec.parseToJsonElement(bodyText) }.getOrNull() as? JsonObject
            ?: return SyncBatchResult.MalformedResponse

        val acceptedElement = root["accepted"]
        val rejectedElement = root["rejected"]
        if (acceptedElement !is JsonArray && rejectedElement !is JsonArray) {
            return SyncBatchResult.MalformedResponse
        }

        val accepted = (acceptedElement as? JsonArray)
            ?.mapNotNull(::parseAccepted)
            .orEmpty()
        val rejected = (rejectedElement as? JsonArray)
            ?.mapNotNull(::parseRejected)
            .orEmpty()
        return SyncBatchResult.Parsed(accepted, rejected)
    }

    private fun parseAccepted(element: JsonElement): SyncAcceptedItem? {
        val item = element as? JsonObject ?: return null
        val clientId = item.stringValue("clientId")?.takeIf { it.isNotBlank() } ?: return null
        val serverId = item.stringValue("serverId")?.takeIf { it.isNotBlank() }
        return SyncAcceptedItem(clientId = clientId, serverId = serverId)
    }

    private fun parseRejected(element: JsonElement): SyncRejectedItem? {
        val item = element as? JsonObject ?: return null
        val clientId = item.stringValue("clientId")?.takeIf { it.isNotBlank() } ?: return null
        val code = item.stringValue("code")?.takeIf { it.isNotBlank() } ?: CODE_UNKNOWN
        // An absent flag is ambiguous; retrying is safer than discarding the
        // transaction, and the engine's backoff prevents a hot loop.
        val retryable = (item["retryable"] as? JsonPrimitive)?.booleanOrNull ?: true
        return SyncRejectedItem(clientId = clientId, code = code, retryable = retryable)
    }

    private suspend fun executeOnce(request: Request): Wire = withContext(Dispatchers.IO) {
        try {
            httpClient.newCall(request).execute().use { response ->
                val status = response.code
                val retryAfter = parseRetryAfter(response.header(HEADER_RETRY_AFTER))
                val body = if (status in 200..299) response.body.string() else ""
                Wire.Response(status = status, body = body, retryAfterSeconds = retryAfter)
            }
        } catch (_: InterruptedIOException) {
            // SocketTimeoutException and OkHttp's call timeout both land here.
            Wire.Timeout
        } catch (_: IOException) {
            Wire.Network
        }
    }

    private fun parseRetryAfter(raw: String?): Long? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        value.toLongOrNull()?.let { return it.coerceAtLeast(0) }

        val zoned = runCatching {
            ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
        }.getOrNull() ?: return null
        return Duration.between(Instant.now(), zoned.toInstant()).seconds.coerceAtLeast(0)
    }

    private fun bearer(token: String): String = "Bearer $token"

    private sealed interface Wire {
        data class Response(
            val status: Int,
            val body: String,
            val retryAfterSeconds: Long?,
        ) : Wire

        data object Network : Wire

        data object Timeout : Wire
    }

    companion object {
        internal const val HEADER_AUTHORIZATION = "Authorization"
        internal const val HEADER_CONTENT_TYPE = "Content-Type"
        internal const val HEADER_ACCEPT = "Accept"
        internal const val HEADER_IDEMPOTENCY_KEY = "Idempotency-Key"
        internal const val HEADER_RETRY_AFTER = "Retry-After"

        internal const val JSON_CONTENT_TYPE = "application/json"
        internal const val CODE_UNKNOWN = "UNKNOWN"

        internal val JSON_MEDIA_TYPE = JSON_CONTENT_TYPE.toMediaType()

        internal val DEFAULT_JSON: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
        }
    }
}

/**
 * Only parsed transaction data crosses the wire. The exact field set is
 * asserted by tests: no raw SMS, card suffix, account suffix, card sender id,
 * API key, token, parse confidence, or local server id.
 *
 * `profileClientId`/`categoryClientId` reference the stable client ids synced
 * through the profile/category endpoints; `bankCode` is null for manual/Cash
 * rows. `notes` are user-authored, never extracted from a raw SMS body.
 */
internal fun buildTransactionsBody(transactions: List<Transaction>): String = buildJsonObject {
    putJsonArray("transactions") {
        transactions.forEach { transaction ->
            addJsonObject {
                put("clientId", transaction.id.toString())
                put("occurredAt", SYNC_TIMESTAMP_FORMAT.format(transaction.occurredAt.atZone(SYNC_ZONE)))
                put("occurredOn", transaction.occurredOn.toString())
                put("timePrecision", transaction.timePrecision.name)
                put("bankCode", transaction.bankId)
                put("profileClientId", transaction.profileId)
                put("categoryClientId", transaction.categoryId)
                put("merchant", transaction.merchant)
                put("amountMinor", transaction.amountMinor)
                put("currency", transaction.currency)
                put("direction", transaction.direction.name)
                put("category", transaction.category.name)
                put("channel", transaction.channel.name)
                put("origin", transaction.origin.name)
                put("notes", transaction.notes)
                put("reference", transaction.reference)
                put("parserVersion", transaction.parserVersion)
            }
        }
    }
}.toString()

/**
 * Stable identity + display fields only. `last4` and SMS sender ids stay local;
 * the server keys profiles on `clientId`. `deleted` is the soft-delete
 * tombstone.
 */
internal fun buildProfilesBody(profiles: List<Profile>): String = buildJsonObject {
    putJsonArray("profiles") {
        profiles.forEach { profile ->
            addJsonObject {
                put("clientId", profile.id)
                put("type", profile.type.name)
                put("name", syncProfileName(profile))
                put("bankCode", profile.bankId)
                put("deleted", profile.deletedAt != null)
            }
        }
    }
}.toString()

/**
 * Auto-created profile names embed the local card suffix (`"CIB 4017"`). The
 * server only needs a display name, so the suffix is stripped. The full name
 * stays local and `clientId` remains the identity.
 */
internal fun syncProfileName(profile: Profile): String {
    val name = profile.name.trim()
    val last4 = profile.last4?.trim()?.takeIf { it.isNotEmpty() }
    val scrubbed = if (last4 != null) {
        name.replace(last4, "").trim().replace(WHITESPACE, " ")
    } else {
        name
    }
    return scrubbed.ifEmpty {
        profile.bankId?.trim()?.takeIf { it.isNotEmpty() } ?: profile.type.name
    }
}

private val WHITESPACE = Regex("\\s+")

/** Category display fields plus the soft-delete tombstone flag. */
internal fun buildCategoriesBody(categories: List<CategoryRecord>): String = buildJsonObject {
    putJsonArray("categories") {
        categories.forEach { category ->
            addJsonObject {
                put("clientId", category.id)
                put("name", category.name)
                put("icon", category.icon)
                put("color", category.color)
                put("deleted", category.deletedAt != null)
            }
        }
    }
}.toString()

/** Bank-local zone used for the ISO-8601 offset timestamp. */
internal val SYNC_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

/** Always includes seconds, e.g. `2026-11-25T11:02:00+02:00`. */
internal val SYNC_TIMESTAMP_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

private fun JsonObject.stringValue(key: String): String? {
    val element = this[key] as? JsonPrimitive ?: return null
    return if (element.isString) element.content else null
}
