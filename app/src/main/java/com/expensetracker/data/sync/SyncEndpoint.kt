package com.expensetracker.data.sync

import com.expensetracker.domain.model.OutboxEntityType
import java.net.URI
import java.net.URISyntaxException

/** Why a user-entered sync URL was rejected. Never contains the URL itself. */
enum class SyncEndpointError {
    BLANK,
    INVALID_URL,
    UNSUPPORTED_SCHEME,
    MISSING_HOST,
    EMBEDDED_CREDENTIALS,
    QUERY_OR_FRAGMENT_NOT_ALLOWED,
    CLEARTEXT_NOT_ALLOWED,
}

sealed interface SyncEndpointResult {
    data class Valid(val endpoint: SyncEndpoint) : SyncEndpointResult

    data class Invalid(val error: SyncEndpointError) : SyncEndpointResult
}

/**
 * A validated sync endpoint. All request targets are rebuilt from parsed
 * components, so credentials, a query string, or a fragment can never survive
 * normalization.
 *
 * [batchUrl] stays the canonical transaction target for compatibility with the
 * existing configuration/UI; [profilesUrl] and [categoriesUrl] are derived
 * from the same base path.
 */
data class SyncEndpoint(
    val batchUrl: String,
    val profilesUrl: String,
    val categoriesUrl: String,
    val scheme: String,
    val host: String,
    val port: Int,
) {
    fun urlFor(entityType: OutboxEntityType): String =
        when (entityType) {
            OutboxEntityType.TRANSACTION -> batchUrl
            OutboxEntityType.PROFILE -> profilesUrl
            OutboxEntityType.CATEGORY -> categoriesUrl
        }

    /**
     * Normalized configuration value that reproduces [batchUrl] when parsed
     * again. The setup screen persists this instead of the user's raw input.
     */
    val baseUrl: String
        get() {
            val suffix = BATCH_SUFFIXES.firstOrNull { batchUrl.endsWith(it, ignoreCase = true) }
            return if (suffix != null) batchUrl.dropLast(suffix.length) else batchUrl
        }

    /** Canonical `scheme://host[:port]`; useful for diagnostics/UI in Phase 6. */
    val origin: String
        get() {
            val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
            val defaultPort = if (scheme == "https") 443 else 80
            return if (port == defaultPort) "$scheme://$hostPart" else "$scheme://$hostPart:$port"
        }

    private companion object {
        val BATCH_SUFFIXES = listOf(
            "/transactions:batch",
            "/profiles:batch",
            "/categories:batch",
        )
    }
}

/**
 * Strict sync base-URL normalization.
 *
 * - blank means sync is disabled ([SyncEndpointError.BLANK]);
 * - accepts only http/https with a real host;
 * - rejects credentials, query strings, and fragments (a token can never ride
 *   along in the URL);
 * - rejects cleartext HTTP unless the caller explicitly allows loopback
 *   (debug builds), which keeps release builds TLS-only;
 * - derives the batch paths:
 *   - empty or root base path -> `/v1/{transactions,profiles,categories}:batch`;
 *   - a path ending in `/v1` -> append the batch suffixes;
 *   - any full `.../transactions:batch`, `.../profiles:batch`, or
 *     `.../categories:batch` URL is reduced to its base path;
 *   - any other path -> append the batch suffixes.
 */
object SyncEndpointParser {

    private const val TRANSACTIONS_SUFFIX = "/transactions:batch"
    private const val PROFILES_SUFFIX = "/profiles:batch"
    private const val CATEGORIES_SUFFIX = "/categories:batch"
    private const val DEFAULT_BASE_PATH = "/v1"

    private val KNOWN_SUFFIXES = listOf(
        TRANSACTIONS_SUFFIX,
        PROFILES_SUFFIX,
        CATEGORIES_SUFFIX,
    )

    fun parse(rawBaseUrl: String, allowCleartextLoopback: Boolean = false): SyncEndpointResult {
        val trimmed = rawBaseUrl.trim()
        if (trimmed.isEmpty()) return SyncEndpointResult.Invalid(SyncEndpointError.BLANK)

        // Remove trailing path separators, but never the two slashes of a scheme.
        val withoutTrailingSlashes = trimmed.trimEnd('/')
        if (withoutTrailingSlashes.isEmpty() || withoutTrailingSlashes.endsWith(":")) {
            return SyncEndpointResult.Invalid(SyncEndpointError.INVALID_URL)
        }

        val uri = try {
            URI(withoutTrailingSlashes)
        } catch (_: URISyntaxException) {
            return SyncEndpointResult.Invalid(SyncEndpointError.INVALID_URL)
        } catch (_: IllegalArgumentException) {
            return SyncEndpointResult.Invalid(SyncEndpointError.INVALID_URL)
        }

        val scheme = uri.scheme?.lowercase()
            ?: return SyncEndpointResult.Invalid(SyncEndpointError.INVALID_URL)
        if (scheme != "https" && scheme != "http") {
            return SyncEndpointResult.Invalid(SyncEndpointError.UNSUPPORTED_SCHEME)
        }
        if (uri.userInfo != null) {
            return SyncEndpointResult.Invalid(SyncEndpointError.EMBEDDED_CREDENTIALS)
        }
        if (uri.query != null || uri.fragment != null) {
            return SyncEndpointResult.Invalid(SyncEndpointError.QUERY_OR_FRAGMENT_NOT_ALLOWED)
        }

        val host = uri.host?.lowercase()?.trim()
        if (host.isNullOrEmpty()) {
            return SyncEndpointResult.Invalid(SyncEndpointError.MISSING_HOST)
        }

        val explicitPort = uri.port
        if (explicitPort != -1 && (explicitPort < 1 || explicitPort > 65_535)) {
            return SyncEndpointResult.Invalid(SyncEndpointError.INVALID_URL)
        }
        val port = if (explicitPort == -1) defaultPort(scheme) else explicitPort

        if (scheme == "http" && !(allowCleartextLoopback && isLoopbackHost(host))) {
            return SyncEndpointResult.Invalid(SyncEndpointError.CLEARTEXT_NOT_ALLOWED)
        }

        val rawPath = (uri.rawPath ?: "").trimEnd('/')
        val matchedSuffix = KNOWN_SUFFIXES.firstOrNull {
            rawPath.endsWith(it, ignoreCase = true)
        }
        val basePath = when {
            matchedSuffix != null -> rawPath.dropLast(matchedSuffix.length)
            rawPath.isEmpty() -> DEFAULT_BASE_PATH
            else -> rawPath
        }

        val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        val origin = if (port == defaultPort(scheme)) {
            "$scheme://$hostPart"
        } else {
            "$scheme://$hostPart:$port"
        }

        return SyncEndpointResult.Valid(
            SyncEndpoint(
                batchUrl = origin + basePath + TRANSACTIONS_SUFFIX,
                profilesUrl = origin + basePath + PROFILES_SUFFIX,
                categoriesUrl = origin + basePath + CATEGORIES_SUFFIX,
                scheme = scheme,
                host = host,
                port = port,
            ),
        )
    }

    private fun defaultPort(scheme: String): Int = if (scheme == "https") 443 else 80

    private fun isLoopbackHost(host: String): Boolean = when (
        host.trim().removeSurrounding("[", "]").trimEnd('.').lowercase()
    ) {
        "localhost", "127.0.0.1", "::1", "0:0:0:0:0:0:0:1" -> true
        else -> false
    }
}
