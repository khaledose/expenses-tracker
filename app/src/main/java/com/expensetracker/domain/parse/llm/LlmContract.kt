package com.expensetracker.domain.parse.llm

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.parse.ParseInput
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime

/**
 * Shared contract for local and remote LLM providers. Phase 3 supplies real
 * implementations; Phase 2 only defines the boundary.
 */
interface LlmParser {
    val descriptor: LlmDescriptor

    suspend fun parse(request: LlmParseRequest): RawLlmResult
}

data class LlmDescriptor(
    val provider: String,
    val model: String,
    val promptVersion: String = PromptBuilder.PROMPT_VERSION,
    val parserMode: ParserMode = ParserMode.LOCAL_LLM,
)

/** Everything a provider needs. Prompts are built once and never persisted. */
data class LlmParseRequest(
    val systemPrompt: String,
    val userPrompt: String,
    val promptVersion: String,
    val input: ParseInput,
)

/** Decoded envelope from a provider; [rawText] is the model output only. */
data class RawLlmResult(
    val rawText: String,
) {
    val text: String get() = rawText
}

/** Validated, typed view of the model's JSON object. */
data class LlmParsedFields(
    val isTransaction: Boolean,
    val merchant: String? = null,
    val amount: BigDecimal? = null,
    val currency: String? = null,
    val direction: Direction? = null,
    val category: Category? = null,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val instrumentLast4: String? = null,
    val reference: String? = null,
)
