package com.expensetracker.data.config

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.domain.parse.SmsTemplate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BankResolverTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var banks: BankRepository
    private lateinit var resolver: BankResolver

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        banks = BankRepository(database, database.bankDao(), database.profileGroupDao())
        resolver = BankResolver(banks, bankConfigRepository())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun seededBanksKeepTheirAssetParseProfile() = runBlocking {
        val cib = requireNotNull(resolver.resolveBySender(" cib "))

        assertEquals("CIB", cib.id)
        assertFalse(cib.autoCreated)
        assertEquals("Africa/Cairo", cib.parseProfile.timezone)
        assertEquals("EGP", cib.parseProfile.defaultCurrency)
        assertTrue(cib.parseProfile.templates.contains("cib_credit_card_charge_en"))
        assertFalse(cib.parseProfile.templates.contains(SmsTemplate.GENERIC_TEMPLATE_ID))
    }

    @Test
    fun anAutoCreatedBankGetsAGenericParseIdentity() = runBlocking {
        val bank = banks.ensureAutoCreatedBank("Vodafone Cash", TEST_NOW)
        val resolved = requireNotNull(resolver.resolveBySender("vodafone cash"))

        assertEquals(bank.id, resolved.id)
        assertEquals("Vodafone Cash", resolved.displayName)
        assertTrue(resolved.autoCreated)
        assertEquals("Africa/Cairo", resolved.parseProfile.timezone)
        assertEquals("EGP", resolved.parseProfile.defaultCurrency)
        assertEquals(listOf(SmsTemplate.GENERIC_TEMPLATE_ID), resolved.parseProfile.templates)
        assertEquals(listOf("Vodafone Cash"), resolved.parseProfile.senders)
    }

    @Test
    fun aStoredBankIdIsPreferredOverTheCurrentSenderBinding() = runBlocking {
        val auto = banks.ensureAutoCreatedBank("NBE", TEST_NOW)

        val byId = requireNotNull(resolver.resolveById(auto.id, "NBE"))
        assertEquals(auto.id, byId.id)
        assertTrue(byId.autoCreated)

        val seededById = requireNotNull(resolver.resolveById("HSBC", "UNKNOWN-SENDER"))
        assertEquals("HSBC", seededById.id)
        assertFalse(seededById.autoCreated)
    }

    @Test
    fun unknownSendersResolveToNull() = runBlocking {
        assertNull(resolver.resolveBySender("NOT-A-BANK"))
        assertNull(resolver.resolveById(null, "NOT-A-BANK"))
    }

    private fun bankConfigRepository(): BankConfigRepository = BankConfigRepository(
        BankConfigLoader(BankConfigJsonSource { java.io.File(BANKS_ASSET).readText() }),
    )

    private companion object {
        const val BANKS_ASSET: String = "src/main/assets/banks.json"
    }
}
