package com.expensetracker.data.llm.remote

import java.net.URI
import java.net.URISyntaxException

/** Why a user-entered remote LLM URL was rejected. Never contains the URL itself. */
enum class RemoteEndpointError {
    BLANK,
    INVALID_URL,
    UNSUPPORTED_SCHEME,
    MISSING_HOST,
    EMBEDDED_CREDENTIALS,
    QUERY_OR_FRAGMENT_NOT_ALLOWED,
    CLEARTEXT_NOT_ALLOWED,
}

sealed interface RemoteEndpointResult {
    data class Valid(val endpoint: RemoteEndpoint) : RemoteEndpointResult

    data class Invalid(val error: RemoteEndpointError) : RemoteEndpointResult
}

/**
 * A validated OpenAI-compatible endpoint. [origin] is the canonical
 * `scheme://host[:port]` used for capability caching and consent comparison;
 * default ports are omitted.
 *
 * [baseUrl] is the normalized configuration value (without
 * `/chat/completions`), [chatCompletionsUrl] and [modelsUrl] are the derived
 * request targets. All three are rebuilt from parsed components, so a query
 * string or embedded credentials can never survive normalization.
 */
data class RemoteEndpoint(
    val baseUrl: String,
    val chatCompletionsUrl: String,
    val modelsUrl: String,
    val scheme: String,
    val host: String,
    val port: Int,
    val origin: String,
    val basePath: String,
) {
    /** In-memory capability cache key: normalized endpoint plus model id. */
    fun capabilityKey(modelId: String): String = "$origin$basePath|$modelId"

    /**
     * Canonical value to persist in `ParserSettings.consentHost`. Storing the
     * origin (not just the host) keeps scheme and port changes from silently
     * reusing consent.
     */
    val consentOrigin: String get() = origin
}

/**
 * Strict base-URL normalization for the remote parser.
 *
 * - trims whitespace and trailing slashes;
 * - accepts `https://host/v1` and derives `/chat/completions` + `/models`;
 * - accepts a pasted `.../chat/completions` URL and derives `/models` from it;
 * - accepts only http/https with a real host;
 * - rejects credentials, query strings, and fragments (an API key can never
 *   ride along in the URL);
 * - rejects cleartext HTTP unless the caller explicitly allows loopback
 *   (debug builds), which keeps release builds TLS-only.
 */
object RemoteEndpointParser {

    private const val CHAT_SUFFIX = "/chat/completions"
    private const val MODELS_SUFFIX = "/models"

    fun parse(rawBaseUrl: String, allowCleartextLoopback: Boolean = false): RemoteEndpointResult {
        val trimmed = rawBaseUrl.trim()
        if (trimmed.isEmpty()) return RemoteEndpointResult.Invalid(RemoteEndpointError.BLANK)

        // Remove trailing path separators, but never the two slashes of a scheme.
        val withoutTrailingSlashes = trimmed.trimEnd('/')
        if (withoutTrailingSlashes.isEmpty() || withoutTrailingSlashes.endsWith(":")) {
            return RemoteEndpointResult.Invalid(RemoteEndpointError.INVALID_URL)
        }

        val uri = try {
            URI(withoutTrailingSlashes)
        } catch (_: URISyntaxException) {
            return RemoteEndpointResult.Invalid(RemoteEndpointError.INVALID_URL)
        } catch (_: IllegalArgumentException) {
            return RemoteEndpointResult.Invalid(RemoteEndpointError.INVALID_URL)
        }

        val scheme = uri.scheme?.lowercase()
            ?: return RemoteEndpointResult.Invalid(RemoteEndpointError.INVALID_URL)
        if (scheme != "https" && scheme != "http") {
            return RemoteEndpointResult.Invalid(RemoteEndpointError.UNSUPPORTED_SCHEME)
        }
        if (uri.userInfo != null) {
            return RemoteEndpointResult.Invalid(RemoteEndpointError.EMBEDDED_CREDENTIALS)
        }
        if (uri.query != null || uri.fragment != null) {
            return RemoteEndpointResult.Invalid(RemoteEndpointError.QUERY_OR_FRAGMENT_NOT_ALLOWED)
        }

        val host = uri.host?.lowercase()?.trim()
        if (host.isNullOrEmpty()) {
            return RemoteEndpointResult.Invalid(RemoteEndpointError.MISSING_HOST)
        }

        val explicitPort = uri.port
        if (explicitPort != -1 && (explicitPort < 1 || explicitPort > 65_535)) {
            return RemoteEndpointResult.Invalid(RemoteEndpointError.INVALID_URL)
        }
        val port = if (explicitPort == -1) defaultPort(scheme) else explicitPort

        if (scheme == "http" && !(allowCleartextLoopback && isLoopbackHost(host))) {
            return RemoteEndpointResult.Invalid(RemoteEndpointError.CLEARTEXT_NOT_ALLOWED)
        }

        val rawPath = (uri.rawPath ?: "").trimEnd('/')
        val (basePath, chatPath) = when {
            rawPath.endsWith(CHAT_SUFFIX, ignoreCase = true) ->
                rawPath.substring(0, rawPath.length - CHAT_SUFFIX.length) to rawPath

            rawPath.isEmpty() -> "" to CHAT_SUFFIX
            else -> rawPath to rawPath + CHAT_SUFFIX
        }

        val origin = buildOrigin(scheme, host, port)
        return RemoteEndpointResult.Valid(
            RemoteEndpoint(
                baseUrl = origin + basePath,
                chatCompletionsUrl = origin + chatPath,
                modelsUrl = origin + if (basePath.isEmpty()) MODELS_SUFFIX else basePath + MODELS_SUFFIX,
                scheme = scheme,
                host = host,
                port = port,
                origin = origin,
                basePath = basePath,
            ),
        )
    }

    /**
     * Consent comparison. `ParserSettings.consentHost` should hold
     * [RemoteEndpoint.consentOrigin] (`scheme://host[:port]`). A legacy
     * host-only value is accepted only for the canonical HTTPS default-port
     * origin, so switching to HTTP or a different port cannot silently reuse it.
     */
    fun consentGranted(consent: String?, endpoint: RemoteEndpoint): Boolean {
        val value = consent?.trim()?.trimEnd('/') ?: return false
        if (value.isEmpty()) return false

        if (value.contains("://")) {
            val parsed = when (val result = parse(value, allowCleartextLoopback = true)) {
                is RemoteEndpointResult.Valid -> result.endpoint
                is RemoteEndpointResult.Invalid -> return false
            }
            return parsed.origin.equals(endpoint.origin, ignoreCase = true)
        }

        // Host-only consent grants only https on the default port.
        if (endpoint.scheme != "https" || endpoint.port != 443) return false
        return normalizeHost(value).equals(endpoint.host, ignoreCase = true)
    }

    private fun defaultPort(scheme: String): Int = if (scheme == "https") 443 else 80

    private fun buildOrigin(scheme: String, host: String, port: Int): String {
        val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return if (port == defaultPort(scheme)) {
            "$scheme://$hostPart"
        } else {
            "$scheme://$hostPart:$port"
        }
    }

    private fun normalizeHost(value: String): String =
        value.trim().removeSurrounding("[", "]").trimEnd('.').lowercase()

    private fun isLoopbackHost(host: String): Boolean = when (normalizeHost(host)) {
        "localhost", "127.0.0.1", "::1", "0:0:0:0:0:0:0:1" -> true
        else -> false
    }
}
