package com.expensetracker.domain.parse

import com.expensetracker.data.config.CategoryRulesParser
import com.expensetracker.domain.model.Category
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the shipped `assets/category_rules.json`.
 *
 * These assertions are the contract for the bundled table: the parser is strict,
 * so a typo in a category name or a duplicate id fails here rather than silently
 * falling back to [CategoryRules.DEFAULT] at runtime.
 */
class CategoryRulesAssetTest {

    private val rules: CategoryRules by lazy {
        CategoryRulesParser.parse(readAsset())
    }

    @Test
    fun theShippedAssetParsesAndDeclaresAnOrderedTable() {
        assertTrue("asset must declare rules", rules.ruleCount() > 10)
        val ids = rules.ruleIds()
        assertEquals("rule ids must be unique", ids.size, ids.toSet().size)
    }

    /** The structural wording that decides a category from the body, not the merchant. */
    @Test
    fun bodyWordingDecidesStructuralCategories() {
        assertEquals(
            Category.CASH_WITHDRAWAL,
            rules.matchTransaction(null, "cash withdrawal at ATM")!!.category,
        )
        assertEquals(
            Category.TRANSFER,
            rules.matchTransaction(null, "InstaPay transfer completed")!!.category,
        )
        assertEquals(
            Category.INCOME,
            rules.matchTransaction(null, "Salary credited EGP 25000")!!.category,
        )
    }

    @Test
    fun commonEgyptianMerchantsAreFiled() {
        val expected = mapOf(
            "CARREFOUR MAADI" to Category.GROCERIES,
            "SPINNEYS ZAMALEK" to Category.GROCERIES,
            "TALABAT ORDER" to Category.DINING,
            "STARBUCKS CAIRO" to Category.DINING,
            "UBER TRIP" to Category.TRANSPORT,
            "VODAFONE EGYPT" to Category.TELECOM,
            "NETFLIX.COM" to Category.SUBSCRIPTIONS,
            "AMAZON.AE" to Category.SHOPPING,
            "EL EZABY PHARMACY" to Category.HEALTH,
            "TOTAL ENERGIES" to Category.FUEL,
            "AIRBNB" to Category.TRAVEL,
        )
        expected.forEach { (merchant, category) ->
            assertEquals(merchant, category, rules.matchMerchant(merchant)?.category)
        }
    }

    /** FUEL is declared before TRANSPORT because their keyword lists overlap. */
    @Test
    fun fuelBeatsTransportForAPetrolStation() {
        assertEquals(Category.FUEL, rules.matchMerchant("MISR PETROLEUM STATION")?.category)
    }

    @Test
    fun arabicShoppingNamesAreFiled() {
        assertEquals(Category.GROCERIES, rules.matchMerchant("كارفور")?.category)
        assertEquals(Category.DINING, rules.matchMerchant("مطعم أبو طارق")?.category)
        assertEquals(Category.HEALTH, rules.matchMerchant("صيدلية العزبي")?.category)
    }

    /** The legacy merchant branches from CategoryResolver stay covered. */
    @Test
    fun theLegacyMerchantBranchesStillResolve() {
        assertEquals(Category.SUBSCRIPTIONS, rules.matchMerchant("APPLE.COM/BILL")?.category)
        assertEquals(Category.SHOPPING, rules.matchMerchant("FLASH TECHNOLOG")?.category)
        assertTrue(rules.matchMerchant("FLASH TECHNOLOG")?.lowConfidence ?: false)
        assertEquals(Category.OTHER, rules.matchMerchant("PAYPAL SAMMELKARTE")?.category)
        assertTrue(rules.matchMerchant("PAYPAL SAMMELKARTE")?.lowConfidence ?: false)
    }

    @Test
    fun anUnknownMerchantFallsThrough() {
        assertEquals(null, rules.matchMerchant("SOME SHOP NOBODY KNOWS"))
        assertFalse(rules.ruleIds().isEmpty())
    }

    private fun readAsset(): String {
        val candidates = listOf(
            File("src/main/assets/category_rules.json"),
            File("app/src/main/assets/category_rules.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: throw AssertionError(
                "category_rules.json not found. Tried: " +
                    candidates.joinToString { it.absolutePath },
            )
        return file.readText(Charsets.UTF_8)
    }
}
