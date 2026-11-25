package com.expensetracker.ingest

import com.expensetracker.data.llm.LlmRouter
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.parse.llm.LlmParser
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-process snapshot of the currently configured LLM parser.
 *
 * The processor takes this interface rather than [LlmRouter] directly so tests
 * (and future providers) can return `null`, which makes
 * [com.expensetracker.domain.parse.ParserPipeline] rules-only.
 */
fun interface LlmParserProvider {
    fun parserFor(settings: ParserSettings): LlmParser?
}

@Singleton
class RouterLlmParserProvider @Inject constructor(
    private val router: LlmRouter,
) : LlmParserProvider {

    override fun parserFor(settings: ParserSettings): LlmParser? = router.parserFor(settings)
}
