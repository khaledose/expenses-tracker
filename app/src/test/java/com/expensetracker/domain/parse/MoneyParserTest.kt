package com.expensetracker.domain.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyParserTest {

    @Test
    fun currencyCanBePrefixSuffixOrArabicAlias() {
        assertEquals(
            ParsedMoney(8721, "EGP"),
            found("EGP 87.21"),
        )
        assertEquals(
            ParsedMoney(26116, "EUR"),
            found("261.16 EUR"),
        )
        assertEquals(
            ParsedMoney(20000, "EGP"),
            found("200.00 جم"),
        )
    }

    @Test
    fun groupingAndDecimalSeparatorsAreHandledDefensively() {
        assertEquals(ParsedMoney(123456, "EGP"), found("EGP 1,234.56"))
        assertEquals(ParsedMoney(123456, "EUR"), found("EUR 1.234,56"))
        assertEquals(ParsedMoney(123456, "EGP"), found("EGP 1 234,56"))
        assertEquals(ParsedMoney(123400, "EGP"), found("EGP 1,234"))
        assertEquals(ParsedMoney(50, "USD"), found("USD 0.50"))
    }

    @Test
    fun amountSelectionFollowsTextualOrderNotPrefixOrSuffixForm() {
        assertEquals(
            ParsedMoney(20000, "EGP"),
            found("200.00 جم then EGP 5.00"),
        )
    }

    @Test
    fun balancesAreStrippedBeforeAmountSelection() {
        assertEquals(
            ParsedMoney(1000, "EGP"),
            found("EGP 10.00 available limit EGP 500.00"),
        )
        assertEquals(
            ParsedMoney(26116, "EUR"),
            found("EUR 261.16 الرصيد المتاح 4912.19 USD"),
        )
    }

    @Test
    fun missingCurrencyIsReportedSeparately() {
        val extraction = MoneyParser.extract("87.21 at Flash")
        assertTrue(extraction is MoneyExtraction.MissingCurrency)
        assertEquals("87.21", (extraction as MoneyExtraction.MissingCurrency).rawAmount)
    }

    @Test
    fun noAmountIsReportedAsMissing() {
        assertEquals(MoneyExtraction.Missing, MoneyParser.extract("no money here"))
        assertEquals(MoneyExtraction.Missing, MoneyParser.extract(null))
    }

    @Test
    fun zeroAndInvalidAmountsAreRejected() {
        assertNull(MoneyParser.parseMinor("0.00", "EGP"))
        assertNull(MoneyParser.parseMinor("abc", "EGP"))
        assertNull(MoneyParser.parseMinor("12.3456", "EGP"))
    }

    @Test
    fun minorUnitsFollowTheCurrencyExponent() {
        assertEquals(8721L, MoneyParser.parseMinor("87.21", "EGP"))
        assertEquals(26116L, MoneyParser.parseMinor("261.16", "EUR"))
        assertEquals(17999L, MoneyParser.parseMinor("179.99", "USD"))
        assertEquals(2, CurrencyCodes.exponent("EGP"))
    }

    private fun found(clause: String): ParsedMoney {
        val extraction = MoneyParser.extract(clause)
        assertTrue("expected amount in '$clause', got $extraction", extraction is MoneyExtraction.Found)
        return (extraction as MoneyExtraction.Found).money
    }
}
