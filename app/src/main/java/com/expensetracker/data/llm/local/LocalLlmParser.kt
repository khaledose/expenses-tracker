package com.expensetracker.data.llm.local

import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.parse.llm.LlmDescriptor
import com.expensetracker.domain.parse.llm.LlmParseRequest
import com.expensetracker.domain.parse.llm.LlmParser
import com.expensetracker.domain.parse.llm.PromptBuilder
import com.expensetracker.domain.parse.llm.RawLlmResult
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local [LlmParser] backed by LiteRT-LM. It refuses to call the engine unless
 * the verified model file is ready, delegates all native work to the injected
 * [LiteRtGenerator], and returns raw model text for Phase 2 validation.
 */
@Singleton
class LocalLlmParser @Inject constructor(
    private val modelManager: LocalModelManager,
    private val generator: LiteRtGenerator,
) : LlmParser {

    override val descriptor: LlmDescriptor = LlmDescriptor(
        provider = PROVIDER,
        model = MODEL_ID,
        promptVersion = PromptBuilder.PROMPT_VERSION,
        parserMode = ParserMode.LOCAL_LLM,
    )

    override suspend fun parse(request: LlmParseRequest): RawLlmResult {
        if (modelManager.modelFileIfReady() == null) {
            throw LocalEngineException(LocalEngineFailure.MODEL_NOT_READY)
        }
        val text = generator.generate(
            systemPrompt = request.systemPrompt,
            userPrompt = request.userPrompt,
            jsonSchema = LocalExtractionSchema.JSON,
        )
        return RawLlmResult(text)
    }

    companion object {
        const val PROVIDER: String = "litert"
        const val MODEL_ID: String = "gemma-4-E4B-it"
    }
}

/** Exposes the singleton local parser to [com.expensetracker.data.llm.LlmRouter]. */
@Singleton
class LocalLlmParserFactory @Inject constructor(
    private val parser: LocalLlmParser,
) {
    fun create(): LocalLlmParser = parser
}
