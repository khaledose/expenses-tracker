package com.expensetracker.data.llm.remote

import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.StructuredOutputMode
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

class RemoteModelCatalogTest {

    private lateinit var server: MockWebServer
    private lateinit var secretStore: FakeSecretStore
    private lateinit var catalog: RemoteModelCatalog

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        secretStore = FakeSecretStore()
        catalog = RemoteModelCatalog(
            client = OpenAiCompatibleClient(
                httpClient = buildRemoteLlmHttpClient(
                    RemoteHttpTimeouts(connectMillis = 1_000, readMillis = 1_000, callMillis = 3_000),
                ),
                allowCleartextLoopback = true,
                retryDelay = {},
            ),
            secretStore = secretStore,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun settings(modelId: String = TEST_MODEL): ParserSettings = ParserSettings(
        remoteBaseUrl = server.url("/v1").toString().trimEnd('/'),
        remoteModelId = modelId,
        structuredOutputMode = StructuredOutputMode.AUTO,
    )

    private fun enqueueChat(content: String) {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(chatResponseBody(content)),
        )
    }

    @Test
    fun testConnectionUsesSyntheticTextAndReportsSuccess() = runBlocking {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        enqueueChat("""{"isTransaction":true}""")

        val result = catalog.testConnection(settings())

        assertTrue(result is RemoteConnectionTestResult.Success)
        result as RemoteConnectionTestResult.Success
        assertEquals(TEST_MODEL, result.modelId)
        assertEquals(StructuredOutputMode.JSON_SCHEMA, result.structuredOutputMode)

        val recorded = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("Bearer $TEST_API_KEY", recorded.getHeader("Authorization"))
        val body = recorded.body.readUtf8()

        assertTrue(body.contains("SYNTHETIC CONNECTION TEST"))
        assertTrue(body.contains("not a bank message"))
        // No locked fixture or user message content is ever used for the test.
        assertFalse(body.contains("Flash Technolog"))
        assertFalse(body.contains("5c762bc4"))
        assertFalse(body.contains("PAYPAL"))
        assertFalse(body.contains("160498.61"))
        assertFalse(body.contains("20462.52"))
    }

    @Test
    fun testConnectionReturnsTypedFailureReason() = runBlocking {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        server.enqueue(MockResponse().setResponseCode(401))

        val result = catalog.testConnection(settings())

        assertEquals(
            RemoteConnectionTestResult.Failure(RemoteCallError.Authentication),
            result,
        )
    }

    @Test
    fun testConnectionRequiresKeyAndModelBeforeNetwork() = runBlocking {
        assertEquals(
            RemoteConnectionTestResult.Failure(RemoteCallError.MissingApiKey),
            catalog.testConnection(settings()),
        )

        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        assertEquals(
            RemoteConnectionTestResult.Failure(RemoteCallError.BlankModelId),
            catalog.testConnection(settings(modelId = "  ")),
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun listModelsReadsCurrentSettingsAndKey() = runBlocking {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"data":[{"id":"model-a"},{"id":"model-b"}]}"""),
        )

        val result = catalog.listModels(settings())

        assertEquals(RemoteModelsResult.Success(listOf("model-a", "model-b")), result)
        val recorded = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("/v1/models", recorded.path)
        assertEquals("Bearer $TEST_API_KEY", recorded.getHeader("Authorization"))
    }

    @Test
    fun manualModelFallbackIsSurfacedFromTheCatalog() = runBlocking {
        secretStore.setRemoteLlmApiKey(TEST_API_KEY)
        server.enqueue(MockResponse().setResponseCode(404))

        assertEquals(
            RemoteModelsResult.ManualModelRequired(404),
            catalog.listModels(settings()),
        )
    }
}
