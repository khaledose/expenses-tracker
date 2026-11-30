package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRuleConfidence
import com.expensetracker.domain.model.CategoryRuleScope
import com.expensetracker.domain.model.CategoryRuleSpec
import com.expensetracker.domain.model.CategoryRulesDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Behaviour of the ordered, data-driven category table. */
class CategoryRulesTest {

    private val rules = CategoryRules.compile(
        CategoryRulesDocument(
            version = 1,
            rules = listOf(
                spec("groceries", Category.GROCERIES, listOf("carrefour", "كارفور")),
                spec("dining", Category.DINING, listOf("cafe", "noon food")),
                spec("shopping", Category.SHOPPING, listOf("noon")),
                spec(
                    "cash-withdrawal",
                    Category.CASH_WITHDRAWAL,
                    listOf("atm"),
                    scope = CategoryRuleScope.BODY,
                ),
                spec(
                    "paypal",
                    Category.OTHER,
                    listOf("paypal"),
                    confidence = CategoryRuleConfidence.LOW,
                ),
            ),
        ),
    )

    @Test
    fun aKnownMerchantResolvesToItsCategory() {
        assertEquals(Category.GROCERIES, rules.matchMerchant("CARREFOUR MAADI")?.category)
    }

    @Test
    fun anUnknownMerchantResolvesToNothing() {
        assertNull(rules.matchMerchant("SOME UNKNOWN SHOP"))
        assertNull(rules.matchMerchant(null))
        assertNull(rules.matchMerchant("  "))
    }

    /** Document order is the priority list, not the longest keyword. */
    @Test
    fun theFirstDeclaredRuleWins() {
        assertEquals(Category.DINING, rules.matchMerchant("NOON FOOD")?.category)
        assertEquals(Category.SHOPPING, rules.matchMerchant("NOON")?.category)
    }

    @Test
    fun arabicMerchantsMatch() {
        assertEquals(Category.GROCERIES, rules.matchMerchant("كارفور المعادي")?.category)
    }

    /** Arabic attaches the article, so a keyword must match behind it. */
    @Test
    fun arabicArticlePrefixStillMatches() {
        assertEquals(Category.GROCERIES, rules.matchMerchant("الكارفور")?.category)
    }

    /**
     * `\b` is ASCII-only in Java, so the word guard has to be `\p{L}`-based. A
     * Latin keyword inside a longer word must not match…
     */
    @Test
    fun aKeywordInsideALongerLatinWordDoesNotMatch() {
        assertNull(rules.matchMerchant("CARREFOURMAADI"))
    }

    /** …and neither must an Arabic keyword inside a longer Arabic word. */
    @Test
    fun aKeywordInsideALongerArabicWordDoesNotMatch() {
        assertNull(rules.matchMerchant("كارفوريلا"))
    }

    @Test
    fun bodyScopeIsNeverConsultedForAMerchantOnlyLookup() {
        assertEquals(Category.DINING, rules.matchMerchant("CAFE")?.category)
        assertNull(rules.matchMerchant("withdrawal at ATM"))
    }

    @Test
    fun bodyScopeIsConsultedForAFullMessage() {
        val decision = rules.matchTransaction(null, "cash withdrawal at ATM")
        assertEquals(Category.CASH_WITHDRAWAL, decision?.category)
        assertFalse(decision?.lowConfidence ?: true)
    }

    @Test
    fun aLowConfidenceRuleIsReportedAsSuch() {
        val decision = rules.matchMerchant("PAYPAL SAMMELKARTE")
        assertEquals(Category.OTHER, decision?.category)
        assertTrue(decision?.lowConfidence ?: false)
    }

    @Test
    fun anUnknownCategoryIsRejectedAtCompileTime() {
        val document = CategoryRulesDocument(
            version = 1,
            rules = listOf(spec("bad", Category.OTHER, listOf("x")).copy(category = "NOPE")),
        )
        val failure = runCatching { CategoryRules.compile(document) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun aDuplicateRuleIdIsRejectedAtCompileTime() {
        val document = CategoryRulesDocument(
            version = 1,
            rules = listOf(
                spec("same", Category.GROCERIES, listOf("a")),
                spec("same", Category.DINING, listOf("b")),
            ),
        )
        val failure = runCatching { CategoryRules.compile(document) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun aRuleWithNoKeywordsIsRejectedAtCompileTime() {
        val document = CategoryRulesDocument(
            version = 1,
            rules = listOf(spec("empty", Category.GROCERIES, emptyList())),
        )
        val failure = runCatching { CategoryRules.compile(document) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    private fun spec(
        id: String,
        category: Category,
        keywords: List<String>,
        scope: CategoryRuleScope = CategoryRuleScope.MERCHANT,
        confidence: CategoryRuleConfidence = CategoryRuleConfidence.HIGH,
    ): CategoryRuleSpec = CategoryRuleSpec(
        id = id,
        category = category.name,
        keywords = keywords,
        scope = scope,
        confidence = confidence,
    )
}
