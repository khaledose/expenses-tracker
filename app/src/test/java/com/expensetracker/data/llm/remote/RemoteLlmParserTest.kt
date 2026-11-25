package com.expensetracker.data.llm.remote

import com.expensetracker.data.secret.SecretStore
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.domain.parse.llm.LlmParseRequest
import com.expensetracker.domain.parse.llm.PromptBuilder
import com.expensetracker.testing.FakeSecretStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RemoteLlmParserTest {

    private lateinit var server: MockWebServer
    private lateinit var secretStore: FakeSecretStore
    private lateinit var client: OpenAiCompatibleClient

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

    private fun baseUrl(): String = server.url("/v1").toString().trimEnd('/')

    private fun origin(): String {
        val parsed = RemoteEndpointParser.parse(baseUrl(), allowCleartextLoopback = true)
        return (parsed as RemoteEndpointResult.Valid).endpoint.consentOrigin
    }

    private fun settings(
        consentHost: String? = origin(),
        modelId: String = TEST_MODEL,
        baseUrl: String = baseUrl(),
    ): ParserSettings = ParserSettings(
        parserType = ParserType.REMOTE,
        remoteBaseUrl = baseUrl,
        remoteModelId = modelId,
        structuredOutputMode = StructuredOutputMode.AUTO,
        consentHost = consentHost,
    )

    private fun parser(settings: ParserSettings = settings()): RemoteLlmParser =
        RemoteLlmParser(settings = settings, secretStore = secretStore, client = client)

    private fun parserFailure(parser: RemoteLlmParser): RemoteLlmException = try {
        runBlocking { parser.parse(request) }
        throw AssertionError("expected the remote parser to fail")
    } catch (error: RemoteLlmException) {
        error
    }

    private fun enqueueChatContent(content: String) {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(chatResponseBody(content)),
        )
    }

    @Test
    fun successfulParseReturnsRawTextAndRemoteDescriptor() = runBlocking {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        enqueueChatContent("""{"isTransaction":true}""")

        val parser = parser()
        val result = parser.parse(request)

        assertEquals("""{"isTransaction":true}""", result.rawText)
        assertEquals("openai-compatible", parser.descriptor.provider)
        assertEquals(TEST_MODEL, parser.descriptor.model)
        assertEquals(ParserMode.REMOTE_LLM, parser.descriptor.parserMode)
        assertEquals(PromptBuilder.PROMPT_VERSION, parser.descriptor.promptVersion)
        assertFalse(parser.descriptor.toString().contains(TEST_API_KEY))

        val recorded = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer $TEST_API_KEY", recorded.getHeader("Authorization"))
    }

    @Test
    fun apiKeyIsReadFromSecretStoreOnEveryCall() = runBlocking {
        val parser = parser()

        secretStore.setRemoteLlmApiKey("sk-first-not-real")
        enqueueChatContent("""{"isTransaction":true}""")
        parser.parse(request)
        val first = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("Bearer sk-first-not-real", first.getHeader("Authorization"))

        secretStore.setRemoteLlmApiKey("sk-second-not-real")
        enqueueChatContent("""{"isTransaction":true}""")
        parser.parse(request)
        val second = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("Bearer sk-second-not-real", second.getHeader("Authorization"))
    }

    @Test
    fun consentMismatchBlocksBeforeAnyRequest() {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)

        val error = parserFailure(
            parser(settings(consentHost = "https://other.example")),
        )

        assertEquals(RemoteCallError.ConsentRequired, error.error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun missingConsentBlocksBeforeAnyRequest() {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)

        val error = parserFailure(parser(settings(consentHost = null)))

        assertEquals(RemoteCallError.ConsentRequired, error.error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun blankApiKeyBlocksBeforeAnyRequest() {
        val error = parserFailure(parser())

        assertEquals(RemoteCallError.MissingApiKey, error.error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun blankModelIdBlocksBeforeAnyRequest() {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)

        val error = parserFailure(parser(settings(modelId = "   ")))

        assertEquals(RemoteCallError.BlankModelId, error.error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun cleartextHttpIsRejectedUnderReleasePolicyBeforeAnyRequest() {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        val releaseClient = OpenAiCompatibleClient(
            httpClient = buildRemoteLlmHttpClient(),
            allowCleartextLoopback = false,
            retryDelay = {},
        )
        val releaseParser = RemoteLlmParser(
            settings = settings(),
            secretStore = secretStore,
            client = releaseClient,
        )

        val error = parserFailure(releaseParser)

        assertEquals(
            RemoteCallError.InvalidBaseUrl(RemoteEndpointError.CLEARTEXT_NOT_ALLOWED),
            error.error,
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun authFailureExposesNoKeyMaterial() {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        server.enqueue(MockResponse().setResponseCode(401))

        val error = parserFailure(parser())

        assertEquals(RemoteCallError.Authentication, error.error)
        assertFalse(error.message.orEmpty().contains(TEST_API_KEY))
        assertFalse(error.toString().contains(TEST_API_KEY))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun invalidModelJsonIsReturnedForThePhase2Validator() = runBlocking {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        enqueueChatContent("this is not json")

        val result = parser().parse(request)

        assertEquals("this is not json", result.rawText)
    }

    @Test
    fun emptyModelOutputIsATypedProviderError() {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        enqueueChatContent("")

        val error = parserFailure(parser())

        assertEquals(RemoteCallError.EmptyResponse, error.error)
    }

    @Test
    fun secretStoreCanClearTheApiKey() {
        val store: SecretStore = secretStore
        store.setRemoteLlmApiKey(TEST_API_KEY)
        assertEquals(TEST_API_KEY, store.remoteLlmApiKey())

        store.setRemoteLlmApiKey(null)
        assertEquals(null, store.remoteLlmApiKey())
    }
}
