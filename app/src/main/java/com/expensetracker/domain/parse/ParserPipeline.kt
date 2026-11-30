package com.expensetracker.domain.parse

import com.expensetracker.domain.config.BankDirectory
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionDraft
import com.expensetracker.domain.parse.llm.LlmDescriptor
import com.expensetracker.domain.parse.llm.LlmFieldValidator
import com.expensetracker.domain.parse.llm.LlmParseRequest
import com.expensetracker.domain.parse.llm.LlmParsedFields
import com.expensetracker.domain.parse.llm.LlmParser
import com.expensetracker.domain.parse.llm.LlmResponseParseResult
import com.expensetracker.domain.parse.llm.LlmResponseParser
import com.expensetracker.domain.parse.llm.LlmValidationResult
import com.expensetracker.domain.parse.llm.PromptBuilder
import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Rule-first ingestion pipeline. Rules are authoritative for money, currency,
 * date/time, direction, bank, channel and instrument. The optional [LlmParser]
 * is only consulted when the deterministic result is unknown, incomplete, or
 * ambiguous; it can fill merchant/category and recognise transactions for
 * otherwise unsupported templates.
 */
class ParserPipeline(
    private val llmParser: LlmParser? = null,
    private val rulesParser: RulesParser = RulesParser(),
    private val promptBuilder: PromptBuilder = PromptBuilder(),
    private val responseParser: LlmResponseParser = LlmResponseParser(),
    private val validator: LlmFieldValidator = LlmFieldValidator(),
    private val categoryRules: CategoryRules = CategoryRules.DEFAULT,
) {

    /**
     * Sender-aware entry point for Phase 4. Unknown senders are rejected
     * before any template matching or LLM call.
     */
    suspend fun parse(
        sender: String,
        body: String,
        receivedAt: Instant,
        directory: BankDirectory,
        now: Instant = Instant.now(),
    ): ParserResult {
        val bank = directory.bankForSender(sender)
            ?: return ParserResult(
                draft = null,
                metadata = ParserMetadata(
                    parserMode = ParserMode.RULES,
                    parserVersion = ParserVersions.RULES,
                    templateId = null,
                ),
                failure = ParseFailure(ParseFailureCode.UNKNOWN_SENDER),
            )
        return parse(
            input = ParseInput(
                sender = sender,
                body = body,
                receivedAt = receivedAt,
                bank = bank,
            ),
            now = now,
        )
    }

    suspend fun parse(input: ParseInput, now: Instant = Instant.now()): ParserResult {
        val normalizedBody = SmsNormalizer.normalize(input.body)
        val rules = rulesParser.parse(input, normalizedBody, now, categoryRules)

        val parser = llmParser ?: return rulesOnly(rules)
        if (!shouldCallLlm(rules)) return rulesOnly(rules)

        val request: LlmParseRequest = promptBuilder.build(input, rules.template)
        val raw = try {
            parser.parse(request)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        } ?: return fallback(rules, LlmFailureReason.UNAVAILABLE)

        val json = when (val parsed = responseParser.parse(raw.rawText)) {
            is LlmResponseParseResult.Success -> parsed.json
            is LlmResponseParseResult.Failure -> return fallback(
                rules,
                LlmFailureReason.INVALID_RESPONSE,
            )
        }

        val fields = when (val validated = validator.validate(json)) {
            is LlmValidationResult.Valid -> validated.fields
            is LlmValidationResult.Invalid -> return fallback(
                rules,
                LlmFailureReason.INVALID_RESPONSE,
            )
        }

        if (!fields.isTransaction) {
            if (rules.draft != null) {
                val base = rulesOnly(rules)
                return base.copy(
                    metadata = base.metadata.copy(llmAttempted = true),
                    llmFailure = LlmFailureReason.NOT_A_TRANSACTION,
                )
            }
            return ParserResult(
                draft = null,
                metadata = ParserMetadata(
                    parserMode = ParserMode.RULES,
                    parserVersion = ParserVersions.RULES,
                    templateId = rules.template?.id,
                    llmAttempted = true,
                ),
                failure = ParseFailure(ParseFailureCode.NOT_A_TRANSACTION),
                needsLlmReasons = rules.needsLlmReasons,
                llmFailure = LlmFailureReason.NOT_A_TRANSACTION,
            )
        }

        if (rules.draft != null && rules.extraction != null) {
            return merge(rules, fields, parser.descriptor, now)
        }
        return llmOnly(input, rules, fields, parser.descriptor, now)
    }

    private fun shouldCallLlm(rules: RuleParseResult): Boolean {
        if (rules.draft == null) return true
        val extraction = rules.extraction ?: return true
        if (extraction.category == Category.OTHER) return true
        return rules.needsLlmReasons.any {
            it == NeedsLlmReason.MISSING_MERCHANT ||
                it == NeedsLlmReason.MISSING_INSTRUMENT ||
                it == NeedsLlmReason.UNKNOWN_DIRECTION
        }
    }

    private fun rulesOnly(rules: RuleParseResult): ParserResult = ParserResult(
        draft = rules.draft,
        metadata = ParserMetadata(
            parserMode = ParserMode.RULES,
            parserVersion = ParserVersions.RULES,
            templateId = rules.template?.id,
            llmUsed = false,
            llmAttempted = false,
        ),
        failure = if (rules.draft == null) {
            rules.failure ?: ParseFailure(ParseFailureCode.UNKNOWN_TEMPLATE)
        } else {
            null
        },
        needsLlmReasons = rules.needsLlmReasons,
    )

    private fun fallback(rules: RuleParseResult, reason: LlmFailureReason): ParserResult {
        val failure = when (reason) {
            LlmFailureReason.UNAVAILABLE ->
                rules.failure ?: ParseFailure(ParseFailureCode.LLM_UNAVAILABLE)

            LlmFailureReason.INVALID_RESPONSE ->
                rules.failure ?: ParseFailure(ParseFailureCode.INVALID_LLM_RESPONSE)

            LlmFailureReason.NOT_A_TRANSACTION ->
                rules.failure ?: ParseFailure(ParseFailureCode.NOT_A_TRANSACTION)
        }

        if (rules.draft == null) {
            return ParserResult(
                draft = null,
                metadata = ParserMetadata(
                    parserMode = ParserMode.RULES,
                    parserVersion = ParserVersions.RULES,
                    templateId = rules.template?.id,
                    llmAttempted = true,
                ),
                failure = failure,
                needsLlmReasons = rules.needsLlmReasons,
                llmFailure = reason,
            )
        }

        return ParserResult(
            draft = rules.draft.copy(parserMode = ParserMode.RULES_FALLBACK),
            metadata = ParserMetadata(
                parserMode = ParserMode.RULES_FALLBACK,
                parserVersion = ParserVersions.RULES,
                templateId = rules.template?.id,
                llmUsed = false,
                llmAttempted = true,
            ),
            failure = null,
            needsLlmReasons = rules.needsLlmReasons,
            llmFailure = reason,
        )
    }

    private fun merge(
        rules: RuleParseResult,
        fields: LlmParsedFields,
        descriptor: LlmDescriptor,
        now: Instant,
    ): ParserResult {
        val base = requireNotNull(rules.draft)
        // Generic parsing has no locked template; the parsed channel still
        // decides whether a merchant is expected.
        val template = rules.template
        val expectsMerchant = template?.expectsMerchant ?: (base.channel != Channel.INSTAPAY)

        val merchant = when {
            base.merchant != null -> base.merchant
            expectsMerchant -> fields.merchant
            else -> null
        }
        val category = if (base.category == Category.OTHER && fields.category != null) {
            fields.category
        } else {
            base.category
        }
        // Rules are authoritative for the instrument; the LLM may only fill
        // merchant and category.
        val last4 = base.instrumentLast4

        var confidence = base.confidence
        if (category != base.category || merchant != base.merchant) {
            confidence = maxOf(confidence, 0.75)
        }

        val draft = base.copy(
            merchant = merchant,
            merchantNormalized = merchant?.let(SmsNormalizer::normalizeMerchant),
            category = category,
            instrumentLast4 = last4,
            parseStatus = parseStatus(base.channel, base.direction, last4, merchant),
            confidence = confidence,
            parserMode = descriptor.parserMode,
            llmProvider = descriptor.provider,
            llmModel = descriptor.model,
            promptVersion = descriptor.promptVersion,
            updatedAt = now,
        )

        return ParserResult(
            draft = draft,
            metadata = ParserMetadata(
                parserMode = descriptor.parserMode,
                parserVersion = ParserVersions.RULES,
                templateId = template?.id,
                llmUsed = true,
                llmAttempted = true,
                llmProvider = descriptor.provider,
                llmModel = descriptor.model,
                promptVersion = descriptor.promptVersion,
            ),
            failure = null,
            needsLlmReasons = rules.needsLlmReasons,
        )
    }

    private fun llmOnly(
        input: ParseInput,
        rules: RuleParseResult,
        fields: LlmParsedFields,
        descriptor: LlmDescriptor,
        now: Instant,
    ): ParserResult {
        val extraction = rules.extraction
        val currency = extraction?.currency ?: fields.currency
        val amountMinor = extraction?.amountMinor
            ?: fields.amount?.let { amount -> currency?.let { MoneyParser.toMinor(amount, it) } }

        if (amountMinor == null) {
            return ParserResult(
                draft = null,
                metadata = ParserMetadata(
                    parserMode = ParserMode.RULES,
                    parserVersion = ParserVersions.RULES,
                    templateId = rules.template?.id,
                    llmAttempted = true,
                ),
                failure = rules.failure ?: ParseFailure(ParseFailureCode.MISSING_AMOUNT),
                needsLlmReasons = rules.needsLlmReasons,
                llmFailure = LlmFailureReason.INVALID_RESPONSE,
            )
        }
        if (currency == null) {
            return ParserResult(
                draft = null,
                metadata = ParserMetadata(
                    parserMode = ParserMode.RULES,
                    parserVersion = ParserVersions.RULES,
                    templateId = rules.template?.id,
                    llmAttempted = true,
                ),
                failure = rules.failure ?: ParseFailure(ParseFailureCode.MISSING_CURRENCY),
                needsLlmReasons = rules.needsLlmReasons,
                llmFailure = LlmFailureReason.INVALID_RESPONSE,
            )
        }

        val channel = rules.template?.channel ?: inferChannel(input.body)
        val last4 = extraction?.instrumentLast4 ?: fields.instrumentLast4
        val instrumentType = rules.template?.instrumentType ?: inferInstrument(channel, last4)
        val merchant = when {
            channel == Channel.INSTAPAY -> null
            extraction?.merchant != null -> extraction.merchant
            else -> fields.merchant
        }
        val category = when {
            extraction != null && extraction.category != Category.OTHER -> extraction.category
            fields.category != null -> fields.category
            extraction != null -> extraction.category
            else -> Category.OTHER
        }
        val direction = when {
            extraction != null && extraction.direction != Direction.UNKNOWN -> extraction.direction
            fields.direction != null -> fields.direction
            else -> Direction.UNKNOWN
        }
        val dateTime = if (extraction != null) {
            ParsedDateTime(
                occurredAt = extraction.occurredAt,
                occurredOn = extraction.occurredOn,
                occurredTime = extraction.occurredTime,
                timePrecision = extraction.timePrecision,
            )
        } else {
            dateTimeFromLlm(input, fields)
        }
        val status = if (
            direction != Direction.UNKNOWN &&
            (channel == Channel.INSTAPAY || (last4 != null && merchant != null))
        ) {
            ParseStatus.PARSED
        } else {
            ParseStatus.PARTIAL
        }

        val draft = TransactionDraft(
            bankId = input.bank.id,
            occurredAt = dateTime.occurredAt,
            occurredOn = dateTime.occurredOn,
            occurredTime = dateTime.occurredTime,
            timePrecision = dateTime.timePrecision,
            receivedAt = input.receivedAt,
            amountMinor = amountMinor,
            currency = currency,
            direction = direction,
            merchant = merchant,
            merchantNormalized = merchant?.let(SmsNormalizer::normalizeMerchant),
            category = category,
            channel = channel,
            instrumentType = instrumentType,
            instrumentLast4 = last4,
            reference = extraction?.reference ?: fields.reference,
            parseStatus = status,
            confidence = if (status == ParseStatus.PARSED) 0.75 else 0.50,
            parserMode = descriptor.parserMode,
            parserVersion = ParserVersions.LLM,
            llmProvider = descriptor.provider,
            llmModel = descriptor.model,
            promptVersion = descriptor.promptVersion,
            createdAt = now,
            updatedAt = now,
        )

        return ParserResult(
            draft = draft,
            metadata = ParserMetadata(
                parserMode = descriptor.parserMode,
                parserVersion = ParserVersions.LLM,
                templateId = rules.template?.id,
                llmUsed = true,
                llmAttempted = true,
                llmProvider = descriptor.provider,
                llmModel = descriptor.model,
                promptVersion = descriptor.promptVersion,
            ),
            failure = null,
            needsLlmReasons = rules.needsLlmReasons,
        )
    }

    private fun dateTimeFromLlm(input: ParseInput, fields: LlmParsedFields): ParsedDateTime {
        val zone = input.bank.zoneId()
        val receivedLocal = input.receivedAt.atZone(zone)
        val receivedTime = receivedLocal.toLocalTime().truncatedTo(ChronoUnit.SECONDS)
        val date = fields.date
        if (date == null) {
            return ParsedDateTime(
                occurredAt = input.receivedAt,
                occurredOn = receivedLocal.toLocalDate(),
                occurredTime = receivedTime,
                timePrecision = TimePrecision.RECEIVED_TIMESTAMP,
            )
        }
        val time = fields.time
        val effectiveTime = time ?: receivedTime
        return ParsedDateTime(
            occurredAt = ZonedDateTime.of(date, effectiveTime, zone).toInstant(),
            occurredOn = date,
            occurredTime = effectiveTime,
            timePrecision = if (time != null) TimePrecision.EXACT else TimePrecision.RECEIVED_TIME,
        )
    }

    private fun parseStatus(
        channel: Channel,
        direction: Direction,
        last4: String?,
        merchant: String?,
    ): ParseStatus = if (
        direction != Direction.UNKNOWN &&
        (channel == Channel.INSTAPAY || (last4 != null && merchant != null))
    ) {
        ParseStatus.PARSED
    } else {
        ParseStatus.PARTIAL
    }

    private fun inferChannel(body: String): Channel {
        val instaPay = body.contains("تحويل لحظي") ||
            body.contains("instapay", ignoreCase = true) ||
            (body.contains("بمبلغ") && body.contains("حسابك"))
        return if (instaPay) Channel.INSTAPAY else Channel.CARD
    }

    private fun inferInstrument(channel: Channel, last4: String?): InstrumentType = when {
        channel == Channel.INSTAPAY -> InstrumentType.ACCOUNT
        last4 != null -> InstrumentType.CREDIT_CARD
        else -> InstrumentType.ACCOUNT
    }
}
