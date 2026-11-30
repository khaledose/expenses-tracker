package com.expensetracker.data.llm

import com.expensetracker.data.llm.local.DeviceCapabilityGate
import com.expensetracker.data.llm.local.FakeDeviceCapabilityGate
import com.expensetracker.data.llm.local.FakeLiteRtGenerator
import com.expensetracker.data.llm.local.FakeLocalModelManager
import com.expensetracker.data.llm.local.LiteRtGenerator
import com.expensetracker.data.llm.local.LocalLlmParser
import com.expensetracker.data.llm.local.LocalLlmParserFactory
import com.expensetracker.data.llm.local.LocalModelManager
import com.expensetracker.data.llm.remote.OpenAiCompatibleClient
import com.expensetracker.data.llm.remote.RemoteCallError
import com.expensetracker.data.llm.remote.RemoteEndpointParser
import com.expensetracker.data.llm.remote.RemoteEndpointResult
import com.expensetracker.data.llm.remote.RemoteHttpTimeouts
import com.expensetracker.data.llm.remote.RemoteLlmException
import com.expensetracker.data.llm.remote.RemoteLlmParserFactory
import com.expensetracker.data.llm.remote.RemoteModelCatalog
import com.expensetracker.data.llm.remote.buildRemoteLlmHttpClient
import com.expensetracker.data.llm.remote.chatResponseBody
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.domain.parse.Fixtures
import com.expensetracker.domain.parse.LlmFailureReason
import com.expensetracker.domain.parse.ParserPipeline
import com.expensetracker.domain.parse.llm.LlmParseRequest
import com.expensetracker.domain.parse.llm.PromptBuilder
import com.expensetracker.testing.FakeSecretStore
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class LlmRouterTest {

    private lateinit var server: MockWebServer
    private lateinit var secretStore: FakeSecretStore
    private lateinit var client: OpenAiCompatibleClient

    private val now: Instant = Instant.parse("2026-11-25T10:00:00Z")
    private val request: LlmParseRequest by lazy {
        PromptBuilder().build(RemoteModelCatalog.SYNTHETIC_INPUT)
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        secretStore = FakeSecretStore()
        client = OpenAiCompatibleClient(
            httpClient = buildRemoteLlmHttpClient(
                RemoteHttpTimeouts(connectMillis = 1_000, readMillis = 1_000, callMillis = 3_000),
            ),
            allowCleartextLoopback = true,
            retryDelay = {},
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun localSelectedUsesLocalOnlyWhenReadyAndNeverContactsRemote() = runBlocking {
        secretStore.setRemoteLlmApiKey(TEST_KEY)
        val manager = FakeLocalModelManager(ready = true)
        val generator = FakeLiteRtGenerator("""{"isTransaction":true}""")

        val parser = requireNotNull(router(manager, generator).parserFor(localSettings()))

        assertEquals("litert", parser.descriptor.provider)
        assertEquals("gemma-4-E4B-it", parser.descriptor.model)
        assertEquals(ParserMode.LOCAL_LLM, parser.descriptor.parserMode)
        assertEquals("""{"isTransaction":true}""", parser.parse(request).rawText)
        assertEquals(1, generator.calls)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun localNotReadyReturnsNullAndMakesNoRemoteCall() {
        secretStore.setRemoteLlmApiKey(TEST_KEY)
        val manager = FakeLocalModelManager(ready = false)

        val parser = router(manager).parserFor(localSettings())

        assertNull(parser)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun localSelectedOnAnUnsupportedDeviceReturnsNull() {
        secretStore.setRemoteLlmApiKey(TEST_KEY)
        val manager = FakeLocalModelManager(ready = true)
        val gate = FakeDeviceCapabilityGate(
            FakeDeviceCapabilityGate.unsupportedAssessment(),
        )

        val parser = router(manager, gate = gate).parserFor(localSettings())

        assertNull(parser)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aMismatchedLocalModelIdFallsBackToRules() {
        val manager = FakeLocalModelManager(ready = true)

        val parser = router(manager).parserFor(localSettings(modelId = "some-other-model"))

        assertNull(parser)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun remoteSelectedUsesTheRemoteParser() = runBlocking {
        secretStore.setRemoteLlmApiKey(TEST_KEY)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(chatResponseBody("""{"isTransaction":true}""")),
        )

        val parser = requireNotNull(router(FakeLocalModelManager()).parserFor(remoteSettings()))

        assertEquals("openai-compatible", parser.descriptor.provider)
        assertEquals(TEST_MODEL, parser.descriptor.model)
        assertEquals("""{"isTransaction":true}""", parser.parse(request).rawText)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aRemoteFailureFallsBackToRulesThroughThePipeline() = runBlocking {
        secretStore.setRemoteLlmApiKey(TEST_KEY)
        repeat(3) { server.enqueue(MockResponse().setResponseCode(500)) }
        val parser = requireNotNull(
            router(FakeLocalModelManager(ready = false)).parserFor(remoteSettings()),
        )

        val result = ParserPipeline(parser).parse(Fixtures.input(Fixtures.CIB_DEBIT_CARD), now)

        assertNotNull(result.draft)
        assertEquals(ParserMode.RULES_FALLBACK, result.metadata.parserMode)
        assertEquals(LlmFailureReason.UNAVAILABLE, result.llmFailure)
        assertTrue(server.requestCount >= 1)
    }

    @Test
    fun remoteConsentGatingStillApplies() {
        secretStore.setRemoteLlmApiKey(TEST_KEY)
        val parser = requireNotNull(
            router(FakeLocalModelManager()).parserFor(remoteSettings(consentHost = null)),
        )

        try {
            runBlocking { parser.parse(request) }
            fail("expected ConsentRequired")
        } catch (error: RemoteLlmException) {
            assertEquals(RemoteCallError.ConsentRequired, error.error)
        }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun remoteMissingKeyIsStillRejectedBeforeAnyRequest() {
        val parser = requireNotNull(router(FakeLocalModelManager()).parserFor(remoteSettings()))

        try {
            runBlocking { parser.parse(request) }
            fail("expected MissingApiKey")
        } catch (error: RemoteLlmException) {
            assertEquals(RemoteCallError.MissingApiKey, error.error)
        }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun remoteBlankModelIdIsStillRejectedBeforeAnyRequest() {
        secretStore.setRemoteLlmApiKey(TEST_KEY)
        val parser = requireNotNull(
            router(FakeLocalModelManager()).parserFor(remoteSettings(modelId = "  ")),
        )

        try {
            runBlocking { parser.parse(request) }
            fail("expected BlankModelId")
        } catch (error: RemoteLlmException) {
            assertEquals(RemoteCallError.BlankModelId, error.error)
        }

        assertEquals(0, server.requestCount)
    }

    private fun router(
        manager: LocalModelManager,
        generator: LiteRtGenerator = FakeLiteRtGenerator("""{"isTransaction":true}"""),
        gate: DeviceCapabilityGate = FakeDeviceCapabilityGate(),
    ): LlmRouter = LlmRouter(
        modelManager = manager,
        deviceCapability = gate,
        localParserFactory = LocalLlmParserFactory(LocalLlmParser(manager, generator)),
        remoteParserFactory = RemoteLlmParserFactory(client, secretStore),
    )

    private fun localSettings(
        modelId: String = ParserSettings.DEFAULT_LOCAL_MODEL_ID,
    ): ParserSettings = ParserSettings(
        parserType = ParserType.LOCAL,
        localModelId = modelId,
    )

    private fun remoteSettings(
        consentHost: String? = origin(),
        modelId: String = TEST_MODEL,
    ): ParserSettings = ParserSettings(
        parserType = ParserType.REMOTE,
        remoteBaseUrl = baseUrl(),
        remoteModelId = modelId,
        structuredOutputMode = StructuredOutputMode.AUTO,
        consentHost = consentHost,
    )

    private fun baseUrl(): String = server.url("/v1").toString().trimEnd('/')

    private fun origin(): String {
        val parsed = RemoteEndpointParser.parse(baseUrl(), allowCleartextLoopback = true)
        return (parsed as RemoteEndpointResult.Valid).endpoint.consentOrigin
    }

    private companion object {
        const val TEST_KEY: String = "sk-router-test-not-real"
        const val TEST_MODEL: String = "test-model"
    }
}
