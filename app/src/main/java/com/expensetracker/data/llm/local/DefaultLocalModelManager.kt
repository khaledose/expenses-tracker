package com.expensetracker.data.llm.local

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Filesystem + HTTP implementation of [LocalModelManager].
 *
 * Download protocol:
 * - an existing `.part` is resumed with `Range: bytes=<length>-` and a 206
 *   response is appended;
 * - a 200 response restarts the file from byte zero;
 * - the completed part must match the descriptor size and SHA-256 exactly;
 * - only then is it atomically renamed to the final name and a `.sha256`
 *   sidecar written.
 *
 * A network or IO interruption keeps the `.part` for the next resume. A size
 * or checksum failure deletes the part so a corrupt file can never be promoted.
 */
class DefaultLocalModelManager(
    /** Resolved per access so a storage-permission change can retarget it. */
    private val modelsDir: () -> File,
    override val artifact: LocalModelArtifact,
    private val httpClient: OkHttpClient = buildLocalModelHttpClient(),
    private val engineRegistry: LocalEngineRegistry = LocalEngineRegistry(),
    private val availableBytes: (File) -> Long = { it.usableSpace },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val statusListener: (LocalModelStatus) -> Unit = {},
) : LocalModelManager {

    private val downloadMutex = Mutex()

    private val _status = MutableStateFlow<LocalModelStatus>(LocalModelStatus.NotDownloaded)
    override val status: StateFlow<LocalModelStatus> = _status.asStateFlow()

    private val modelFile: File get() = File(modelsDir(), artifact.fileName)
    private val partFile: File get() = File(modelsDir(), "${artifact.fileName}.part")
    private val checksumFile: File get() = File(modelsDir(), "${artifact.fileName}.sha256")

    init {
        setStatus(detectInitialStatus())
    }

    override fun modelFileIfReady(): File? {
        if (_status.value !is LocalModelStatus.Ready) return null
        return modelFile.takeIf { it.isFile && it.length() == artifact.sizeBytes }
    }

    override suspend fun download(): LocalModelStatus = downloadMutex.withLock {
        if (modelFileIfReady() != null) {
            setStatus(LocalModelStatus.Ready)
            return@withLock LocalModelStatus.Ready
        }
        try {
            withContext(ioDispatcher) { performDownload() }
        } catch (cancelled: CancellationException) {
            // Keep the part file so the next attempt can resume.
            setStatus(LocalModelStatus.NotDownloaded)
            throw cancelled
        } catch (_: Exception) {
            fail(LocalModelErrorCode.IO_FAILURE)
        }
    }

    override suspend fun delete() {
        downloadMutex.withLock {
            withContext(ioDispatcher) {
                engineRegistry.releaseLoadedEngine()
                modelFile.delete()
                partFile.delete()
                checksumFile.delete()
                setStatus(LocalModelStatus.NotDownloaded)
            }
        }
    }

    override suspend fun adoptLegacyModel(legacyDir: File): LocalModelStatus {
        if (modelFileIfReady() != null) return LocalModelStatus.Ready
        val targetDir = modelsDir()
        if (legacyDir.absolutePath == targetDir.absolutePath) return status.value
        val legacyFile = File(legacyDir, artifact.fileName)
        if (!legacyFile.isFile || legacyFile.length() != artifact.sizeBytes) {
            return status.value
        }
        if (availableBytes(targetDir) < artifact.sizeBytes + STORAGE_HEADROOM_BYTES) {
            return status.value
        }
        return downloadMutex.withLock {
            withContext(ioDispatcher) {
                try {
                    if (!targetDir.isDirectory &&
                        !targetDir.mkdirs() &&
                        !targetDir.isDirectory
                    ) {
                        return@withContext fail(LocalModelErrorCode.IO_FAILURE)
                    }
                    setStatus(LocalModelStatus.Verifying)
                    legacyFile.copyTo(partFile, overwrite = true)
                } catch (_: IOException) {
                    partFile.delete()
                    return@withContext fail(LocalModelErrorCode.IO_FAILURE)
                }
                val promoted = verifyAndPromote()
                if (promoted is LocalModelStatus.Ready) {
                    legacyFile.delete()
                    File(legacyDir, "${artifact.fileName}.sha256").delete()
                    File(legacyDir, "${artifact.fileName}.part").delete()
                }
                promoted
            }
        }
    }

    override fun refresh() {
        if (_status.value is LocalModelStatus.Downloading) return
        setStatus(detectInitialStatus())
    }

    private suspend fun performDownload(): LocalModelStatus {
        val modelsDir = modelsDir()
        if (!modelsDir.isDirectory && !modelsDir.mkdirs() && !modelsDir.isDirectory) {
            return fail(LocalModelErrorCode.IO_FAILURE)
        }

        if (partFile.isFile && partFile.length() > artifact.sizeBytes) {
            partFile.delete()
        }

        val existing = if (partFile.isFile) partFile.length() else 0L
        val remaining = (artifact.sizeBytes - existing).coerceAtLeast(0L)
        if (availableBytes(modelsDir) < remaining + STORAGE_HEADROOM_BYTES) {
            return fail(LocalModelErrorCode.INSUFFICIENT_STORAGE)
        }

        if (existing == artifact.sizeBytes) {
            return verifyAndPromote()
        }

        val requestBuilder = Request.Builder()
            .url(artifact.downloadUrl)
            .get()
            .header("Accept-Encoding", "identity")
        if (existing > 0L) {
            requestBuilder.header("Range", "bytes=$existing-")
        }

        val response = try {
            httpClient.newCall(requestBuilder.build()).execute()
        } catch (_: IOException) {
            return fail(LocalModelErrorCode.NETWORK_FAILURE)
        }

        response.use { wire ->
            val code = wire.code
            val restart = when (code) {
                200 -> true
                206 -> false
                416 -> {
                    if (partFile.isFile && partFile.length() == artifact.sizeBytes) {
                        return verifyAndPromote()
                    }
                    partFile.delete()
                    return fail(LocalModelErrorCode.HTTP_ERROR, code)
                }

                else -> return fail(LocalModelErrorCode.HTTP_ERROR, code)
            }

            val start = if (restart) 0L else existing
            if (restart && partFile.isFile) partFile.delete()

            var oversized = false
            var networkFailure = false
            try {
                FileOutputStream(partFile, !restart && existing > 0L).use { output ->
                    setStatus(LocalModelStatus.Downloading(start, artifact.sizeBytes))
                    val input = wire.body.byteStream()
                    val buffer = ByteArray(BUFFER_BYTES)
                    var written = start
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = try {
                            input.read(buffer)
                        } catch (_: IOException) {
                            networkFailure = true
                            break
                        }
                        if (read < 0) break
                        if (written + read > artifact.sizeBytes) {
                            oversized = true
                            break
                        }
                        output.write(buffer, 0, read)
                        written += read
                        setStatus(LocalModelStatus.Downloading(written, artifact.sizeBytes))
                    }
                }
            } catch (_: IOException) {
                return fail(LocalModelErrorCode.IO_FAILURE)
            }

            if (oversized) {
                partFile.delete()
                return fail(LocalModelErrorCode.SIZE_MISMATCH)
            }
            if (networkFailure) {
                return fail(LocalModelErrorCode.NETWORK_FAILURE)
            }
        }

        if (!partFile.isFile || partFile.length() != artifact.sizeBytes) {
            partFile.delete()
            return fail(LocalModelErrorCode.SIZE_MISMATCH)
        }
        return verifyAndPromote()
    }

    private fun verifyAndPromote(): LocalModelStatus {
        if (!partFile.isFile || partFile.length() != artifact.sizeBytes) {
            partFile.delete()
            return fail(LocalModelErrorCode.SIZE_MISMATCH)
        }

        setStatus(LocalModelStatus.Verifying)
        val digest = try {
            sha256(partFile)
        } catch (_: IOException) {
            partFile.delete()
            return fail(LocalModelErrorCode.IO_FAILURE)
        }
        if (!digest.equals(artifact.sha256, ignoreCase = true)) {
            partFile.delete()
            checksumFile.delete()
            return fail(LocalModelErrorCode.CHECKSUM_MISMATCH)
        }

        try {
            moveAtomically(partFile, modelFile)
        } catch (_: IOException) {
            partFile.delete()
            return fail(LocalModelErrorCode.IO_FAILURE)
        }

        try {
            checksumFile.writeText(artifact.sha256.lowercase() + "\n")
        } catch (_: IOException) {
            modelFile.delete()
            return fail(LocalModelErrorCode.IO_FAILURE)
        }

        setStatus(LocalModelStatus.Ready)
        return LocalModelStatus.Ready
    }

    private fun detectInitialStatus(): LocalModelStatus {
        if (!modelFile.isFile || modelFile.length() != artifact.sizeBytes) {
            return LocalModelStatus.NotDownloaded
        }
        val stored = runCatching { checksumFile.takeIf { it.isFile }?.readText()?.trim() }
            .getOrNull()
        return if (stored != null && stored.equals(artifact.sha256, ignoreCase = true)) {
            LocalModelStatus.Ready
        } else {
            LocalModelStatus.NotDownloaded
        }
    }

    private fun fail(code: LocalModelErrorCode, httpStatus: Int? = null): LocalModelStatus {
        val status = LocalModelStatus.Error(LocalModelError(code, httpStatus))
        setStatus(status)
        return status
    }

    private fun setStatus(value: LocalModelStatus) {
        _status.value = value
        runCatching { statusListener(value) }
    }

    private fun moveAtomically(source: File, target: File) {
        runCatching {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        }.recoverCatching {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }.getOrThrow()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    companion object {
        private const val BUFFER_BYTES: Int = 64 * 1024
        private const val STORAGE_HEADROOM_BYTES: Long = 32L * 1024 * 1024
    }
}

/** Download transport; redirects stay enabled for Hugging Face's CDN hand-off. */
fun buildLocalModelHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .retryOnConnectionFailure(true)
    .build()
