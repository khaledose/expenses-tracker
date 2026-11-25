package com.expensetracker.resources

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 1 guarantees the four locked SMS samples and their metadata are
 * present for the Phase 2 parser. This test fails if a fixture is deleted,
 * renamed, or the HSBC received timestamp changes.
 */
class FixtureResourcesTest {

    private val fixtureDirectory = File("src/test/resources/fixtures")

    @Test
    fun fourLockedFixturesArePresentAndNonBlank() {
        val metadata = loadMetadata()

        assertEquals(1, metadata.version)
        assertEquals(4, metadata.fixtures.size)
        assertEquals(4, metadata.fixtures.map { it.id }.distinct().size)

        metadata.fixtures.forEach { fixture ->
            val body = File(fixtureDirectory, fixture.file)
            assertTrue("missing fixture ${fixture.file}", body.isFile)
            assertTrue("empty fixture ${fixture.file}", body.readText().isNotBlank())
        }
    }

    @Test
    fun fixtureSendersMatchTheLockedBanks() {
        val byId = loadMetadata().fixtures.associateBy { it.id }

        assertEquals("CIB", byId.getValue("cib_credit_card_charge_en").sender)
        assertEquals("CIB", byId.getValue("cib_instapay_transfer_ar").sender)
        assertEquals("CIB", byId.getValue("cib_debit_card_charge_ar").sender)
        assertEquals("HSBC", byId.getValue("hsbc_credit_card_use_en").sender)
    }

    @Test
    fun hsbcReceivedAtIsLocked() {
        val hsbc = loadMetadata().fixtures.single { it.sender == "HSBC" }

        assertEquals("2026-11-23T14:15:00+02:00", hsbc.receivedAt)
    }

    @Test
    fun fixtureBodiesKeepTheirLockedIdentifiers() {
        fun body(id: String): String =
            File(fixtureDirectory, loadMetadata().fixtures.single { it.id == id }.file)
                .readText()

        assertTrue(body("cib_credit_card_charge_en").contains("Flash Technolog"))
        assertTrue(body("cib_credit_card_charge_en").contains("160498.61"))
        assertTrue(body("cib_instapay_transfer_ar").contains("5c762bc4"))
        assertTrue(body("cib_debit_card_charge_ar").contains("PAYPAL  SAMMELKARTE"))
        assertTrue(body("cib_debit_card_charge_ar").contains("4912.19 USD"))
        assertTrue(body("hsbc_credit_card_use_en").contains("APPLE.COM/BILL"))
    }

    private fun loadMetadata(): FixtureMetadata = Json.decodeFromString(
        FixtureMetadata.serializer(),
        File(fixtureDirectory, "fixture-metadata.json").readText(),
    )

    @Serializable
    private data class FixtureMetadata(
        val version: Int,
        val fixtures: List<FixtureMetadataEntry>,
    )

    @Serializable
    private data class FixtureMetadataEntry(
        val id: String,
        val file: String,
        val sender: String,
        val receivedAt: String,
    )
}
