package com.expensetracker.data.local

import com.expensetracker.data.config.BankConfigParser
import com.expensetracker.domain.model.Category
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedDataTest {

    private val banksAsset: List<Pair<String, List<String>>> by lazy {
        val document = BankConfigParser.parse(File("src/main/assets/banks.json").readText())
        document.banks.map { it.id to it.senders }
    }

    @Test
    fun seedBanksMirrorTheAsset() {
        assertEquals(
            banksAsset,
            SeedData.banks.map { it.id to it.senders },
        )
    }

    @Test
    fun seedBankNamesMirrorTheAsset() {
        val document = BankConfigParser.parse(File("src/main/assets/banks.json").readText())
        assertEquals(
            document.banks.associate { it.id to it.displayName },
            SeedData.banks.associate { it.id to it.name },
        )
    }

    @Test
    fun seededCategoryIdsAndKeysAreStableAndUnique() {
        val ids = Category.entries.map(SeedData::categoryId)
        assertEquals(Category.entries.size, ids.toSet().size)
        assertEquals("category-cash-withdrawal", SeedData.categoryId(Category.CASH_WITHDRAWAL))
        assertEquals("category-other", SeedData.categoryId(Category.OTHER))
        assertEquals("Cash Withdrawal", SeedData.categoryDisplayName(Category.CASH_WITHDRAWAL))
    }

    @Test
    fun autoProfileIdIsDeterministicOpaqueAndCaseStable() {
        val id = SeedData.autoProfileId("CIB", "CREDIT_CARD", "4017")
        assertEquals(id, SeedData.autoProfileId("CIB", "CREDIT_CARD", "4017"))
        assertEquals(id, SeedData.autoProfileId("cib", "credit_card", "4017"))
        assertTrue(id.startsWith("profile-auto-"))
        assertFalse("profile id must not embed the card suffix", id.contains("4017"))
    }

    @Test
    fun groupIdsAreStableAndDoNotLeakTheWalletIdentity() {
        assertEquals("profile-group-cash", SeedData.CASH_PROFILE_GROUP_ID)
        assertEquals("profile-group-bank-CIB", SeedData.bankProfileGroupId("CIB"))

        val profileId = "profile-auto-cib-credit-card-4017"
        val groupId = SeedData.orphanProfileGroupId(profileId)
        assertEquals(groupId, SeedData.orphanProfileGroupId(profileId))
        assertTrue(groupId.startsWith("profile-group-"))
        assertFalse("group id must not embed the wallet id", groupId.contains("4017"))
    }

    @Test
    fun merchantIdIsDeterministicAndCaseStable() {
        val id = SeedData.merchantId("FLASH TECHNOLOG")
        assertEquals(id, SeedData.merchantId("flash technolog"))
        assertTrue(id.startsWith("merchant-"))
        assertFalse("merchant id must not embed the raw name", id.contains("TECHNOLOG"))
    }

    @Test
    fun autoBankIdIsStableAndReadable() {
        assertEquals("auto-vodafone-cash", SeedData.autoBankId("VODAFONE CASH"))
        assertEquals(
            SeedData.autoBankId("VODAFONE CASH"),
            SeedData.autoBankId("VODAFONE CASH"),
        )
        assertEquals("auto-vodafone-cash-1", SeedData.autoBankId("VODAFONE CASH", 1))
        assertTrue(SeedData.autoBankId("  ").startsWith("auto-"))
    }

    @Test
    fun senderNormalizationTrimsAndUppercases() {
        assertEquals("CIB", SeedData.normalizeSender("  cib "))
        assertEquals("HSBC", SeedData.normalizeSender("hsbc"))
    }
}
