package com.expensetracker.domain.parse

import com.expensetracker.domain.model.BankProfile
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionDraft
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * One inbound SMS handed to the parser. The sender is the raw SMS sender
 * (untrimmed); [bank] was already resolved by exact sender matching before the
 * pipeline runs. The raw [body] is never mutated, so later phases can persist
 * it unchanged.
 */
data class ParseInput(
    val sender: String,
    val body: String,
    val receivedAt: Instant,
    val bank: BankProfile,
)

/** Version string recorded on rule-produced transactions. */
object ParserVersions {
    const val RULES: String = "rules-1.0"

    /** Generic path for senders without a locked template. */
    const val GENERIC: String = "rules-generic-1.0"
    const val LLM: String = "llm-1.0"
}

/** Why the deterministic parser wants an LLM second opinion. */
enum class NeedsLlmReason {
    UNKNOWN_TEMPLATE,
    UNSUPPORTED_TEMPLATE,
    MISSING_AMOUNT,
    INVALID_AMOUNT,
    MISSING_CURRENCY,
    MISSING_MERCHANT,
    AMBIGUOUS_CATEGORY,
    UNKNOWN_DIRECTION,
    MISSING_INSTRUMENT,
}

enum class ParseFailureCode {
    UNKNOWN_SENDER,
    UNKNOWN_TEMPLATE,
    UNSUPPORTED_TEMPLATE,
    MISSING_AMOUNT,
    INVALID_AMOUNT,
    MISSING_CURRENCY,
    NOT_A_TRANSACTION,
    INVALID_LLM_RESPONSE,
    LLM_UNAVAILABLE,
}

/**
 * Clean, log-safe parse failure. Never contains the SMS body or extracted
 * values; [detail] is limited to structural information such as a template id.
 */
data class ParseFailure(
    val code: ParseFailureCode,
    val detail: String? = null,
)

/** Why an optional LLM call did not contribute to the final draft. */
enum class LlmFailureReason {
    UNAVAILABLE,
    INVALID_RESPONSE,
    NOT_A_TRANSACTION,
}

/**
 * Deterministic extraction before the draft is built. Kept even when the draft
 * is null (for example a missing amount) so the merge layer can still honour
 * "rules win" for the fields the rules did find.
 */
data class RuleExtraction(
    val amountMinor: Long?,
    val currency: String?,
    val direction: Direction,
    val occurredAt: Instant,
    val occurredOn: LocalDate,
    val occurredTime: LocalTime,
    val timePrecision: TimePrecision,
    val merchant: String?,
    val merchantExpected: Boolean,
    val category: Category,
    val categoryLowConfidence: Boolean,
    val instrumentLast4: String?,
    val reference: String?,
)

/** Result of template detection plus the deterministic rule parser. */
data class RuleParseResult(
    val template: SmsTemplate?,
    val draft: TransactionDraft?,
    val needsLlmReasons: Set<NeedsLlmReason> = emptySet(),
    val failure: ParseFailure? = null,
    val extraction: RuleExtraction? = null,
) {
    val needsLlm: Boolean get() = needsLlmReasons.isNotEmpty()
}

/** Metadata describing how the final draft was produced. */
data class ParserMetadata(
    val parserMode: ParserMode,
    val parserVersion: String,
    val templateId: String?,
    val llmUsed: Boolean = false,
    val llmAttempted: Boolean = false,
    val llmProvider: String? = null,
    val llmModel: String? = null,
    val promptVersion: String? = null,
)

/** Final pipeline output. [draft] is null only when parsing failed. */
data class ParserResult(
    val draft: TransactionDraft?,
    val metadata: ParserMetadata,
    val failure: ParseFailure? = null,
    val needsLlmReasons: Set<NeedsLlmReason> = emptySet(),
    val llmFailure: LlmFailureReason? = null,
) {
    val isSuccess: Boolean get() = draft != null && failure == null
}

/** Descriptive alias used by later phases when they consume the pipeline. */
typealias ParserOutcome = ParserResult
