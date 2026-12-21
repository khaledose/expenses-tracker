package com.expensetracker.data.llm.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.domain.model.BankProfile
import com.expensetracker.domain.parse.ParseInput
import com.expensetracker.domain.parse.llm.LlmResponseParseResult
import com.expensetracker.domain.parse.llm.LlmResponseParser
import com.expensetracker.domain.parse.llm.PromptBuilder
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Optional on-device check of the real LiteRT-LM engine.
 *
 * The model is a large, separately downloaded artifact, so the test is skipped
 * when it is not installed. Phase 7 uses it after downloading Gemma 4 E4B via
 * the setup screen to prove that native inference runs and returns text that
 * the shared response parser can turn into JSON. The input is a synthetic
 * message, never a stored user SMS, and nothing here writes the prompt or
 * output to logcat.
 */
@RunWith(AndroidJUnit4::class)
class LocalLlmEngineInstrumentationTest {

    @Test
    fun conversationConfigOptsIntoJsonResponseFormat() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val generator = LiteRtEngineGenerator(
            cacheDir = File(context.cacheDir, "litert-config-test"),
            modelFileProvider = { null },
            engineRegistry = LocalEngineRegistry(),
        )
        try {
            val config = generator.conversationConfig("SYSTEM")
            assertTrue(config.enableResponseFormat)
            assertTrue(config.thinkingConfig?.enableThinking == false)
            assertTrue(config.samplerConfig?.temperature == 0.0)
        } finally {
            generator.close()
        }
    }

    @Test
    fun realEngineReturnsExtractableJsonForSyntheticMessage() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = DefaultLocalModelManager(
            modelsDir = { File(context.filesDir, "models") },
            artifact = LocalModelArtifacts.GEMMA_4_E4B,
        )
        manager.refresh()
        assumeTrue(
            "Gemma 4 E4B is not installed; run the setup-screen download first",
            manager.modelFileIfReady() != null,
        )

        val registry = LocalEngineRegistry()
        val generator = LiteRtEngineGenerator(
            cacheDir = File(context.cacheDir, "litert"),
            modelFileProvider = { manager.modelFileIfReady() },
            engineRegistry = registry,
        )
        try {
            val parser = LocalLlmParser(manager, generator)
            val input = ParseInput(
                sender = "CIB",
                body = SYNTHETIC_BODY,
                receivedAt = Instant.parse("2026-01-01T10:00:00Z"),
                bank = SYNTHETIC_BANK,
            )
            val raw = try {
                withTimeout(TIMEOUT_MILLIS) {
                    parser.parse(PromptBuilder().build(input))
                }
            } catch (error: LocalEngineException) {
                throw AssertionError(
                    "engine failure ${error.failure}: " + causeChain(error),
                    error,
                )
            }

            assertTrue("model returned blank text", raw.rawText.isNotBlank())
            when (val parsed = LlmResponseParser().parse(raw.rawText)) {
                is LlmResponseParseResult.Success -> Unit
                is LlmResponseParseResult.Failure -> fail(
                    "model text was not extractable JSON: ${parsed.error.code}",
                )
            }
        } finally {
            generator.close()
        }
    }

    private fun causeChain(error: Throwable): String =
        generateSequence(error as Throwable?) { it.cause }
            .joinToString(" | ") { cause ->
                "${cause.javaClass.name}: ${cause.message}"
            }

    private companion object {
        const val TIMEOUT_MILLIS = 300_000L

        const val SYNTHETIC_BODY =
            "SYNTHETIC TEST MESSAGE - not a bank message. " +
                "Card 0000 was charged for EGP 12.34 at TEST SHOP on 01/01/2026 12:00."

        val SYNTHETIC_BANK: BankProfile = BankProfile(
            id = "CIB",
            displayName = "Synthetic CIB",
            country = "EG",
            timezone = "Africa/Cairo",
            defaultCurrency = "EGP",
            senders = listOf("CIB"),
            templates = emptyList(),
        )
    }
}
