package com.expensetracker.data.llm.remote

import com.expensetracker.domain.model.StructuredOutputMode
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiCompatibleClientTest {

    private lateinit var server: MockWebServer
    private val delays = mutableListOf<Long>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun baseUrl(): String = server.url("/v1").toString().trimEnd('/')

    private fun client(
        readMillis: Long = 1_000,
        callMillis: Long = 3_000,
    ): OpenAiCompatibleClient = OpenAiCompatibleClient(
        httpClient = buildRemoteLlmHttpClient(
            RemoteHttpTimeouts(
                connectMillis = 1_000,
                readMillis = readMillis,
                callMillis = callMillis,
            ),
        ),
        allowCleartextLoopback = true,
        retryDelay = { delays += it },
        capabilityCache = RemoteCapabilityCache(),
    )

    private fun enqueueJson(status: Int, body: String): MockResponse =
        MockResponse()
            .setResponseCode(status)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private fun enqueueChat(content: String) = enqueueJson(200, chatResponseBody(content))

    private fun recordedJson(): kotlinx.serialization.json.JsonObject =
        requestJson(server.takeRequest(1, TimeUnit.SECONDS)!!.body.readUtf8())

    @Test
    fun listModelsParsesDataIdsAndSendsBearerAuth() = runBlocking {
        server.enqueue(
            enqueueJson(
                200,
                """{"object":"list","data":[{"id":"gpt-4o-mini"},{"id":"gpt-test"},{"id":"gpt-test"}]}""",
            ),
        )

        val result = client().listModels(baseUrl(), TEST_API_KEY)

        assertEquals(
            RemoteModelsResult.Success(listOf("gpt-4o-mini", "gpt-test")),
            result,
        )
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("GET", request.method)
        assertEquals("/v1/models", request.path)
        assertEquals("Bearer $TEST_API_KEY", request.getHeader("Authorization"))
        assertEquals("application/json", request.getHeader("Accept"))
    }

    @Test
    fun listModels404And405MeanManualModelRequired() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(405))

        val client = client()
        assertEquals(
            RemoteModelsResult.ManualModelRequired(404),
            client.listModels(baseUrl(), TEST_API_KEY),
        )
        assertEquals(
            RemoteModelsResult.ManualModelRequired(405),
            client.listModels(baseUrl(), TEST_API_KEY),
        )
    }

    @Test
    fun listModelsAuthFailureAndMalformedBodyAreTyped() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(enqueueJson(200, "not-json"))

        val client = client()
        assertEquals(
            RemoteModelsResult.Failure(RemoteCallError.Authentication),
            client.listModels(baseUrl(), TEST_API_KEY),
        )
        assertEquals(
            RemoteModelsResult.Failure(RemoteCallError.InvalidResponse),
            client.listModels(baseUrl(), TEST_API_KEY),
        )
    }

    @Test
    fun successfulChatSendsExpectedHeadersAndBody() = runBlocking {
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))

        val result = client().chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertTrue(result is RemoteChatResult.Success)
        assertEquals("""{"isTransaction":true}""", (result as RemoteChatResult.Success).content)
        assertEquals(StructuredOutputMode.JSON_SCHEMA, result.structuredOutputMode)

        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("POST", request.method)
        assertEquals("/v1/chat/completions", request.path)
        assertEquals("Bearer $TEST_API_KEY", request.getHeader("Authorization"))
        assertEquals("application/json", request.getHeader("Accept"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))

        val body = requestJson(request.body.readUtf8())
        assertEquals(TEST_MODEL, body.text("model"))
        assertEquals("0", body["temperature"]?.jsonPrimitive?.content)
        assertEquals("256", body["max_completion_tokens"]?.jsonPrimitive?.content)

        val messages = body["messages"] as JsonArray
        assertEquals(2, messages.size)
        assertEquals("system", messages[0].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals(TEST_SYSTEM_PROMPT, messages[0].jsonObject["content"]?.jsonPrimitive?.content)
        assertEquals("user", messages[1].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals(TEST_USER_PROMPT, messages[1].jsonObject["content"]?.jsonPrimitive?.content)

        val responseFormat = body["response_format"]!!.jsonObject
        assertEquals("json_schema", responseFormat["type"]?.jsonPrimitive?.content)
        val schema = responseFormat["json_schema"]!!.jsonObject
        assertEquals("expense_transaction", schema["name"]?.jsonPrimitive?.content)
        assertTrue(schema["schema"] is kotlinx.serialization.json.JsonObject)
    }

    @Test
    fun contentPartsAreConcatenated() = runBlocking {
        server.enqueue(enqueueJson(200, chatResponseBodyWithParts("""{"a":""", "1}")))

        val result = client().chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertEquals("""{"a":1}""", (result as RemoteChatResult.Success).content)
    }

    @Test
    fun jsonSchemaFallbackToJsonObjectIsCached() = runBlocking {
        server.enqueue(
            enqueueJson(
                400,
                errorResponseBody("response_format json_schema is not supported"),
            ),
        )
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))

        val client = client()
        val first = client.chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )
        assertTrue(first is RemoteChatResult.Success)
        assertEquals(StructuredOutputMode.JSON_OBJECT, (first as RemoteChatResult.Success).structuredOutputMode)

        val firstBody = recordedJson()
        val secondBody = recordedJson()
        assertEquals("json_schema", firstBody["response_format"]!!.jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("json_object", secondBody["response_format"]!!.jsonObject["type"]?.jsonPrimitive?.content)

        // The next call starts at the working mode: only one request is needed.
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))
        val second = client.chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )
        assertTrue(second is RemoteChatResult.Success)
        assertEquals(StructuredOutputMode.JSON_OBJECT, (second as RemoteChatResult.Success).structuredOutputMode)
        assertEquals(3, server.requestCount)
        val thirdBody = recordedJson()
        assertEquals("json_object", thirdBody["response_format"]!!.jsonObject["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun optionalParameterRejectionRetriesMinimalAndIsCached() = runBlocking {
        server.enqueue(
            enqueueJson(
                400,
                errorResponseBody("Unsupported parameter: 'temperature' is not supported"),
            ),
        )
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))

        val client = client()
        val first = client.chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )
        assertTrue(first is RemoteChatResult.Success)
        assertEquals(StructuredOutputMode.JSON_SCHEMA, (first as RemoteChatResult.Success).structuredOutputMode)

        val firstBody = recordedJson()
        val retryBody = recordedJson()
        assertTrue(firstBody.containsKey("temperature"))
        assertTrue(firstBody.containsKey("max_completion_tokens"))
        assertFalse(retryBody.containsKey("temperature"))
        assertFalse(retryBody.containsKey("max_completion_tokens"))
        assertEquals(
            "json_schema",
            retryBody["response_format"]!!.jsonObject["type"]?.jsonPrimitive?.content,
        )

        // Cached: the next call starts without the rejected optional fields.
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))
        val second = client.chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )
        assertTrue(second is RemoteChatResult.Success)
        val thirdBody = recordedJson()
        assertFalse(thirdBody.containsKey("temperature"))
        assertFalse(thirdBody.containsKey("max_completion_tokens"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun explicitNoneModeOmitsResponseFormat() = runBlocking {
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))

        val result = client().chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
            mode = StructuredOutputMode.NONE,
        )

        assertTrue(result is RemoteChatResult.Success)
        val body = recordedJson()
        assertFalse(body.containsKey("response_format"))
    }

    @Test
    fun authNotFoundAndValidationStatusesAreTyped() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(422))
        server.enqueue(MockResponse().setResponseCode(422))

        val client = client()
        suspend fun call(mode: StructuredOutputMode = StructuredOutputMode.AUTO) = client.chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
            mode = mode,
        )

        assertEquals(
            RemoteChatResult.Failure(RemoteCallError.Authentication),
            call(),
        )
        assertEquals(
            RemoteChatResult.Failure(RemoteCallError.Authentication),
            call(),
        )
        assertEquals(
            RemoteChatResult.Failure(RemoteCallError.NotFound),
            call(),
        )
        // Unknown 400/422 probes the minimal payload once, then reports.
        assertEquals(
            RemoteChatResult.Failure(RemoteCallError.Rejected(422)),
            call(StructuredOutputMode.NONE),
        )
    }

    @Test
    fun rateLimitHonorsRetryAfterAndRetriesOnce() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "2"))
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))

        val result = client().chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertTrue(result is RemoteChatResult.Success)
        assertEquals(listOf(2_000L), delays)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun rateLimitWithoutRetryAfterUsesShortDelay() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))

        val result = client().chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertTrue(result is RemoteChatResult.Success)
        assertEquals(listOf(250L), delays)
    }

    @Test
    fun autoModeFallsBackFromSchemaToJsonObjectToNone() = runBlocking {
        server.enqueue(
            enqueueJson(400, errorResponseBody("response_format json_schema unsupported")),
        )
        server.enqueue(
            enqueueJson(400, errorResponseBody("response_format json_object unsupported")),
        )
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))

        val result = client().chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertTrue(result is RemoteChatResult.Success)
        assertEquals(StructuredOutputMode.NONE, (result as RemoteChatResult.Success).structuredOutputMode)
        recordedJson()
        recordedJson()
        val third = recordedJson()
        assertFalse(third.containsKey("response_format"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun requestTimeoutStatusIsRetriedOnce() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(408))
        server.enqueue(enqueueChat("""{"isTransaction":true}"""))

        val result = client().chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertTrue(result is RemoteChatResult.Success)
        assertEquals(listOf(250L), delays)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun serverErrorsAreRetriedOnlyOnce() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(503))

        val result = client().chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertEquals(
            RemoteChatResult.Failure(RemoteCallError.ServerFailure(503)),
            result,
        )
        assertEquals(2, server.requestCount)
    }

    @Test
    fun timeoutsAreRetriedOnceThenTyped() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val result = client(readMillis = 150, callMillis = 2_000).chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertEquals(RemoteChatResult.Failure(RemoteCallError.Timeout), result)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun redirectsAreNotFollowed() = runBlocking {
        val target = MockWebServer()
        target.start()
        try {
            target.enqueue(enqueueChat("""{"isTransaction":true}"""))
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", target.url("/v1/chat/completions").toString()),
            )

            val result = client().chat(
                baseUrl = baseUrl(),
                apiKey = TEST_API_KEY,
                modelId = TEST_MODEL,
                systemPrompt = TEST_SYSTEM_PROMPT,
                userPrompt = TEST_USER_PROMPT,
            )

            assertEquals(
                RemoteChatResult.Failure(RemoteCallError.Rejected(302)),
                result,
            )
            assertEquals(1, server.requestCount)
            assertEquals(0, target.requestCount)
        } finally {
            target.shutdown()
        }
    }

    @Test
    fun malformedEnvelopeAndEmptyContentAreTypedButInvalidJsonIsLeftForValidation() = runBlocking {
        server.enqueue(enqueueJson(200, "garbage"))
        server.enqueue(enqueueJson(200, chatResponseBody("")))
        server.enqueue(enqueueChat("this is not json"))

        val client = client()
        suspend fun call() = client.chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertEquals(
            RemoteChatResult.Failure(RemoteCallError.InvalidResponse),
            call(),
        )
        assertEquals(
            RemoteChatResult.Failure(RemoteCallError.EmptyResponse),
            call(),
        )
        assertEquals(
            RemoteChatResult.Success("this is not json", StructuredOutputMode.JSON_SCHEMA),
            call(),
        )
    }

    @Test
    fun blankApiKeyOrModelIsBlockedBeforeAnyRequest() = runBlocking {
        val client = client()

        assertEquals(
            RemoteChatResult.Failure(RemoteCallError.MissingApiKey),
            client.chat(
                baseUrl = baseUrl(),
                apiKey = "  ",
                modelId = TEST_MODEL,
                systemPrompt = TEST_SYSTEM_PROMPT,
                userPrompt = TEST_USER_PROMPT,
            ),
        )
        assertEquals(
            RemoteChatResult.Failure(RemoteCallError.BlankModelId),
            client.chat(
                baseUrl = baseUrl(),
                apiKey = TEST_API_KEY,
                modelId = "   ",
                systemPrompt = TEST_SYSTEM_PROMPT,
                userPrompt = TEST_USER_PROMPT,
            ),
        )
        assertEquals(
            RemoteModelsResult.Failure(RemoteCallError.MissingApiKey),
            client.listModels(baseUrl(), " "),
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun apiKeyNeverAppearsInErrorsOrRequestUrl() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))

        val result = client().chat(
            baseUrl = baseUrl(),
            apiKey = TEST_API_KEY,
            modelId = TEST_MODEL,
            systemPrompt = TEST_SYSTEM_PROMPT,
            userPrompt = TEST_USER_PROMPT,
        )

        assertTrue(result is RemoteChatResult.Failure)
        val error = (result as RemoteChatResult.Failure).error
        assertFalse(error.toString().contains(TEST_API_KEY))
        assertFalse(error.message.contains(TEST_API_KEY))

        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertFalse(request.path!!.contains(TEST_API_KEY))
        assertNull(request.requestUrl?.query)
        assertEquals("Bearer $TEST_API_KEY", request.getHeader("Authorization"))
    }
}
