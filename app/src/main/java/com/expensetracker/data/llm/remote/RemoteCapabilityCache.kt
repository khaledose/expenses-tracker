package com.expensetracker.data.llm.remote

import com.expensetracker.domain.model.StructuredOutputMode
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory compatibility cache keyed by normalized endpoint + model id.
 *
 * A process restart starts over, which is intentional: capabilities are
 * discovered cheaply and nothing provider-specific belongs in Room/DataStore.
 */
class RemoteCapabilityCache {

    data class Snapshot(
        val structuredOutputMode: StructuredOutputMode,
        val optionalParametersSupported: Boolean,
    )

    private val entries = ConcurrentHashMap<String, Snapshot>()

    fun get(key: String): Snapshot? = entries[key]

    fun recordSuccess(
        key: String,
        structuredOutputMode: StructuredOutputMode,
        optionalParametersSupported: Boolean,
    ) {
        entries[key] = Snapshot(structuredOutputMode, optionalParametersSupported)
    }

    fun clear() {
        entries.clear()
    }
}
