package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionDraft
import java.time.Instant
import java.time.ZoneId

/**
 * Deterministic parser for senders/banks without a locked template.
 *
 * Money, currency, and date stay authoritative: the amount is the first
 * currency+number pair that is not inside a balance, fee, or instalment clause,
 * and the date comes from [DateTimeExtractor]. Direction, channel, instrument,
 * merchant, category, and reference are inferred only when the body supports
 * them.
 *
 * A declined/failed/cancelled authorisation keeps a draft so the user can see
 * it, but its confidence is capped at [DECLINED_CONFIDENCE] so it cannot post
 * without review.
 *
 * Confidence is deliberately lower than a locked template (0.55-0.75) because
 * the layout is unknown. The exact policy is:
 *
 * - base 0.55
 * - +0.10 when direction is known
 * - +0.05 when a last-4 is present
 * - +0.05 when a merchant is present, or the message is an InstaPay transfer
 * - +0.05 for an exact date+time, +0.02 for a date only
 * - capped to 0.75
 *
 * [ParseStatus.PARSED] follows the locked-template rule: a known direction and
 * either an InstaPay transfer or both a last-4 and a merchant.
 */
object GenericRuleParser {

    private const val CLAUSE_SEPARATORS = "\n\r;|.!?،"

    /**
     * Confidence for a declined, failed, or cancelled authorisation. Kept below
     * the default 0.65 threshold on purpose so the row is reviewed instead of
     * posted as a real movement of money.
     */
    private const val DECLINED_CONFIDENCE = 0.50

    private val BALANCE_MARKERS = Regex(
        """(?i)(?:available\s+(?:balance|limit|credit)|current\s+balance|card\s+balance|""" +
            """(?:card|credit)\s+limit|balance\s*(?:is|:)|limit\s*(?:is|:)|""" +
            """remaining\s+balance|""" +
            """الرصيد(?:\s+المتاح)?|الحد\s+(?:المتاح|الأقصى|الائتماني))""",
    )

    private val STANDALONE_NUMBER = Regex("""\d+(?:[.,\u00A0 ]\d+)*""")

    /**
     * Wording that introduces a fee rather than the purchase itself. A fee
     * amount listed before the purchase must not become the transaction amount.
     */
    private val FEE_MARKERS = Regex(
        """(?i)(?:\bfees?\b|\bcharges?\b|\bcommission\b|\btransaction\s+(?:fee|cost)\b|""" +
            """\bservice\s+charge\b|رسوم|عمول[ةه])""",
    )

    /**
     * Instalment wording. The count is usually the number itself ("6 months"),
     * so both the prefix and the suffix of a candidate are inspected.
     */
    private val INSTALLMENT_MARKERS = Regex(
        """(?i)(?:\binstal?ments?\b|\bmonths?\b|\bmonths?\s+plan\b|""" +
            """أقساط|اقساط|قسط|أشهر|شهور|تقسيط)""",
    )

    private val INSTAPAY_MARKERS = Regex(
        """(?i)(?:\binstapay\b|تحويل\s+لحظي|تحويل\s+فوري|إنستاباي|انستاباي|""" +
            """انستا\s*باي)""",
    )

    private val CREDIT_KEYWORDS = Regex(
        """(?i)(?:\bcredit\s+card\b|بطاقة\s+ائتمان|ائتماني)""",
    )
    private val DEBIT_KEYWORDS = Regex(
        """(?i)(?:\bdebit\s+card\b|\bdebit\b|بطاقة\s+خصم|خصم\s+مباشر)""",
    )

