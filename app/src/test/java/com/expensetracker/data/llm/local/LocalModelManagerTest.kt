package com.expensetracker.data.llm.local

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalModelManagerTest {

    private lateinit var server: MockWebServer
    private lateinit var modelsDir: File

    private val payload: ByteArray = "tiny-litert-model-payload-for-tests".toByteArray()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        modelsDir = Files.createTempDirectory("expenses-model-manager").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        modelsDir.deleteRecursively()
    }

    @Test
    fun successfulDownloadPromotesVerifiedFileAndPublishesTransitions() = runBlocking {
        enqueueBody(200, payload)
        val statuses = mutableListOf<LocalModelStatus>()
        val manager = manager(listener = { statuses += it })

        val result = manager.download()

        assertEquals(LocalModelStatus.Ready, result)
        assertEquals(LocalModelStatus.Ready, manager.status.value)
        assertNotNull(manager.modelFileIfReady())
        assertArrayEquals(payload, modelFile().readBytes())
        assertEquals(sha256Hex(payload), checksumFile().readText().trim())
        assertFalse(partFile().exists())

        val recorded = server.takeRequest()
        assertNull(recorded.getHeader("Range"))

        assertTrue(statuses.first() is LocalModelStatus.NotDownloaded)
        assertTrue(statuses.any { it is LocalModelStatus.Downloading })
        assertTrue(statuses.any { it is LocalModelStatus.Verifying })
        assertTrue(statuses.last() is LocalModelStatus.Ready)
    }

    @Test
    fun resumesAnExistingPartWithRangeAndAppends206() = runBlocking {
        partFile().writeBytes(payload.copyOfRange(0, 5))
        val remaining = payload.copyOfRange(5, payload.size)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 5-${payload.size - 1}/${payload.size}")
                .setBody(Buffer().write(remaining)),
        )
        val manager = manager()

        val result = manager.download()

        assertEquals(LocalModelStatus.Ready, result)
        assertArrayEquals(payload, modelFile().readBytes())
        assertEquals("bytes=5-", server.takeRequest().getHeader("Range"))
    }

    @Test
    fun a200ResponseRestartsFromByteZeroAndDiscardsThePart() = runBlocking {
        partFile().writeBytes("garbage-prefix".toByteArray())
        enqueueBody(200, payload)
        val manager = manager()

        val result = manager.download()

        assertEquals(LocalModelStatus.Ready, result)
        assertArrayEquals(payload, modelFile().readBytes())
        // The manager asked to resume, but the server ignored Range and sent
        // 200; the part must be truncated and rewritten from byte zero.
        assertEquals(
            "bytes=${"garbage-prefix".toByteArray().size}-",
            server.takeRequest().getHeader("Range"),
        )
    }

    @Test
    fun checksumMismatchDeletesThePartAndNeverPromotes() = runBlocking {
        val artifact = artifact(sha256 = "0".repeat(64))
        enqueueBody(200, payload)
        val manager = manager(artifact = artifact)

        val result = manager.download()

        assertEquals(
            LocalModelStatus.Error(LocalModelError(LocalModelErrorCode.CHECKSUM_MISMATCH)),
            result,
        )
        assertFalse(partFile().exists())
        assertFalse(modelFile().exists())
        assertFalse(checksumFile().exists())
        assertNull(manager.modelFileIfReady())
    }

    @Test
    fun sizeMismatchDeletesThePart() = runBlocking {
        val artifact = artifact(sizeBytes = payload.size.toLong() + 1)
        enqueueBody(200, payload)
        val manager = manager(artifact = artifact)

        val result = manager.download()

        assertEquals(
            LocalModelStatus.Error(LocalModelError(LocalModelErrorCode.SIZE_MISMATCH)),
            result,
        )
        assertFalse(partFile().exists())
        assertFalse(modelFile().exists())
    }

    @Test
    fun anOversizedResponseFailsTheSizeCheckAndDeletesThePart() = runBlocking {
        val artifact = artifact(sizeBytes = payload.size.toLong() - 1)
        enqueueBody(200, payload)
        val manager = manager(artifact = artifact)

        val result = manager.download()

        assertEquals(
            LocalModelStatus.Error(LocalModelError(LocalModelErrorCode.SIZE_MISMATCH)),
            result,
        )
        assertFalse(partFile().exists())
        assertFalse(modelFile().exists())
    }

    @Test
    fun aCompletePartIsVerifiedWithoutTouchingTheNetwork() = runBlocking {
        partFile().writeBytes(payload)
        val manager = manager()

        val result = manager.download()

        assertEquals(LocalModelStatus.Ready, result)
        assertArrayEquals(payload, modelFile().readBytes())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun a416WithAnIncompletePartIsATypedHttpError() = runBlocking {
        partFile().writeBytes(payload.copyOfRange(0, 5))
        server.enqueue(MockResponse().setResponseCode(416))
        val manager = manager()

        val result = manager.download()

        assertEquals(
            LocalModelStatus.Error(LocalModelError(LocalModelErrorCode.HTTP_ERROR, 416)),
            result,
        )
        assertFalse(partFile().exists())
    }

    @Test
    fun insufficientStorageFailsBeforeAnyRequest() = runBlocking {
        val manager = manager(availableBytes = { 0L })

        val result = manager.download()

        assertEquals(
            LocalModelStatus.Error(LocalModelError(LocalModelErrorCode.INSUFFICIENT_STORAGE)),
            result,
        )
        assertEquals(0, server.requestCount)
        assertFalse(partFile().exists())
    }

    @Test
    fun httpFailureIsATypedError() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        val manager = manager()

        val result = manager.download()

        assertEquals(
            LocalModelStatus.Error(LocalModelError(LocalModelErrorCode.HTTP_ERROR, 500)),
            result,
        )
        assertNull(manager.modelFileIfReady())
    }

    @Test
    fun deleteReleasesTheEngineAndRemovesEveryFile() = runBlocking {
        enqueueBody(200, payload)
        val registry = LocalEngineRegistry()
        val releaser = CountingEngineReleaser()
        registry.register(releaser.hook())
        val manager = manager(registry = registry)
        manager.download()
        assertTrue(modelFile().isFile)

        manager.delete()

        assertEquals(1, releaser.releases)
        assertEquals(LocalModelStatus.NotDownloaded, manager.status.value)
        assertFalse(modelFile().exists())
        assertFalse(partFile().exists())
        assertFalse(checksumFile().exists())
        assertNull(manager.modelFileIfReady())
    }

    @Test
    fun aVerifiedFileIsDetectedOnTheNextProcessStart() = runBlocking {
        enqueueBody(200, payload)
        manager().download()

        val restarted = manager()

        assertEquals(LocalModelStatus.Ready, restarted.status.value)
        assertNotNull(restarted.modelFileIfReady())
    }

    private fun manager(
        artifact: LocalModelArtifact = artifact(),
        registry: LocalEngineRegistry = LocalEngineRegistry(),
        availableBytes: (File) -> Long = { Long.MAX_VALUE },
        listener: (LocalModelStatus) -> Unit = {},
    ): DefaultLocalModelManager = DefaultLocalModelManager(
        modelsDir = { modelsDir },
        artifact = artifact,
        httpClient = OkHttpClient(),
        engineRegistry = registry,
        availableBytes = availableBytes,
        statusListener = listener,
    )

    private fun artifact(
        sizeBytes: Long = payload.size.toLong(),
        sha256: String = sha256Hex(payload),
    ): LocalModelArtifact = LocalModelArtifact(
        modelId = "test-model",
        fileName = "tiny.litertlm",
        sizeBytes = sizeBytes,
        sha256 = sha256,
        downloadUrl = server.url("/model").toString(),
    )

    private fun enqueueBody(code: Int, body: ByteArray) {
        server.enqueue(
            MockResponse()
                .setResponseCode(code)
                .setHeader("Content-Type", "application/octet-stream")
                .setBody(Buffer().write(body)),
        )
    }

    private fun modelFile(): File = File(modelsDir, "tiny.litertlm")

    private fun partFile(): File = File(modelsDir, "tiny.litertlm.part")

    private fun checksumFile(): File = File(modelsDir, "tiny.litertlm.sha256")
}
