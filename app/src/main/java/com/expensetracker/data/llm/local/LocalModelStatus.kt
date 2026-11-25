package com.expensetracker.data.llm.local

/** Typed, log-safe model download failure. Never carries response bodies. */
data class LocalModelError(
    val code: LocalModelErrorCode,
    val httpStatus: Int? = null,
)

enum class LocalModelErrorCode {
    INSUFFICIENT_STORAGE,
    NETWORK_FAILURE,
    HTTP_ERROR,
    SIZE_MISMATCH,
    CHECKSUM_MISMATCH,
    IO_FAILURE,
}

/**
 * Lifecycle of the local artifact:
 * NOT_DOWNLOADED → DOWNLOADING → VERIFYING → READY, or → ERROR.
 */
sealed interface LocalModelStatus {

    data object NotDownloaded : LocalModelStatus

    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : LocalModelStatus {
        val progress: Float
            get() = if (totalBytes <= 0L) {
                0f
            } else {
                (bytesDownloaded.toDouble() / totalBytes.toDouble())
                    .toFloat()
                    .coerceIn(0f, 1f)
            }
    }

    data object Verifying : LocalModelStatus

    data object Ready : LocalModelStatus

    data class Error(val error: LocalModelError) : LocalModelStatus
}