    fun parse(
        input: ParseInput,
        normalizedBody: String,
        now: Instant,
        categoryRules: CategoryRules = CategoryRules.DEFAULT,
    ): RuleParseResult {
        val zone = input.bank.zoneId()
        val dateTime = DateTimeExtractor.extractGeneric(
            body = normalizedBody,
            zone = zone,
            receivedAt = input.receivedAt,
        )
        val money = transactionMoney(normalizedBody)
        val channel = inferChannel(normalizedBody)
        val direction = DirectionDetector.detect(normalizedBody)
        val declined = DirectionDetector.isDeclined(normalizedBody)
        val last4 = InstrumentExtractor.genericLast4(normalizedBody)
        val merchant = if (channel == Channel.INSTAPAY) {
            null
        } else {
            MerchantExtractor.generic(normalizedBody)
        }
        val category = CategoryResolver.resolveGeneric(
            merchant = merchant,
            channel = channel,
            body = normalizedBody,
            rules = categoryRules,
        )
        val instrumentType = inferInstrument(channel, normalizedBody, last4)
        val reference = InstrumentExtractor.reference(normalizedBody)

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

        if (direction == Direction.UNKNOWN) {
            reasons += NeedsLlmReason.UNKNOWN_DIRECTION
        }
        if (channel == Channel.CARD && last4 == null) {
            reasons += NeedsLlmReason.MISSING_INSTRUMENT
        }
        if (channel == Channel.CARD && merchant == null) {
            reasons += NeedsLlmReason.MISSING_MERCHANT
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
            merchantExpected = channel == Channel.CARD,
            category = category.category,
            categoryLowConfidence = category.lowConfidence,
            instrumentLast4 = last4,
            reference = reference,
        )

        if (amountMinor == null || currency == null) {
            return RuleParseResult(
                template = null,
                draft = null,
                needsLlmReasons = reasons,
                failure = failure,
                extraction = extraction,
            )
        }

        val parsed = !declined && isParsed(channel, direction, last4, merchant)
        val draft = TransactionDraft(
            bankId = input.bank.id,
            occurredAt = extraction.occurredAt,
            occurredOn = extraction.occurredOn,
            occurredTime = extraction.occurredTime,
            timePrecision = extraction.timePrecision,
            receivedAt = input.receivedAt,
            amountMinor = amountMinor,
            currency = currency,
            direction = direction,
            merchant = merchant,
            merchantNormalized = merchant?.let(SmsNormalizer::normalizeMerchant),
            category = category.category,
            channel = channel,
            instrumentType = instrumentType,
            instrumentLast4 = last4,
            reference = reference,
            parseStatus = if (parsed) ParseStatus.PARSED else ParseStatus.PARTIAL,
            confidence = if (declined) {
                DECLINED_CONFIDENCE
            } else {
                confidence(channel, direction, last4, merchant, dateTime)
            },
            parserMode = ParserMode.RULES,
            parserVersion = ParserVersions.GENERIC,
            createdAt = now,
            updatedAt = now,
        )

        return RuleParseResult(
            template = null,
            draft = draft,
            needsLlmReasons = reasons,
            failure = null,
            extraction = extraction,
        )
    }

    /**
     * First currency+number pair outside a balance/limit clause. This is the
     * only place generic parsing reads money; [MoneyParser] does the conversion
     * so minor units and currency normalization stay shared.
     */
    fun transactionMoney(body: String): MoneyExtraction {
        val candidates = MoneyParser.candidates(body)
        var sawKnownCurrency = false
        var firstKnownCurrency: String? = null

        candidates.forEach { candidate ->
            val currency = CurrencyCodes.normalize(candidate.currencyToken) ?: return@forEach
            if (!CurrencyCodes.isKnown(currency)) return@forEach
            sawKnownCurrency = true
            if (firstKnownCurrency == null) firstKnownCurrency = currency
            if (isInBalanceClause(body, candidate.index)) return@forEach
            if (isInFeeClause(body, candidate.index)) return@forEach
            if (isInInstallmentClause(body, candidate.index)) return@forEach
            val minor = MoneyParser.parseMinor(candidate.amountToken, currency) ?: return@forEach
            return MoneyExtraction.Found(ParsedMoney(minor, currency))
        }

        if (sawKnownCurrency) return MoneyExtraction.InvalidAmount(firstKnownCurrency)
        val standalone = STANDALONE_NUMBER.find(body)?.value
        return if (standalone != null) {
            MoneyExtraction.MissingCurrency(standalone)
        } else {
            MoneyExtraction.Missing
        }
    }

    /**
     * True when the text between the previous clause boundary and [index]
     * contains a balance/limit marker, meaning the amount belongs to that
     * figure rather than the transaction.
     */
    fun isInBalanceClause(body: String, index: Int): Boolean =
        prefixBefore(body, index).let(BALANCE_MARKERS::containsMatchIn)

    /**
     * True when fee wording sits next to [index]: "fees EGP 10" and
     * "EGP 10 fees" both name a charge rather than the purchase.
     *
     * The window is deliberately narrow. A wide clause scan would see
     * "Instalment 3 of 12 EGP 500.00" for the 500 and skip the real purchase,
     * because the marker sits in the same clause but is not about that amount.
     */
    fun isInFeeClause(body: String, index: Int): Boolean =
        isNearMarker(body, index, FEE_MARKERS)

