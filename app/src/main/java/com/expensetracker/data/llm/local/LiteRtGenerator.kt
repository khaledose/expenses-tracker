package com.expensetracker.data.llm.local

/** Typed local engine failure; never contains prompt or reply text. */
enum class LocalEngineFailure {
    MODEL_NOT_READY,
    ENGINE_CLOSED,
    OUT_OF_MEMORY,
    INITIALIZATION_FAILED,
    INFERENCE_FAILED,
}

class LocalEngineException(
    val failure: LocalEngineFailure,
    cause: Throwable? = null,
) : Exception(failure.name, cause)

/**
 * Injectable boundary around LiteRT-LM. Production uses
 * [LiteRtEngineGenerator]; unit tests provide a fake so no native library or
 * model file is ever needed.
 */
interface LiteRtGenerator {

    suspend fun generate(
        systemPrompt: String,
        userPrompt: String,
        jsonSchema: String,
    ): String

    /** Closes the loaded engine but allows a later lazy re-initialization. */
    fun release()

    /** Permanently closes this generator. */
    fun close()
}
