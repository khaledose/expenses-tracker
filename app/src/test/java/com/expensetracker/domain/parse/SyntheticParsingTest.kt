package com.expensetracker.domain.parse

import com.expensetracker.domain.config.BankDirectory
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import java.time.Instant
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyntheticParsingTest {

    private val now: Instant = Instant.parse("2026-11-25T10:00:00Z")

    @Test
    fun incomingInstaPayIsCreditNotHardcodedDebit() {
        val body = Fixtures.body(Fixtures.CIB_INSTAPAY).replace("من حسابك", "إلى حسابك")
        val result = parse(
            ParseInput(
                sender = "CIB",
                body = body,
                receivedAt = Fixtures.receivedAt(Fixtures.CIB_INSTAPAY),
                bank = Fixtures.bank("CIB"),
            ),
        )
        val draft = requireNotNull(result.draft)

        assertEquals(Direction.CREDIT, draft.direction)
        assertEquals(Category.TRANSFER, draft.category)
        assertEquals(Channel.INSTAPAY, draft.channel)
        assertEquals("CIB", draft.bankId)
        assertEquals(20000L, draft.amountMinor)
        assertEquals(ParseStatus.PARSED, draft.parseStatus)
    }

    @Test
    fun instaPayBankAlwaysComesFromTheSenderProfile() {
        val result = parse(
            ParseInput(
                sender = "HSBC",
                body = Fixtures.body(Fixtures.CIB_INSTAPAY),
                receivedAt = Fixtures.receivedAt(Fixtures.CIB_INSTAPAY),
                bank = Fixtures.bank("HSBC"),
            ),
        )
        val draft = requireNotNull(result.draft)

        assertEquals("HSBC", draft.bankId)
        assertEquals(Channel.INSTAPAY, draft.channel)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(Category.TRANSFER, draft.category)
    }

    @Test
    fun neutralInstaPayDirectionIsUnknownAndPartial() {
        val body = Fixtures.body(Fixtures.CIB_INSTAPAY).replace("من حسابك ", "لحساب ")
        val result = parse(
            ParseInput(
                sender = "CIB",
                body = body,
                receivedAt = Fixtures.receivedAt(Fixtures.CIB_INSTAPAY),
                bank = Fixtures.bank("CIB"),
            ),
        )
        val draft = requireNotNull(result.draft)

        assertEquals(Direction.UNKNOWN, draft.direction)
        assertEquals(ParseStatus.PARTIAL, draft.parseStatus)
        assertEquals(20000L, draft.amountMinor)
        assertTrue(result.needsLlmReasons.contains(NeedsLlmReason.UNKNOWN_DIRECTION))
    }

    @Test
    fun instaPayCanBeDetectedFromTheAmountAndAccountClause() {
        val body = "تم إرسال بمبلغ 150.00 جم من حسابك المنتهي بـ ****1234 " +
            "برقم مرجعي abcd1234 بتاريخ 20-11-2026 10:15"
        val result = parse(
            ParseInput(
                sender = "CIB",
                body = body,
                receivedAt = Instant.parse("2026-11-20T08:20:00Z"),
                bank = Fixtures.bank("CIB"),
            ),
        )
        val draft = requireNotNull(result.draft)

        assertEquals(15000L, draft.amountMinor)
        assertEquals("EGP", draft.currency)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(Channel.INSTAPAY, draft.channel)
        assertEquals("abcd1234", draft.reference)
        assertEquals(LocalTime.of(10, 15), draft.occurredTime)
    }

    @Test
    fun unknownTemplateFailsCleanly() {
        val result = parse(
            ParseInput(
                sender = "CIB",
                body = "Your account was debited for EGP 10.00 on 25/11/26",
                receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
                bank = Fixtures.bank("CIB"),
            ),
        )

        assertNull(result.draft)
        assertNotNull(result.failure)
        assertEquals(ParseFailureCode.UNKNOWN_TEMPLATE, result.failure!!.code)
        assertEquals(ParserMode.RULES, result.metadata.parserMode)
        assertTrue(result.needsLlmReasons.contains(NeedsLlmReason.UNKNOWN_TEMPLATE))
    }

    @Test
    fun templateNotEnabledForTheBankIsUnsupported() {
        val result = parse(
            ParseInput(
                sender = "CIB",
                body = Fixtures.body(Fixtures.HSBC_CREDIT_CARD),
                receivedAt = Fixtures.receivedAt(Fixtures.HSBC_CREDIT_CARD),
                bank = Fixtures.bank("CIB"),
            ),
        )

        assertNull(result.draft)
        val failure = requireNotNull(result.failure)
        assertEquals(ParseFailureCode.UNSUPPORTED_TEMPLATE, failure.code)
        assertEquals("hsbc_credit_card_use_en", failure.detail)
    }

    @Test
    fun unknownSenderIsRejectedBeforeParsing() {
        val directory = BankDirectory(Fixtures.document)
        assertNull(directory.bankForSender("OTHERBANK"))
        assertNull(directory.bankForSender("CIB2"))

        val result = runBlocking {
            ParserPipeline().parse(
                sender = "OTHERBANK",
                body = Fixtures.body(Fixtures.CIB_CREDIT_CARD),
                receivedAt = Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD),
                directory = directory,
                now = now,
            )
        }
        assertNull(result.draft)
        assertEquals(ParseFailureCode.UNKNOWN_SENDER, result.failure!!.code)
        assertFalse(result.metadata.llmAttempted)
    }

    @Test
    fun dateOnlyCardMessageUsesReceivedTimeOfDay() {
        val body = Fixtures.body(Fixtures.CIB_CREDIT_CARD)
            .replace(" at 11:02", "")
        val result = parse(
            ParseInput(
                sender = "CIB",
                body = body,
                receivedAt = Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD),
                bank = Fixtures.bank("CIB"),
            ),
        )
        val draft = requireNotNull(result.draft)

        assertEquals(TimePrecision.RECEIVED_TIME, draft.timePrecision)
        assertEquals(LocalTime.of(11, 5), draft.occurredTime)
        assertEquals(8721L, draft.amountMinor)
    }

    @Test
    fun messageWithoutDateUsesTheReceivedTimestamp() {
        val body = Fixtures.body(Fixtures.CIB_INSTAPAY)
            .replace("بتاريخ 19-11-2026 15:26", "")
        val result = parse(
            ParseInput(
                sender = "CIB",
                body = body,
                receivedAt = Fixtures.receivedAt(Fixtures.CIB_INSTAPAY),
                bank = Fixtures.bank("CIB"),
            ),
        )
        val draft = requireNotNull(result.draft)

        assertEquals(TimePrecision.RECEIVED_TIMESTAMP, draft.timePrecision)
        assertEquals(Fixtures.receivedAt(Fixtures.CIB_INSTAPAY), draft.occurredAt)
        assertEquals(LocalTime.of(15, 30), draft.occurredTime)
        assertEquals(20000L, draft.amountMinor)
    }

    private fun parse(input: ParseInput): ParserResult = runBlocking {
        ParserPipeline().parse(input, now)
    }
}
