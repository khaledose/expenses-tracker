package com.expensetracker.data.llm.local

import com.expensetracker.domain.model.ParserSettings

/**
 * One downloadable local model artifact. Everything the downloader needs is
 * injectable so unit tests can point at a MockWebServer payload with their own
 * size and digest instead of the production 343 MB file.
 */
data class LocalModelArtifact(
    val modelId: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val downloadUrl: String,
) {
    init {
        require(modelId.isNotBlank()) { "modelId must not be blank" }
        require(fileName.isNotBlank()) { "fileName must not be blank" }
        require(!fileName.contains('/') && !fileName.contains('\\')) {
            "fileName must be a plain file name"
        }
        require(sizeBytes > 0) { "sizeBytes must be positive" }
        require(SHA256_PATTERN.matches(sha256)) { "sha256 must be 64 hex characters" }
        require(downloadUrl.startsWith("https://") || downloadUrl.startsWith("http://")) {
            "downloadUrl must be HTTP(S)"
        }
    }

    private companion object {
        val SHA256_PATTERN: Regex = Regex("[0-9a-fA-F]{64}")
    }
}

/** The single locked production artifact from docs/MODEL.md. */
object LocalModelArtifacts {

    val QWEN3_0_6B: LocalModelArtifact = LocalModelArtifact(
        modelId = ParserSettings.DEFAULT_LOCAL_MODEL_ID,
        fileName = "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
        sizeBytes = 343_490_560L,
        sha256 = "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0",
        downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/" +
            "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm?download=true",
    )

    val DEFAULT: LocalModelArtifact get() = QWEN3_0_6B
}