    /**
     * True when instalment wording sits next to [index]: "6 months" (suffix) and
     * "قسط 6" (prefix) both name a count, not an amount.
     */
    fun isInInstallmentClause(body: String, index: Int): Boolean =
        isNearMarker(body, index, INSTALLMENT_MARKERS)

    private fun isNearMarker(body: String, index: Int, markers: Regex): Boolean =
        markers.containsMatchIn(markerPrefix(body, index)) ||
            markers.containsMatchIn(markerSuffix(body, index))

    /**
     * Text between the nearest preceding number and [index].
     *
     * A marker that sits behind another number belongs to that number:
     * "Instalment 3 of 12 EGP 500.00" must not let the marker claim the 500.
     */
    private fun markerPrefix(body: String, index: Int): String {
        val prefix = prefixBefore(body, index)
        val lastDigit = prefix.indexOfLast { it.isDigit() }
        return if (lastDigit >= 0) prefix.substring(lastDigit + 1) else prefix
    }

    /**
     * Text after this amount's own digits, up to the next number.
     *
     * "EGP 10 fees" keeps the fee marker, while "6 EGP over 12 months" stops
     * before the 12 so the period cannot claim the amount.
     */
    private fun markerSuffix(body: String, index: Int): String {
        var start = index.coerceIn(0, body.length)
        while (start < body.length && body[start].isAmountChar()) start++
        var end = start
        while (end < body.length && body[end] !in CLAUSE_SEPARATORS) end++
        val tail = body.substring(start, end)
        val nextDigit = tail.indexOfFirst { it.isDigit() }
        return if (nextDigit >= 0) tail.substring(0, nextDigit) else tail
    }

    private fun Char.isAmountChar(): Boolean =
        isDigit() || this == '.' || this == ',' || this == '\u066B' || this == '\u066C'

    /** Text from the previous clause boundary up to [index]. */
    private fun prefixBefore(body: String, index: Int): String {
        val safeIndex = index.coerceIn(0, body.length)
        var start = safeIndex
        while (start > 0 && body[start - 1] !in CLAUSE_SEPARATORS) {
            start--
        }
        return body.substring(start, safeIndex)
    }

    fun inferChannel(body: String): Channel =
        if (INSTAPAY_MARKERS.containsMatchIn(body)) Channel.INSTAPAY else Channel.CARD

    /**
     * Instrument type for the transaction row. A card without a credit/debit
     * keyword is stored as [InstrumentType.ACCOUNT] so profile resolution maps
     * it to [com.expensetracker.domain.model.ProfileType.UNSPECIFIED] instead
     * of inventing a card type.
     */
    fun inferInstrument(
        channel: Channel,
        body: String,
        last4: String?,
    ): InstrumentType = when {
        channel == Channel.INSTAPAY -> InstrumentType.ACCOUNT
        last4 == null -> InstrumentType.ACCOUNT
        CREDIT_KEYWORDS.containsMatchIn(body) -> InstrumentType.CREDIT_CARD
        DEBIT_KEYWORDS.containsMatchIn(body) -> InstrumentType.DEBIT_CARD
        else -> InstrumentType.ACCOUNT
    }

    private fun isParsed(
        channel: Channel,
        direction: Direction,
        last4: String?,
        merchant: String?,
    ): Boolean = direction != Direction.UNKNOWN &&
        (channel == Channel.INSTAPAY || (last4 != null && merchant != null))

    private fun confidence(
        channel: Channel,
        direction: Direction,
        last4: String?,
        merchant: String?,
        dateTime: ParsedDateTime,
    ): Double {
        var confidence = 0.55
        if (direction != Direction.UNKNOWN) confidence += 0.10
        if (last4 != null) confidence += 0.05
        if (channel == Channel.INSTAPAY || merchant != null) confidence += 0.05
        confidence += when (dateTime.timePrecision) {
            TimePrecision.EXACT -> 0.05
            TimePrecision.RECEIVED_TIME -> 0.02
            TimePrecision.RECEIVED_TIMESTAMP -> 0.0
        }
        return confidence.coerceIn(0.55, 0.75)
    }
}
