package com.expensetracker.data.sync

import java.io.File
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * End-to-end transport check against the real `tools/mock_sync_server.py`.
 * Skipped only when Python is unavailable; the Gradle test JVM otherwise
 * starts the server on a free loopback port and exercises all three endpoints.
 */
class MockSyncServerIntegrationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun categoriesProfilesAndTransactionsRoundTripThroughTheMockServer() = runBlocking {
        assumeTrue("python is required for the mock sync server test", pythonAvailable())
        val script = mockServerScript()
        val port = ServerSocket(0).use { it.localPort }
        val token = "integration-token"
        val process = baseProcessBuilder(
            "python",
            script.absolutePath,
            "--port",
            port.toString(),
            "--token",
            token,
        ).start()

        try {
            awaitHealth(port)
            val endpoint = (
                SyncEndpointParser.parse(
                    "http://127.0.0.1:$port",
                    allowCleartextLoopback = true,
                ) as SyncEndpointResult.Valid
                ).endpoint
            val client = SyncBatchClient(allowCleartextLoopback = true)

            val categoryResult = client.sendCategories(
                endpoint,
                token,
                listOf(syncCategory(id = "category-1"), syncCategory(id = "category-2")),
            )
            val profileResult = client.sendProfiles(
                endpoint,
                token,
                listOf(syncProfile(id = "profile-1", name = "CIB 4017", last4 = "4017")),
            )
            val transactionResult = client.sendTransactions(
                endpoint,
                token,
                listOf(syncTransaction(id = java.util.UUID.randomUUID())),
            )

            assertTrue("category result: $categoryResult", categoryResult is SyncBatchResult.Parsed)
            assertTrue("profile result: $profileResult", profileResult is SyncBatchResult.Parsed)
            assertTrue(
                "transaction result: $transactionResult",
                transactionResult is SyncBatchResult.Parsed,
            )

            val state = getState(port)
            assertEquals(
                listOf("categories", "profiles", "transactions"),
                state["order"]!!.jsonArray.map { it.jsonPrimitive.content },
            )
            assertEquals(2, state["categories"]!!.jsonArray.size)
            assertEquals(
                "false",
                state["categories"]!!.jsonArray[0].jsonObject["deleted"]!!
                    .jsonPrimitive.content,
            )

            val transaction = state["transactions"]!!.jsonArray.single().jsonObject
            assertTrue(transaction.containsKey("profileClientId"))
            assertTrue(transaction.containsKey("categoryClientId"))
            assertTrue(transaction.containsKey("origin"))
            assertTrue(transaction.containsKey("notes"))

            val rawState = state.toString()
            assertFalse("last4 must never reach the server", rawState.contains("4017"))
            assertFalse(rawState.contains("instrumentLast4"))
            assertFalse(rawState.contains("rawSmsId"))
            assertFalse(rawState.contains(token))
        } finally {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
            }
        }
    }

    @Test
    fun invalidAmountIsRejectedPerItemByTheMockServer() = runBlocking {
        assumeTrue("python is required for the mock sync server test", pythonAvailable())
        val script = mockServerScript()
        val port = ServerSocket(0).use { it.localPort }
        val token = "integration-token"
        val process = baseProcessBuilder(
            "python",
            script.absolutePath,
            "--port",
            port.toString(),
            "--token",
            token,
        ).start()

        try {
            awaitHealth(port)
            val endpoint = (
                SyncEndpointParser.parse(
                    "http://127.0.0.1:$port",
                    allowCleartextLoopback = true,
                ) as SyncEndpointResult.Valid
                ).endpoint
            val client = SyncBatchClient(allowCleartextLoopback = true)
            val bad = syncTransaction(amountMinor = 0)

            val result = client.sendTransactions(endpoint, token, listOf(bad))
                as SyncBatchResult.Parsed

            assertEquals(emptyList<SyncAcceptedItem>(), result.accepted)
            assertEquals("INVALID_AMOUNT", result.rejected.single().code)
            assertEquals(false, result.rejected.single().retryable)
        } finally {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
            }
        }
    }

    private fun pythonAvailable(): Boolean = runCatching {
        baseProcessBuilder("python", "--version")
            .start()
            .waitFor(10, TimeUnit.SECONDS)
    }.getOrDefault(false)

    /** stdout/stderr go to a temp file so a chatty child cannot block the JVM. */
    private fun baseProcessBuilder(vararg command: String): ProcessBuilder {
        val log = File.createTempFile("mock-sync-server", ".log")
        log.deleteOnExit()
        return ProcessBuilder(*command)
            .redirectErrorStream(true)
            .redirectOutput(log)
    }

    private fun mockServerScript(): File {
        var directory: File? = File(System.getProperty("user.dir")).absoluteFile
        repeat(6) {
            val candidate = directory?.resolve("tools/mock_sync_server.py")
            if (candidate?.isFile == true) return candidate
            directory = directory?.parentFile
        }
        error("tools/mock_sync_server.py not found above ${System.getProperty("user.dir")}")
    }

    private fun awaitHealth(port: Int) {
        val client = OkHttpClient()
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            val ok = runCatching {
                client.newCall(
                    Request.Builder().url("http://127.0.0.1:$port/health").build(),
                ).execute().use { it.code == 200 }
            }.getOrDefault(false)
            if (ok) return
            Thread.sleep(100)
        }
        error("mock sync server did not become healthy")
    }

    private fun getState(port: Int): kotlinx.serialization.json.JsonObject {
        val client = OkHttpClient()
        val body = client.newCall(
            Request.Builder().url("http://127.0.0.1:$port/state").build(),
        ).execute().use { response ->
            check(response.code == 200)
            response.body.string()
        }
        return json.parseToJsonElement(body).jsonObject
    }
}
