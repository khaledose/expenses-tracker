package com.expensetracker.domain.parse.llm

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmResponseParserTest {

    private val parser = LlmResponseParser()
    private val validator = LlmFieldValidator()

    @Test
    fun validJsonDecodesAndValidates() {
        val fields = fields(
            """
            {"isTransaction":true,"merchant":"Carrefour","amount":"87.21","currency":"EGP",
             "direction":"DEBIT","category":"GROCERIES","date":"2026-11-25","time":"11:02",
             "instrumentLast4":"4017","reference":null}
            """.trimIndent(),
        )

        assertTrue(fields.isTransaction)
        assertEquals("Carrefour", fields.merchant)
        assertEquals(BigDecimal("87.21"), fields.amount)
        assertEquals("EGP", fields.currency)
        assertEquals(Direction.DEBIT, fields.direction)
        assertEquals(Category.GROCERIES, fields.category)
        assertEquals(LocalDate.of(2026, 11, 25), fields.date)
        assertEquals(LocalTime.of(11, 2), fields.time)
        assertEquals("4017", fields.instrumentLast4)
        assertNull(fields.reference)
    }

    @Test
    fun fencedJsonIsAccepted() {
        val fields = fields(
            """
            ```json
            {"isTransaction":true,"merchant":"Cafe","amount":"10.00","currency":"EGP",
             "direction":"DEBIT","category":"DINING"}
            ```
            """.trimIndent(),
        )

        assertEquals("Cafe", fields.merchant)
        assertEquals(Category.DINING, fields.category)
    }

    @Test
    fun jsonEmbeddedInProseIsAccepted() {
        val fields = fields(
            """
            Sure, here is the result:
            {"isTransaction":true,"merchant":"Metro","amount":12.5,"currency":"EGP",
             "direction":"DEBIT","category":"TRANSPORT"}
            Thanks.
            """.trimIndent(),
        )

        assertEquals("Metro", fields.merchant)
        assertEquals(BigDecimal("12.5"), fields.amount)
        assertEquals(Category.TRANSPORT, fields.category)
    }

    @Test
    fun bracesInsideStringsDoNotBreakExtraction() {
        val fields = fields(
            """{"isTransaction":true,"merchant":"Store {Downtown}","amount":"5.00","currency":"EGP"}""",
        )

        assertEquals("Store {Downtown}", fields.merchant)
    }

    @Test
    fun invalidJsonProducesTypedError() {
        val result = parser.parse("this is not json")
        assertTrue(result is LlmResponseParseResult.Failure)
        assertEquals(
            LlmErrorCode.NOT_JSON,
            (result as LlmResponseParseResult.Failure).error.code,
        )
    }

    @Test
    fun missingIsTransactionIsRejected() {
        val errors = invalid(
            """{"merchant":"Carrefour","amount":"10.00","currency":"EGP"}""",
        )
        assertEquals(LlmErrorCode.MISSING_FIELD, errors.single().code)
        assertEquals("isTransaction", errors.single().field)
    }

    @Test
    fun nonBooleanIsTransactionIsRejected() {
        val errors = invalid("""{"isTransaction":"true"}""")
        assertEquals(LlmErrorCode.WRONG_TYPE, errors.single().code)
    }

    @Test
    fun isTransactionFalseIsValidAndNeedsNoOtherFields() {
        val fields = fields("""{"isTransaction":false}""")
        assertEquals(false, fields.isTransaction)
        assertNull(fields.merchant)
        assertNull(fields.amount)
    }

    @Test
    fun wrongEnumsReturnTypedErrors() {
        val errors = invalid(
            """{"isTransaction":true,"direction":"SIDEWAYS","category":"FOOD"}""",
        )
        assertEquals(
            setOf(LlmErrorCode.INVALID_DIRECTION, LlmErrorCode.INVALID_CATEGORY),
            errors.map { it.code }.toSet(),
        )
    }

    @Test
    fun invalidAmountsAreRejected() {
        listOf("0", "-1.00", "abc", "1.23456").forEach { amount ->
            val errors = invalid(
                """{"isTransaction":true,"amount":"$amount","currency":"EGP"}""",
            )
            assertTrue(
                "amount $amount should fail: $errors",
                errors.any { it.code == LlmErrorCode.INVALID_AMOUNT },
            )
        }
    }

    @Test
    fun invalidCurrencyDateFormatAndTimeAreRejected() {
        val errors = invalid(
            """
            {"isTransaction":true,"currency":"ZZZ","date":"2026-02-30","time":"25:00",
             "instrumentLast4":"*** 9701"}
            """.trimIndent(),
        )
        val codes = errors.map { it.code }.toSet()
        assertTrue(codes.contains(LlmErrorCode.INVALID_CURRENCY))
        assertTrue(codes.contains(LlmErrorCode.INVALID_DATE))
        assertTrue(codes.contains(LlmErrorCode.INVALID_TIME))
        assertTrue(codes.contains(LlmErrorCode.INVALID_LAST4))
    }

    @Test
    fun overlongMerchantIsRejected() {
        val merchant = "x".repeat(121)
        val errors = invalid(
            """{"isTransaction":true,"merchant":"$merchant"}""",
        )
        assertEquals(LlmErrorCode.MERCHANT_TOO_LONG, errors.single().code)
    }

    @Test
    fun missingOptionalFieldsAreAllowed() {
        val fields = fields("""{"isTransaction":true}""")
        assertTrue(fields.isTransaction)
        assertNull(fields.merchant)
        assertNull(fields.amount)
        assertNull(fields.currency)
        assertNull(fields.direction)
        assertNull(fields.category)
    }

    private fun fields(raw: String): LlmParsedFields {
        val parsed = parser.parse(raw)
        assertTrue("expected JSON, got $parsed", parsed is LlmResponseParseResult.Success)
        val result = validator.validate((parsed as LlmResponseParseResult.Success).json)
        assertTrue("expected valid fields, got $result", result is LlmValidationResult.Valid)
        return (result as LlmValidationResult.Valid).fields
    }

    private fun invalid(raw: String): List<LlmValidationError> {
        val parsed = parser.parse(raw)
        assertTrue("expected JSON, got $parsed", parsed is LlmResponseParseResult.Success)
        val result = validator.validate((parsed as LlmResponseParseResult.Success).json)
        assertTrue("expected invalid fields, got $result", result is LlmValidationResult.Invalid)
        return (result as LlmValidationResult.Invalid).errors
    }
}
