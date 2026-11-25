package com.expensetracker.domain.parse

import com.expensetracker.data.config.BankConfigParser
import com.expensetracker.domain.model.BankConfigDocument
import com.expensetracker.domain.model.BankProfile
import java.io.File
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Shared loader for the four locked SMS fixtures and the bank asset. */
internal object Fixtures {

    const val CIB_CREDIT_CARD = "cib_credit_card_charge_en"
    const val CIB_INSTAPAY = "cib_instapay_transfer_ar"
    const val CIB_DEBIT_CARD = "cib_debit_card_charge_ar"
    const val HSBC_CREDIT_CARD = "hsbc_credit_card_use_en"

    val allIds: List<String> = listOf(
        CIB_CREDIT_CARD,
        CIB_INSTAPAY,
        CIB_DEBIT_CARD,
        HSBC_CREDIT_CARD,
    )

    private val fixtureDirectory = File("src/test/resources/fixtures")

    val document: BankConfigDocument =
        BankConfigParser.parse(File("src/main/assets/banks.json").readText())

    private val entries: Map<String, Entry> = run {
        val root = Json.parseToJsonElement(
            File(fixtureDirectory, "fixture-metadata.json").readText(),
        ).jsonObject
        root.getValue("fixtures").jsonArray.associate { element ->
            val obj = element.jsonObject
            val id = obj.getValue("id").jsonPrimitive.content
            id to Entry(
                sender = obj.getValue("sender").jsonPrimitive.content,
                file = obj.getValue("file").jsonPrimitive.content,
                receivedAt = Instant.parse(obj.getValue("receivedAt").jsonPrimitive.content),
            )
        }
    }

    fun bank(id: String): BankProfile = document.banks.single { it.id == id }

    fun body(id: String): String = File(fixtureDirectory, entry(id).file).readText()

    fun sender(id: String): String = entry(id).sender

    fun receivedAt(id: String): Instant = entry(id).receivedAt

    fun input(id: String): ParseInput = ParseInput(
        sender = sender(id),
        body = body(id),
        receivedAt = receivedAt(id),
        bank = bank(sender(id)),
    )

    private fun entry(id: String): Entry =
        requireNotNull(entries[id]) { "unknown fixture $id" }

    private data class Entry(
        val sender: String,
        val file: String,
        val receivedAt: Instant,
    )
}
