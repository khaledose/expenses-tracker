package com.expensetracker.data.llm.local

import com.expensetracker.domain.model.ParserSettings

/**
 * One downloadable local model artifact. Everything the downloader needs is
 * injectable so unit tests can point at a MockWebServer payload with their own
 * size and digest instead of the production 3.66 GB file.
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

    val GEMMA_4_E4B: LocalModelArtifact = LocalModelArtifact(
        modelId = ParserSettings.DEFAULT_LOCAL_MODEL_ID,
        fileName = "gemma-4-E4B-it.litertlm",
        sizeBytes = 3_659_530_240L,
        sha256 = "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0",
        downloadUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/" +
            "resolve/main/gemma-4-E4B-it.litertlm?download=true",
    )

    val DEFAULT: LocalModelArtifact get() = GEMMA_4_E4B
}
