package com.expensetracker.data.llm

import com.expensetracker.data.llm.local.DeviceCapabilityGate
import com.expensetracker.data.llm.local.LocalLlmParserFactory
import com.expensetracker.data.llm.local.LocalModelManager
import com.expensetracker.data.llm.remote.RemoteLlmParserFactory
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.parse.llm.LlmParser
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chooses the provider for one settings snapshot. Phase 4 asks for a parser,
 * injects it into [com.expensetracker.domain.parse.ParserPipeline], and the
 * pipeline's rules layer remains the fallback for every unavailable provider.
 *
 * Contract:
 * - `LOCAL`: a parser only when the requested model is the locked artifact, the
 *   device passes the RAM/64-bit gate, and the file is READY. Otherwise `null`,
 *   which makes `ParserPipeline` rule-only. Remote is never called in this mode.
 * - `REMOTE`: always a [RemoteLlmParserFactory] parser. Consent, key, and model
 *   checks stay inside the remote parser. A remote failure throws, and the
 *   pipeline falls back to rules. Local fallback after a remote failure is not
 *   implemented deliberately: mixing providers mid-result would misreport
 *   `llmProvider`/`parserMode`, so rules are the safe fallback.
 */
@Singleton
class LlmRouter @Inject constructor(
    private val modelManager: LocalModelManager,
    private val deviceCapability: DeviceCapabilityGate,
    private val localParserFactory: LocalLlmParserFactory,
    private val remoteParserFactory: RemoteLlmParserFactory,
) {

    fun parserFor(settings: ParserSettings): LlmParser? = when (settings.parserType) {
        ParserType.LOCAL -> localParserOrNull(settings)
        ParserType.REMOTE -> remoteParserFactory.create(settings)
    }

    private fun localParserOrNull(settings: ParserSettings): LlmParser? {
        val requestedId = settings.localModelId.trim()
            .ifEmpty { modelManager.artifact.modelId }
        if (!requestedId.equals(modelManager.artifact.modelId, ignoreCase = true)) {
            return null
        }
        if (!deviceCapability.assess().supported) return null
        if (modelManager.modelFileIfReady() == null) return null
        return localParserFactory.create()
    }
}
