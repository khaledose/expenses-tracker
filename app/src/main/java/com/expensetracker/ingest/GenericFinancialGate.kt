package com.expensetracker.ingest

import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.parse.DateTimeExtractor
import com.expensetracker.domain.parse.DirectionDetector
import com.expensetracker.domain.parse.GenericRuleParser
import com.expensetracker.domain.parse.MoneyExtraction
import com.expensetracker.domain.parse.SmsNormalizer
import java.time.Instant
import java.time.ZoneId

/**
 * Strong financial gate for unknown senders, run before a bank is created and
 * before any body is stored.
 *
 * A message must be a non-OTP/non-marketing/non-balance candidate, contain a
 * transaction amount with a currency, contain a usable date, and carry a
 * direction or a transaction verb. Promotional or informational text is
 * ignored rather than turned into a bank or review item. The LLM is never
 * called at this stage: it can only enrich a message that already passed.
 */
object GenericFinancialGate {

    val BANK_LOCAL_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    fun passes(body: String, receivedAt: Instant): Boolean {
        if (SmsCandidateFilter.rejection(body) != null) return false

        val normalized = SmsNormalizer.normalize(body)
        val money = GenericRuleParser.transactionMoney(normalized)
        if (money !is MoneyExtraction.Found) return false

        val dateTime = DateTimeExtractor.extractGeneric(
            body = normalized,
            zone = BANK_LOCAL_ZONE,
            receivedAt = receivedAt,
        )
        if (dateTime.timePrecision == TimePrecision.RECEIVED_TIMESTAMP) return false

        val direction = DirectionDetector.detect(normalized)
        return direction != Direction.UNKNOWN ||
            SmsCandidateFilter.hasTransactionVerb(normalized)
    }
}
