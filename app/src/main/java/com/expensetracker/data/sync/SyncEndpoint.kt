package com.expensetracker.data.sync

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
 * A validated sync endpoint. [batchUrl] is the exact request target rebuilt
 * from parsed components, so credentials, a query string, or a fragment can
 * never survive normalization.
 */
data class SyncEndpoint(
    val batchUrl: String,
    val scheme: String,
    val host: String,
    val port: Int,
) {
    private companion object {
        const val BATCH_SUFFIX = "/transactions:batch"
    }

    /**
     * Normalized configuration value that reproduces [batchUrl] when parsed
     * again. The setup screen persists this instead of the user's raw input.
     */
    val baseUrl: String
        get() = if (batchUrl.endsWith(BATCH_SUFFIX, ignoreCase = true)) {
            batchUrl.dropLast(BATCH_SUFFIX.length)
        } else {
            batchUrl
        }

    /** Canonical `scheme://host[:port]`; useful for diagnostics/UI in Phase 6. */
    val origin: String
        get() {
            val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
            val defaultPort = if (scheme == "https") 443 else 80
            return if (port == defaultPort) "$scheme://$hostPart" else "$scheme://$hostPart:$port"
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
 * - derives the batch path:
 *   - empty or root base path -> `/v1/transactions:batch`;
 *   - a path ending in `/v1` -> append `/transactions:batch`;
 *   - a full `.../transactions:batch` URL is accepted as-is;
 *   - any other path -> append `/transactions:batch`.
 */
object SyncEndpointParser {

    private const val BATCH_SUFFIX = "/transactions:batch"
    private const val DEFAULT_BATCH_PATH = "/v1/transactions:batch"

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
        val batchPath = when {
            rawPath.endsWith(BATCH_SUFFIX, ignoreCase = true) -> rawPath
            rawPath.isEmpty() -> DEFAULT_BATCH_PATH
            else -> rawPath + BATCH_SUFFIX
        }

        val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        val origin = if (port == defaultPort(scheme)) {
            "$scheme://$hostPart"
        } else {
            "$scheme://$hostPart:$port"
        }

        return SyncEndpointResult.Valid(
            SyncEndpoint(
                batchUrl = origin + batchPath,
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
