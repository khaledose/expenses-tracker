package com.expensetracker.domain.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Branch-tolerant merchant identity used for category learning. */
class MerchantKeyTest {

    @Test
    fun branchAndDistrictVariantsShareAKey() {
        val base = MerchantKey.of("CARREFOUR")
        assertEquals(base, MerchantKey.of("CARREFOUR MAADI"))
        assertEquals(base, MerchantKey.of("CARREFOUR CITY CENTRE"))
        assertEquals(base, MerchantKey.of("CARREFOUR ALEXANDRIA"))
    }

    @Test
    fun channelPrefixAndTrailingBranchAreDropped() {
        assertEquals(
            MerchantKey.of("CARREFOUR"),
            MerchantKey.of("POS PURCHASE CARREFOUR MAADI"),
        )
        assertEquals(MerchantKey.of("STARBUCKS"), MerchantKey.of("STARBUCKS CAIRO"))
    }

    @Test
    fun twoSignificantTokensAreKeptSoDistinctBrandsStayApart() {
        assertEquals("ABOU GAD", MerchantKey.of("ABOU GAD"))
        assertEquals("ABOU KASSEM", MerchantKey.of("ABOU KASSEM"))
        assertTrue(MerchantKey.of("ABOU GAD") != MerchantKey.of("ABOU KASSEM"))
    }

    @Test
    fun arabicMerchantKeepsItsHead() {
        assertEquals("كارفور المعادي", MerchantKey.of("كارفور المعادي"))
    }

    @Test
    fun anEmptyMerchantHasAnEmptyKey() {
        assertEquals("", MerchantKey.of(""))
        assertEquals("", MerchantKey.of("   "))
    }

    /** Nothing survives filtering, so the whole normalized merchant is the key. */
    @Test
    fun noiseOnlyMerchantFallsBackToTheWholeString() {
        assertEquals("12 34", MerchantKey.of("12 34"))
    }

    @Test
    fun theKeyIsStableAcrossWhitespaceAndCase() {
        assertEquals(MerchantKey.of("CARREFOUR MAADI"), MerchantKey.of("  carrefour   maadi  "))
    }
}
