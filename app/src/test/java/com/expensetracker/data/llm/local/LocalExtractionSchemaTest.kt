package com.expensetracker.data.llm.local

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalExtractionSchemaTest {

    @Test
    fun theSchemaIsValidJsonWithThePhase2FieldNames() {
        val schema = Json.parseToJsonElement(LocalExtractionSchema.JSON).jsonObject
        val properties = schema.getValue("properties").jsonObject

        assertEquals(
            setOf(
                "isTransaction",
                "merchant",
                "amount",
                "currency",
                "direction",
                "category",
                "date",
                "time",
                "instrumentLast4",
                "reference",
            ),
            properties.keys,
        )
        assertTrue(schema.getValue("required").toString().contains("isTransaction"))
        assertTrue(LocalExtractionSchema.JSON.contains("\"additionalProperties\": false"))
    }
}
