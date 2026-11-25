package com.expensetracker.data.llm.local

import java.io.File
import kotlinx.coroutines.flow.StateFlow

/**
 * Owns the on-device model file lifecycle. Implementations store the artifact
 * in app-private storage, download resumably, verify the exact size and
 * SHA-256, and never expose a partially downloaded file.
 */
interface LocalModelManager {

    val artifact: LocalModelArtifact

    val status: StateFlow<LocalModelStatus>

    /** Returns the verified model file, or `null` when it is not ready. */
    fun modelFileIfReady(): File?

    /** Downloads (or resumes downloading) and verifies the artifact. */
    suspend fun download(): LocalModelStatus

    /** Releases any loaded engine and deletes the model, part, and sidecar. */
    suspend fun delete()

    /** Re-reads the on-disk state without touching the network. */
    fun refresh()
}
