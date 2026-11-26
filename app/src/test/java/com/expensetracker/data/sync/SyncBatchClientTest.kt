package com.expensetracker.data.sync

import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SyncBatchClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun endpoint(path: String = "/v1"): SyncEndpoint {
        val result = SyncEndpointParser.parse(
            server.url(path).toString(),
            allowCleartextLoopback = true,
        )
        return (result as SyncEndpointResult.Valid).endpoint
    }

    private fun client(
        readMillis: Long = 2_000,
        callMillis: Long = 5_000,
    ): SyncBatchClient = SyncBatchClient(
        httpClient = buildSyncHttpClient(
            SyncHttpTimeouts(
                connectMillis = 1_000,
                readMillis = readMillis,
                callMillis = callMillis,
            ),
        ),
        allowCleartextLoopback = true,
    )

    private fun enqueueJson(status: Int, body: String): MockResponse =
        MockResponse()
            .setResponseCode(status)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private fun recordedBody(request: okhttp3.mockwebserver.RecordedRequest): String =
        request.body.readUtf8()

    @Test
    fun acceptedBatchSendsHeadersAndParsedPayloadOnly() = runBlocking {
        val clientId = UUID.randomUUID()
        server.enqueue(
            enqueueJson(
                200,
                """{"accepted":[{"clientId":"$clientId","serverId":"srv-1"}],"rejected":[]}""",
            ),
        )

        val transaction = syncTransaction(
            id = clientId,
            reference = "REF-9",
        )
        val result = client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(transaction))

        assertEquals(
            SyncBatchResult.Parsed(
                accepted = listOf(SyncAcceptedItem(clientId.toString(), "srv-1")),
                rejected = emptyList(),
            ),
            result,
        )

        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("/v1/transactions:batch", request.path)
        assertEquals("Bearer $SYNC_TEST_TOKEN", request.getHeader("Authorization"))
        assertEquals("application/json", request.getHeader("Accept"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        assertNotNull(UUID.fromString(request.getHeader("Idempotency-Key")))

        val body = recordedBody(request)
        assertFalse("token must never be in the body", body.contains(SYNC_TEST_TOKEN))

        val item = Json.parseToJsonElement(body)
            .jsonObject["transactions"]!!
            .jsonArray
            .single()
            .jsonObject

        assertEquals(
            setOf(
                "clientId",
                "occurredAt",
                "occurredOn",
                "timePrecision",
                "bankCode",
                "profileClientId",
                "categoryClientId",
                "merchant",
                "amountMinor",
                "currency",
                "direction",
                "category",
                "channel",
                "origin",
                "notes",
                "reference",
                "parserVersion",
            ),
            item.keys,
        )
        assertEquals(clientId.toString(), item["clientId"]!!.jsonPrimitive.content)
        assertEquals("2026-11-25T11:02:00+02:00", item["occurredAt"]!!.jsonPrimitive.content)
        assertEquals("2026-11-25", item["occurredOn"]!!.jsonPrimitive.content)
        assertEquals("EXACT", item["timePrecision"]!!.jsonPrimitive.content)
        assertEquals("CIB", item["bankCode"]!!.jsonPrimitive.content)
        assertEquals("profile-cib-primary", item["profileClientId"]!!.jsonPrimitive.content)
        assertEquals("category-shopping", item["categoryClientId"]!!.jsonPrimitive.content)
        assertEquals("Flash Technolog", item["merchant"]!!.jsonPrimitive.content)
        assertEquals(8_721L, item["amountMinor"]!!.jsonPrimitive.long)
        assertEquals("EGP", item["currency"]!!.jsonPrimitive.content)
        assertEquals("DEBIT", item["direction"]!!.jsonPrimitive.content)
        assertEquals("SHOPPING", item["category"]!!.jsonPrimitive.content)
        assertEquals("CARD", item["channel"]!!.jsonPrimitive.content)
        assertEquals("SMS", item["origin"]!!.jsonPrimitive.content)
        assertTrue(item["notes"] is JsonNull)
        assertEquals("REF-9", item["reference"]!!.jsonPrimitive.content)
        assertEquals("rules-1.0", item["parserVersion"]!!.jsonPrimitive.content)

        // Local-only fields must never leave the device.
        assertFalse(body.contains("4017"))
        assertFalse(body.contains("instrumentLast4"))
        assertFalse(body.contains("rawSmsId"))
        assertFalse(body.contains("receivedAt"))
        assertFalse(body.contains("sender"))
    }

    @Test
    fun absentReferenceIsSentAsExplicitNull() = runBlocking {
        server.enqueue(enqueueJson(200, """{"accepted":[],"rejected":[]}"""))

        client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction(merchant = null)))

        val body = recordedBody(server.takeRequest(1, TimeUnit.SECONDS)!!)
        val item = Json.parseToJsonElement(body)
            .jsonObject["transactions"]!!
            .jsonArray
            .single()
            .jsonObject

        assertTrue(item["merchant"] is JsonNull)
        assertTrue(item["reference"] is JsonNull)
    }

    @Test
    fun eachBatchGetsItsOwnIdempotencyKey() = runBlocking {
        repeat(2) {
            server.enqueue(enqueueJson(200, """{"accepted":[],"rejected":[]}"""))
        }

        val sync = client()
        val transactions = listOf(syncTransaction())
        sync.sendTransactions(endpoint(), SYNC_TEST_TOKEN, transactions)
        sync.sendTransactions(endpoint(), SYNC_TEST_TOKEN, transactions)

        val first = server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Idempotency-Key")
        val second = server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Idempotency-Key")
        assertNotEquals(first, second)
        assertNotNull(UUID.fromString(first))
        assertNotNull(UUID.fromString(second))
    }

    @Test
    fun partialRejectionReturnsBothLists() = runBlocking {
        val acceptedId = UUID.randomUUID()
        val rejectedId = UUID.randomUUID()
        server.enqueue(
            enqueueJson(
                200,
                """
                {
                  "accepted":[{"clientId":"$acceptedId","serverId":"srv-a"}],
                  "rejected":[{"clientId":"$rejectedId","code":"VALIDATION_ERROR","retryable":false}]
                }
                """.trimIndent(),
            ),
        )

        val result = client().sendTransactions(
            endpoint(),
            SYNC_TEST_TOKEN,
            listOf(syncTransaction(id = acceptedId), syncTransaction(id = rejectedId)),
        )

        assertEquals(
            SyncBatchResult.Parsed(
                accepted = listOf(SyncAcceptedItem(acceptedId.toString(), "srv-a")),
                rejected = listOf(
                    SyncRejectedItem(rejectedId.toString(), "VALIDATION_ERROR", retryable = false),
                ),
            ),
            result,
        )
    }

    @Test
    fun retryableFlagIsParsed() = runBlocking {
        val retryableId = UUID.randomUUID()
        val permanentId = UUID.randomUUID()
        server.enqueue(
            enqueueJson(
                200,
                """
                {
                  "accepted":[],
                  "rejected":[
                    {"clientId":"$retryableId","code":"UPSTREAM","retryable":true},
                    {"clientId":"$permanentId","code":"BAD_DATA","retryable":false}
                  ]
                }
                """.trimIndent(),
            ),
        )

        val result = client().sendTransactions(
            endpoint(),
            SYNC_TEST_TOKEN,
            listOf(syncTransaction(id = retryableId), syncTransaction(id = permanentId)),
        ) as SyncBatchResult.Parsed

        assertTrue(result.rejected.first { it.clientId == retryableId.toString() }.retryable)
        assertFalse(result.rejected.first { it.clientId == permanentId.toString() }.retryable)
    }

    @Test
    fun unauthorizedAndForbiddenMapToAuthFailure() = runBlocking {
        server.enqueue(enqueueJson(401, """{"error":"unauthorized"}"""))
        assertEquals(
            SyncBatchResult.AuthFailure,
            client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction())),
        )

        server.enqueue(enqueueJson(403, """{"error":"forbidden"}"""))
        assertEquals(
            SyncBatchResult.AuthFailure,
            client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction())),
        )
    }

    @Test
    fun conflictMapsToConflict() = runBlocking {
        server.enqueue(enqueueJson(409, """{"error":"duplicate"}"""))

        assertEquals(
            SyncBatchResult.Conflict,
            client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction())),
        )
    }

    @Test
    fun rateLimitHonorsRetryAfter() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "42")
                .setBody("""{"error":"slow down"}"""),
        )

        assertEquals(
            SyncBatchResult.RateLimited(42),
            client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction())),
        )
    }

    @Test
    fun serverErrorsMapToServerFailure() = runBlocking {
        server.enqueue(enqueueJson(500, """{"error":"boom"}"""))
        assertEquals(
            SyncBatchResult.ServerFailure(500),
            client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction())),
        )

        server.enqueue(enqueueJson(408, ""))
        assertEquals(
            SyncBatchResult.ServerFailure(408),
            client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction())),
        )
    }

    @Test
    fun redirectIsNotFollowed() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", server.url("/elsewhere")),
        )

        assertEquals(
            SyncBatchResult.UnexpectedStatus(302),
            client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction())),
        )
        // Redirects are disabled, so only the original request reached the server.
        assertEquals(1, server.requestCount)
    }

    @Test
    fun malformedSuccessBodiesAreRejected() = runBlocking {
        val sync = client()
        listOf("not json", "{}", "[]", """{"accepted":"nope"}""").forEach { body ->
            server.enqueue(enqueueJson(200, body))
            assertEquals(
                "body: $body",
                SyncBatchResult.MalformedResponse,
                sync.sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction())),
            )
        }
    }

    @Test
    fun missingResultArrayIsTreatedAsEmpty() = runBlocking {
        server.enqueue(enqueueJson(200, """{"accepted":[]}"""))

        assertEquals(
            SyncBatchResult.Parsed(accepted = emptyList(), rejected = emptyList()),
            client().sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction())),
        )
    }

    @Test
    fun timeoutMapsToTimeout() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val result = client(readMillis = 250, callMillis = 1_000)
            .sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction()))

        assertEquals(SyncBatchResult.Timeout, result)
    }

    @Test
    fun ioFailureMapsToNetworkFailure() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        val result = client()
            .sendTransactions(endpoint(), SYNC_TEST_TOKEN, listOf(syncTransaction()))

        assertEquals(SyncBatchResult.NetworkFailure, result)
    }

    @Test
    fun manualTransactionSendsNullBankAndNullParents() = runBlocking {
        server.enqueue(enqueueJson(200, """{"accepted":[],"rejected":[]}"""))

        client().sendTransactions(
            endpoint(),
            SYNC_TEST_TOKEN,
            listOf(
                syncTransaction(
                    bankId = null,
                    profileId = null,
                    categoryId = null,
                    origin = com.expensetracker.domain.model.TransactionOrigin.MANUAL,
                    notes = "lunch with team",
                ),
            ),
        )

        val item = Json.parseToJsonElement(recordedBody(server.takeRequest(1, TimeUnit.SECONDS)!!))
            .jsonObject["transactions"]!!
            .jsonArray
            .single()
            .jsonObject

        assertTrue(item["bankCode"] is JsonNull)
        assertTrue(item["profileClientId"] is JsonNull)
        assertTrue(item["categoryClientId"] is JsonNull)
        assertEquals("MANUAL", item["origin"]!!.jsonPrimitive.content)
        assertEquals("lunch with team", item["notes"]!!.jsonPrimitive.content)
    }

    @Test
    fun profilePayloadHasOnlyStableIdentityAndDisplayFields() = runBlocking {
        server.enqueue(enqueueJson(200, """{"accepted":[],"rejected":[]}"""))

        client().sendProfiles(
            endpoint(),
            SYNC_TEST_TOKEN,
            listOf(syncProfile(id = "profile-1", name = "CIB 4017 card", last4 = "4017")),
        )

        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("/v1/profiles:batch", request.path)
        val body = recordedBody(request)
        val item = Json.parseToJsonElement(body)
            .jsonObject["profiles"]!!
            .jsonArray
            .single()
            .jsonObject

        assertEquals(
            setOf("clientId", "type", "name", "bankCode", "deleted"),
            item.keys,
        )
        assertEquals("profile-1", item["clientId"]!!.jsonPrimitive.content)
        assertEquals("CREDIT", item["type"]!!.jsonPrimitive.content)
        assertEquals("CIB card", item["name"]!!.jsonPrimitive.content)
        assertEquals("CIB", item["bankCode"]!!.jsonPrimitive.content)
        assertEquals("false", item["deleted"]!!.jsonPrimitive.content)

        // Privacy: no card suffix or SMS sender ids.
        assertFalse(body.contains("4017"))
        assertFalse(body.contains("last4"))
        assertFalse(body.contains("sender"))
    }

    @Test
    fun categoryPayloadAndTombstoneFlag() = runBlocking {
        server.enqueue(enqueueJson(200, """{"accepted":[],"rejected":[]}"""))
        server.enqueue(enqueueJson(200, """{"accepted":[],"rejected":[]}"""))

        val sync = client()
        sync.sendCategories(endpoint(), SYNC_TEST_TOKEN, listOf(syncCategory()))
        sync.sendCategories(
            endpoint(),
            SYNC_TEST_TOKEN,
            listOf(syncCategory(deletedAt = SYNC_TEST_NOW)),
        )

        val live = Json.parseToJsonElement(
            recordedBody(server.takeRequest(1, TimeUnit.SECONDS)!!),
        ).jsonObject["categories"]!!.jsonArray.single().jsonObject
        assertEquals(setOf("clientId", "name", "icon", "color", "deleted"), live.keys)
        assertEquals("shopping", live["icon"]!!.jsonPrimitive.content)
        assertEquals("#7A5C00", live["color"]!!.jsonPrimitive.content)
        assertEquals("false", live["deleted"]!!.jsonPrimitive.content)

        val tombstone = Json.parseToJsonElement(
            recordedBody(server.takeRequest(1, TimeUnit.SECONDS)!!),
        ).jsonObject["categories"]!!.jsonArray.single().jsonObject
        assertEquals("true", tombstone["deleted"]!!.jsonPrimitive.content)
    }

    @Test
    fun blankTokenNeverSendsARequest() = runBlocking {
        val result = client().sendTransactions(endpoint(), "   ", listOf(syncTransaction()))

        assertEquals(SyncBatchResult.AuthFailure, result)
        assertEquals(0, server.requestCount)
    }
}
