package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TransactionDraft
import java.time.Instant

/**
 * Deterministic parsers for the four locked templates. Each parser isolates
 * the transaction clause before reading money so available balance/limit
 * figures can never become the transaction amount.
 */
class RulesParser(
    private val detector: TemplateDetector = TemplateDetector,
) {

    fun parse(
        input: ParseInput,
        normalizedBody: String,
        now: Instant,
        categoryRules: CategoryRules = CategoryRules.DEFAULT,
    ): RuleParseResult =
        when (val detection = detector.detect(input.bank, normalizedBody)) {
            is TemplateDetection.Matched ->
                parseTemplate(detection.template, input, normalizedBody, now, categoryRules)

            is TemplateDetection.NoMatch ->
                if (input.bank.templates.contains(SmsTemplate.GENERIC_TEMPLATE_ID)) {
                    // Auto-created bank: no locked template is allowed, so the
                    // generic rule parser owns this body. A locked pattern that
                    // physically matched is still parsed generically because the
                    // bank never opted into that template.
                    GenericRuleParser.parse(input, normalizedBody, now, categoryRules)
                } else {
                    RuleParseResult(
                        template = null,
                        draft = null,
                        needsLlmReasons = setOf(detection.reason),
                        failure = detection.failure,
                    )
                }
        }

    private fun parseTemplate(
        template: SmsTemplate,
        input: ParseInput,
        body: String,
        now: Instant,
        categoryRules: CategoryRules,
    ): RuleParseResult {
        val zone = input.bank.zoneId()
        val dateTime = DateTimeExtractor.extract(
            body = body,
            datePattern = when (template) {
                SmsTemplate.INSTAPAY_TRANSFER_AR -> DateTimeExtractor.DASH_DATE
                else -> DateTimeExtractor.SLASH_DATE
            },
            zone = zone,
            receivedAt = input.receivedAt,
        )

        val money = MoneyParser.extract(moneyClause(template, body))
        val merchant = when (template) {
            SmsTemplate.CIB_CREDIT_CARD_CHARGE_EN -> MerchantExtractor.cibCreditCard(body)
            SmsTemplate.CIB_DEBIT_CARD_CHARGE_AR -> MerchantExtractor.cibDebitCard(body)
            SmsTemplate.HSBC_CREDIT_CARD_USE_EN -> MerchantExtractor.hsbcCreditCard(body)
            SmsTemplate.INSTAPAY_TRANSFER_AR -> null
        }
        val category = CategoryResolver.resolve(template, merchant, categoryRules)
        val last4 = InstrumentExtractor.last4(body)
        val reference = InstrumentExtractor.reference(body)

        return buildResult(
            template = template,
            input = input,
            money = money,
            dateTime = dateTime,
            merchant = merchant,
            direction = DirectionDetector.detect(body),
            category = category,
            last4 = last4,
            reference = reference,
            now = now,
        )
    }

    private fun buildResult(
        template: SmsTemplate,
        input: ParseInput,
        money: MoneyExtraction,
        dateTime: ParsedDateTime,
        merchant: String?,
        direction: Direction,
        category: CategoryDecision,
        last4: String?,
        reference: String?,
        now: Instant,
    ): RuleParseResult {
        val reasons = mutableSetOf<NeedsLlmReason>()
        val failure: ParseFailure?
        val amountMinor: Long?
        val currency: String?

        when (money) {
            is MoneyExtraction.Found -> {
                amountMinor = money.money.amountMinor
                currency = money.money.currency
                failure = null
            }

            MoneyExtraction.Missing -> {
                amountMinor = null
                currency = null
                reasons += NeedsLlmReason.MISSING_AMOUNT
                failure = ParseFailure(ParseFailureCode.MISSING_AMOUNT)
            }

            is MoneyExtraction.MissingCurrency -> {
                amountMinor = null
                currency = null
                reasons += NeedsLlmReason.MISSING_CURRENCY
                failure = ParseFailure(ParseFailureCode.MISSING_CURRENCY)
            }

            is MoneyExtraction.InvalidAmount -> {
                amountMinor = null
                currency = money.currency
                reasons += NeedsLlmReason.INVALID_AMOUNT
                failure = ParseFailure(ParseFailureCode.INVALID_AMOUNT, money.currency)
            }
        }

        if (template.expectsMerchant && merchant == null) {
            reasons += NeedsLlmReason.MISSING_MERCHANT
        }
        if (direction == Direction.UNKNOWN) {
            reasons += NeedsLlmReason.UNKNOWN_DIRECTION
        }
        if (template.channel == Channel.CARD && last4 == null) {
            reasons += NeedsLlmReason.MISSING_INSTRUMENT
        }
        if (category.category == Category.OTHER) {
            reasons += NeedsLlmReason.AMBIGUOUS_CATEGORY
        }

        val extraction = RuleExtraction(
            amountMinor = amountMinor,
            currency = currency,
            direction = direction,
            occurredAt = dateTime.occurredAt,
            occurredOn = dateTime.occurredOn,
            occurredTime = dateTime.occurredTime,
            timePrecision = dateTime.timePrecision,
            merchant = merchant,
            merchantExpected = template.expectsMerchant,
            category = category.category,
            categoryLowConfidence = category.lowConfidence,
            instrumentLast4 = last4,
            reference = reference,
        )

        if (amountMinor == null || currency == null) {
            return RuleParseResult(
                template = template,
                draft = null,
                needsLlmReasons = reasons,
                failure = failure,
                extraction = extraction,
            )
        }

        return RuleParseResult(
            template = template,
            draft = buildDraft(template, input, extraction, now),
            needsLlmReasons = reasons,
            failure = null,
            extraction = extraction,
        )
    }

    private fun buildDraft(
        template: SmsTemplate,
        input: ParseInput,
        extraction: RuleExtraction,
        now: Instant,
    ): TransactionDraft {
        val amountMinor = requireNotNull(extraction.amountMinor)
        val currency = requireNotNull(extraction.currency)
        val complete = isComplete(template, extraction)

        var confidence = if (extraction.categoryLowConfidence) 0.60 else 0.95
        if (extraction.direction == Direction.UNKNOWN) confidence -= 0.20
        if (template.expectsMerchant && extraction.merchant == null) confidence -= 0.10
        if (template.channel == Channel.CARD && extraction.instrumentLast4 == null) confidence -= 0.05
        confidence = confidence.coerceIn(0.10, 0.99)

        return TransactionDraft(
            bankId = input.bank.id,
            occurredAt = extraction.occurredAt,
            occurredOn = extraction.occurredOn,
            occurredTime = extraction.occurredTime,
            timePrecision = extraction.timePrecision,
            receivedAt = input.receivedAt,
            amountMinor = amountMinor,
            currency = currency,
            direction = extraction.direction,
            merchant = extraction.merchant,
            merchantNormalized = extraction.merchant?.let(SmsNormalizer::normalizeMerchant),
            category = extraction.category,
            channel = template.channel,
            instrumentType = template.instrumentType,
            instrumentLast4 = extraction.instrumentLast4,
            reference = extraction.reference,
            parseStatus = if (complete) ParseStatus.PARSED else ParseStatus.PARTIAL,
            confidence = confidence,
            parserMode = ParserMode.RULES,
            parserVersion = ParserVersions.RULES,
            createdAt = now,
            updatedAt = now,
        )
    }

    private fun isComplete(template: SmsTemplate, extraction: RuleExtraction): Boolean {
        val amountPresent = (extraction.amountMinor ?: 0L) > 0 && !extraction.currency.isNullOrBlank()
        val directionPresent = extraction.direction != Direction.UNKNOWN
        val instrumentPresent = template.channel != Channel.CARD || extraction.instrumentLast4 != null
        val merchantPresent = !template.expectsMerchant || extraction.merchant != null
        return amountPresent && directionPresent && instrumentPresent && merchantPresent
    }

    private fun moneyClause(template: SmsTemplate, body: String): String? = when (template) {
        SmsTemplate.CIB_CREDIT_CARD_CHARGE_EN ->
            Regex("""(?i)was\s+charged\s+for\s+(.+?)\s+at\s+""").find(body)?.groupValues?.get(1)
                ?: Regex("""(?i)was\s+charged\s+for\s+(.+)$""").find(body)?.groupValues?.get(1)

        SmsTemplate.HSBC_CREDIT_CARD_USE_EN ->
            Regex("""(?i)has\s+been\s+used\s+for\s+(.+?)\s+on\s+""").find(body)?.groupValues?.get(1)
                ?: Regex("""(?i)has\s+been\s+used\s+for\s+(.+)$""").find(body)?.groupValues?.get(1)

        SmsTemplate.CIB_DEBIT_CARD_CHARGE_AR ->
            Regex("""تم\s+خصم\s+مبلغ\s+(.+?)\s+من\s+بطاقة""").find(body)?.groupValues?.get(1)
                ?: Regex("""تم\s+خصم\s+مبلغ\s+(.+)$""").find(body)?.groupValues?.get(1)

        SmsTemplate.INSTAPAY_TRANSFER_AR ->
            Regex("""بمبلغ\s+(.+?)\s+(?:من|إلى)\s+حسابك""").find(body)?.groupValues?.get(1)
                ?: Regex("""بمبلغ\s+(.+?)(?:\s+برقم\s+مرجعي|\s+بتاريخ|$)""")
                    .find(body)?.groupValues?.get(1)
    }
}
