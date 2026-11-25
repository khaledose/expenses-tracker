package com.expensetracker.data.llm.remote

import com.expensetracker.domain.model.StructuredOutputMode

/**
 * Typed provider failures. Messages are constants or status codes only: no
 * prompt, response, URL query, API key, or sync token is ever embedded, so an
 * error can be surfaced in the setup screen or a log without redaction.
 */
sealed interface RemoteCallError {
    val message: String

    data object MissingApiKey : RemoteCallError {
        override val message: String = "API key is not configured"
    }

    data object BlankModelId : RemoteCallError {
        override val message: String = "Model ID is required"
    }

    data class InvalidBaseUrl(val reason: RemoteEndpointError) : RemoteCallError {
        override val message: String = "Base URL is not usable: ${reason.name.lowercase()}"
    }

    data object ConsentRequired : RemoteCallError {
        override val message: String = "Remote parsing requires consent for this endpoint"
    }

    data object Authentication : RemoteCallError {
        override val message: String = "Provider rejected the API key"
    }

    data object NotFound : RemoteCallError {
        override val message: String = "Provider endpoint or model was not found"
    }

    data class Rejected(val statusCode: Int) : RemoteCallError {
        override val message: String = "Provider rejected the request (HTTP $statusCode)"
    }

    data class RateLimited(val retryAfterSeconds: Long?) : RemoteCallError {
        override val message: String = "Provider rate limit reached"
    }

    data class ServerFailure(val statusCode: Int) : RemoteCallError {
        override val message: String = "Provider is unavailable (HTTP $statusCode)"
    }

    data object Timeout : RemoteCallError {
        override val message: String = "Provider request timed out"
    }

    data object NetworkFailure : RemoteCallError {
        override val message: String = "Provider could not be reached"
    }

    data object EmptyResponse : RemoteCallError {
        override val message: String = "Provider returned no model output"
    }

    data object InvalidResponse : RemoteCallError {
        override val message: String = "Provider returned an unreadable response envelope"
    }
}

/** Thrown by [RemoteLlmParser]; the pipeline treats any throwable as "LLM unavailable". */
class RemoteLlmException(
    val error: RemoteCallError,
    cause: Throwable? = null,
) : Exception(error.message, cause)

sealed interface RemoteChatResult {
    data class Success(
        val content: String,
        val structuredOutputMode: StructuredOutputMode,
    ) : RemoteChatResult

    data class Failure(val error: RemoteCallError) : RemoteChatResult
}

sealed interface RemoteModelsResult {
    data class Success(val models: List<String>) : RemoteModelsResult

    /** 404/405 means the provider has no model list; the user enters an id manually. */
    data class ManualModelRequired(val statusCode: Int) : RemoteModelsResult

    data class Failure(val error: RemoteCallError) : RemoteModelsResult
}

sealed interface RemoteConnectionTestResult {
    data class Success(
        val modelId: String,
        val structuredOutputMode: StructuredOutputMode,
        val latencyMillis: Long,
    ) : RemoteConnectionTestResult

    data class Failure(val error: RemoteCallError) : RemoteConnectionTestResult
}
