package com.expensetracker.data.config

import com.expensetracker.data.config.BankConfigLoader
import com.expensetracker.data.config.BankConfigParser
import com.expensetracker.domain.config.BankDirectory
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BankConfigTest {

    private val assetJson: String = File("src/main/assets/banks.json").readText()
    private val document = BankConfigParser.parse(assetJson)
    private val directory = BankDirectory(document)

    @Test
    fun assetParsesToLockedBankConfiguration() {
        assertEquals(1, document.version)
        assertEquals(listOf("CIB", "HSBC"), document.banks.map { it.id })

        val cib = document.banks.single { it.id == "CIB" }
        assertEquals(listOf("CIB"), cib.senders)
        assertEquals("EG", cib.country)
        assertEquals("Africa/Cairo", cib.timezone)
        assertEquals("EGP", cib.defaultCurrency)
        assertEquals(
            listOf("cib_credit_card_charge_en", "cib_debit_card_charge_ar", "instapay_transfer_ar"),
            cib.templates,
        )

        val hsbc = document.banks.single { it.id == "HSBC" }
        assertEquals(listOf("HSBC"), hsbc.senders)
        assertEquals("Africa/Cairo", hsbc.timezone)
        assertEquals("EGP", hsbc.defaultCurrency)
        assertEquals(
            listOf("hsbc_credit_card_use_en", "instapay_transfer_ar"),
            hsbc.templates,
        )
    }

    @Test
    fun directoryExposesEveryConfiguredSenderForInboxScanning() {
        assertEquals(listOf("CIB", "HSBC"), directory.senders)
    }

    @Test
    fun senderMatchingIsExactButCaseInsensitiveAndTrimmed() {
        assertEquals("CIB", directory.bankForSender("CIB")?.id)
        assertEquals("CIB", directory.bankForSender(" cib ")?.id)
        assertEquals("CIB", directory.bankForSender("Cib")?.id)
        assertEquals("HSBC", directory.bankForSender("hsbc")?.id)
        assertEquals("HSBC", directory.bankForSender("\tHSBC\n")?.id)
    }

    @Test
    fun partialSenderMatchesAreRejected() {
        assertNull(directory.bankForSender("CIB2"))
        assertNull(directory.bankForSender("CI"))
        assertNull(directory.bankForSender("CIB EGYPT"))
        assertNull(directory.bankForSender("HSBC Bank"))
        assertNull(directory.bankForSender("HSBC."))
    }

    @Test
    fun unknownAndBlankSendersReturnNull() {
        assertNull(directory.bankForSender("OTHERBANK"))
        assertNull(directory.bankForSender(""))
        assertNull(directory.bankForSender("   "))
    }

    @Test
    fun lookupByIdIsExact() {
        assertNotNull(directory.bankById("CIB"))
        assertNull(directory.bankById("cib"))
    }

    @Test
    fun loaderReadsFromInjectedSource() = runBlocking {
        val loaded = BankConfigLoader { assetJson }.load()
        assertEquals(document, loaded)
    }

    @Test
    fun duplicateSenderAcrossBanksIsRejected() {
        val json = bankJson(
            bank(id = "A", sender = "SHARED"),
            bank(id = "B", sender = "SHARED"),
        )
        val error = assertThrows(IllegalArgumentException::class.java) {
            BankConfigParser.parse(json)
        }
        assertTrue(error.message.orEmpty().contains("SHARED"))
    }

    @Test
    fun duplicateBankIdIsRejected() {
        val json = bankJson(
            bank(id = "A", sender = "A"),
            bank(id = "A", sender = "B"),
        )
        assertThrows(IllegalArgumentException::class.java) {
            BankConfigParser.parse(json)
        }
    }

    @Test
    fun invalidTimezoneAndCurrencyAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            BankConfigParser.parse(
                bankJson(bank(id = "A", sender = "A", timezone = "Mars/Olympus")),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            BankConfigParser.parse(
                bankJson(bank(id = "A", sender = "A", currency = "egp")),
            )
        }
    }

    @Test
    fun malformedJsonIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            BankConfigParser.parse("{\"version\":1,\"banks\":[")
        }
    }

    private fun bankJson(vararg banks: String): String =
        """{"version":1,"banks":[${banks.joinToString(",")}]}"""

    private fun bank(
        id: String,
        sender: String,
        timezone: String = "Africa/Cairo",
        currency: String = "EGP",
    ): String = """
        {
          "id": "$id",
          "displayName": "$id Bank",
          "country": "EG",
          "timezone": "$timezone",
          "defaultCurrency": "$currency",
          "senders": ["$sender"],
          "templates": ["some_template"]
        }
    """.trimIndent()
}
