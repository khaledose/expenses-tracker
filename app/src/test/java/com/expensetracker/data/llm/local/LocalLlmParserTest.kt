package com.expensetracker.data.llm.local

import com.expensetracker.domain.model.ParserMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LocalLlmParserTest {

    private val responseJson = """{"isTransaction":true,"merchant":"Cafe","amount":"12.50"}"""

    @Test
    fun returnsRawModelTextAndTheLocalDescriptor() = runBlocking {
        val manager = FakeLocalModelManager()
        val generator = FakeLiteRtGenerator(responseJson)
        val parser = LocalLlmParser(manager, generator)

        val result = parser.parse(llmRequest())

        assertEquals(responseJson, result.rawText)
        assertEquals("litert", parser.descriptor.provider)
        assertEquals("gemma-4-E4B-it", parser.descriptor.model)
        assertEquals(ParserMode.LOCAL_LLM, parser.descriptor.parserMode)
        assertEquals(1, generator.calls)
        assertEquals(LocalExtractionSchema.JSON, generator.lastJsonSchema)
        assertEquals("SYSTEM", generator.lastSystemPrompt)
        assertEquals("<sms>synthetic</sms>", generator.lastUserPrompt)
    }

    @Test
    fun refusesToCallTheGeneratorWhenTheModelIsNotReady() = runBlocking {
        val manager = FakeLocalModelManager(ready = false)
        val generator = FakeLiteRtGenerator(responseJson)
        val parser = LocalLlmParser(manager, generator)

        try {
            parser.parse(llmRequest())
            fail("expected MODEL_NOT_READY")
        } catch (error: LocalEngineException) {
            assertEquals(LocalEngineFailure.MODEL_NOT_READY, error.failure)
        }

        assertEquals(0, generator.calls)
    }

    @Test
    fun propagatesATypedEngineFailureForPipelineFallback() = runBlocking {
        val manager = FakeLocalModelManager()
        val generator = FakeLiteRtGenerator {
            throw LocalEngineException(LocalEngineFailure.OUT_OF_MEMORY)
        }
        val parser = LocalLlmParser(manager, generator)

        try {
            parser.parse(llmRequest())
            fail("expected OUT_OF_MEMORY")
        } catch (error: LocalEngineException) {
            assertEquals(LocalEngineFailure.OUT_OF_MEMORY, error.failure)
            assertTrue(error.message.orEmpty().contains("OUT_OF_MEMORY"))
        }

        assertEquals(1, generator.calls)
    }

    @Test
    fun thePromptVersionComesFromTheSharedBuilder() {
        val parser = LocalLlmParser(FakeLocalModelManager(), FakeLiteRtGenerator(responseJson))

        assertEquals(
            com.expensetracker.domain.parse.llm.PromptBuilder.PROMPT_VERSION,
            parser.descriptor.promptVersion,
        )
    }
}
