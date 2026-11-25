package com.expensetracker.data.llm.local

/**
 * JSON Schema passed to `ResponseFormat.json(...)` for constrained local
 * decoding. The shape matches Phase 2's internal contract exactly; the local
 * model output is still parsed and validated by `LlmResponseParser` and
 * `LlmFieldValidator`.
 */
object LocalExtractionSchema {

    val JSON: String = """
        {
          "type": "object",
          "properties": {
            "isTransaction": { "type": "boolean" },
            "merchant": { "type": ["string", "null"] },
            "amount": { "type": ["string", "null"] },
            "currency": { "type": ["string", "null"] },
            "direction": { "type": ["string", "null"] },
            "category": { "type": ["string", "null"] },
            "date": { "type": ["string", "null"] },
            "time": { "type": ["string", "null"] },
            "instrumentLast4": { "type": ["string", "null"] },
            "reference": { "type": ["string", "null"] }
          },
          "required": ["isTransaction"],
          "additionalProperties": false
        }
    """.trimIndent()
}
