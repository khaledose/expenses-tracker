package com.expensetracker.ui.settings

import com.expensetracker.data.llm.local.DeviceCapabilityAssessment
import com.expensetracker.data.llm.local.DeviceCapabilityReason
import com.expensetracker.data.llm.local.LocalModelError
import com.expensetracker.data.llm.local.LocalModelErrorCode
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.llm.remote.RemoteConnectionTestResult
import com.expensetracker.data.llm.remote.RemoteEndpointError
import com.expensetracker.data.llm.remote.RemoteEndpointParser
import com.expensetracker.data.llm.remote.RemoteEndpointResult
import com.expensetracker.data.sync.SyncEndpointError
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.StructuredOutputMode
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Static setup copy plus pure formatting/validation helpers.
 *
 * Everything here is deterministic and free of secrets, so it is unit-tested
 * directly and reused by both the screen and the ViewModel notices.
 */
object SettingsText {

    const val TITLE = "Expenses Tracker"
    const val SUBTITLE = "Setup & settings"

    const val SMS_SECTION_TITLE = "SMS access"
    const val SMS_DISCLOSURE =
        "Expenses Tracker reads only transaction messages sent by CIB or HSBC. " +
            "Messages from any other sender, including OTP and promotional messages, are ignored. " +
            "Raw messages stay encrypted on this device and are never included in sync uploads. " +
            "The app does not request READ_SMS."
    const val SMS_PERMISSION_GRANTED = "RECEIVE_SMS: granted"
    const val SMS_PERMISSION_MISSING = "RECEIVE_SMS: not granted"
    const val SMS_PERMANENT_DENIAL =
        "If Android no longer shows the permission dialog, SMS access was permanently denied. " +
            "Enable it for Expenses Tracker in Android app settings."

    const val PARSER_SECTION_TITLE = "Parser"
    const val PARSER_SECTION_SUBTITLE =
        "Bank rules always run first. The selected provider only enriches or fills gaps."
    const val LOCAL_MODE_NOTE =
        "On-device parsing keeps message text on this phone. If the model is not downloaded, " +
            "the device is unsupported, or inference fails, deterministic bank rules are used instead."
    const val MODEL_KEEP_OPEN_NOTE =
        "Keep this screen open while the model downloads. Background model downloads are not " +
            "implemented yet."
    const val API_MODE_NOTE =
        "API mode sends bank message text to the configured host for parsing. It is never used " +
            "silently: on-device mode never calls a remote service."
    const val CONSENT_NOTE =
        "Consent is stored for this exact scheme, host, and port. Changing the base URL clears it " +
            "and the checkbox must be confirmed again."
    const val HTTP_DEBUG_NOTE =
        "Debug builds allow plain http only for localhost/127.0.0.1. Release builds require https."

    const val SYNC_SECTION_TITLE = "Sync"
    const val SYNC_SECTION_SUBTITLE =
        "Parsed transactions are queued in an encrypted outbox and uploaded when the network is available."
    const val SYNC_NOT_CONFIGURED =
        "Sync is disabled until both a saved base URL and a saved token exist."
    const val SYNC_QUEUE_NOTE =
        "Unsynced transactions stay queued and are retried with exponential backoff. Nothing is " +
            "lost while offline, and only parsed transaction fields are uploaded - never raw SMS text."

    const val STATUS_SECTION_TITLE = "Status"
    const val STATUS_NO_CONTENT_NOTE =
        "Only aggregate counts are shown on this screen. Transaction rows, merchants, and amounts " +
            "are never rendered."

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.1f GB", mb / 1024.0)
    }

    fun formatGigabytes(bytes: Long): String =
        String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))

    fun modelStatusSummary(status: LocalModelStatus): String = when (status) {
        LocalModelStatus.NotDownloaded -> "Not downloaded"
        is LocalModelStatus.Downloading ->
            "Downloading - ${formatBytes(status.bytesDownloaded)} of ${formatBytes(status.totalBytes)} " +
                "(${(status.progress * 100).roundToInt()}%)"

        LocalModelStatus.Verifying -> "Verifying checksum"
        LocalModelStatus.Ready -> "Ready"
        is LocalModelStatus.Error -> "Download failed - ${modelErrorText(status.error)}"
    }

    fun modelErrorText(error: LocalModelError): String = when (error.code) {
        LocalModelErrorCode.INSUFFICIENT_STORAGE -> "not enough free storage"
        LocalModelErrorCode.NETWORK_FAILURE -> "the network was unavailable"
        LocalModelErrorCode.HTTP_ERROR ->
            "the model server returned HTTP ${error.httpStatus ?: "error"}"

        LocalModelErrorCode.SIZE_MISMATCH -> "the downloaded size was wrong"
        LocalModelErrorCode.CHECKSUM_MISMATCH -> "SHA-256 verification failed"
        LocalModelErrorCode.IO_FAILURE -> "the model file could not be written"
    }

    fun deviceCapabilityText(assessment: DeviceCapabilityAssessment?): String {
        if (assessment == null) return "Checking this device's local-inference capability..."
        if (assessment.supported) {
            val ram = formatGigabytes(assessment.totalRamBytes)
            val suffix = if (assessment.isPreferredRam) " (preferred)" else ""
            return "Local inference is supported on this device: $ram RAM$suffix."
        }
        val reason = when (assessment.reason) {
            DeviceCapabilityReason.NOT_64_BIT -> "this device is not 64-bit"
            DeviceCapabilityReason.LOW_RAM_DEVICE -> "this is a low-RAM device"
            DeviceCapabilityReason.INSUFFICIENT_RAM -> "at least 4 GB RAM is required"
            null -> "the capability check failed"
        }
        return "Local inference is unavailable because $reason. Rules fallback applies."
    }

    fun structuredOutputModeLabel(mode: StructuredOutputMode): String = when (mode) {
        StructuredOutputMode.AUTO -> "Auto (probe schema, then json_object)"
        StructuredOutputMode.JSON_SCHEMA -> "JSON schema"
        StructuredOutputMode.JSON_OBJECT -> "JSON object"
        StructuredOutputMode.NONE -> "Plain JSON"
    }

    fun remoteUrlError(error: RemoteEndpointError): String = when (error) {
        RemoteEndpointError.BLANK -> "Base URL is required."
        RemoteEndpointError.INVALID_URL ->
            "Enter a full URL, for example https://api.openai.com/v1."

        RemoteEndpointError.UNSUPPORTED_SCHEME -> "Only http and https URLs are supported."
        RemoteEndpointError.MISSING_HOST -> "The URL is missing a host."
        RemoteEndpointError.EMBEDDED_CREDENTIALS ->
            "Do not put credentials in the URL. Use the API key field."

        RemoteEndpointError.QUERY_OR_FRAGMENT_NOT_ALLOWED ->
            "Remove the query string or fragment from the URL."

        RemoteEndpointError.CLEARTEXT_NOT_ALLOWED ->
            "Plain http is only allowed for loopback hosts in debug builds."
    }

    fun syncUrlError(error: SyncEndpointError): String = when (error) {
        SyncEndpointError.BLANK -> "Leave blank to disable sync, or enter a base URL."
        SyncEndpointError.INVALID_URL ->
            "Enter a full URL, for example https://sync.example.com/v1."

        SyncEndpointError.UNSUPPORTED_SCHEME -> "Only http and https URLs are supported."
        SyncEndpointError.MISSING_HOST -> "The URL is missing a host."
        SyncEndpointError.EMBEDDED_CREDENTIALS ->
            "Do not put credentials in the URL. Use the token field."

        SyncEndpointError.QUERY_OR_FRAGMENT_NOT_ALLOWED ->
            "Remove the query string or fragment from the URL."

        SyncEndpointError.CLEARTEXT_NOT_ALLOWED ->
            "Plain http is only allowed for loopback hosts in debug builds."
    }

    fun remoteTestText(result: RemoteConnectionTestResult): String = when (result) {
        is RemoteConnectionTestResult.Success ->
            "Connection OK - model ${result.modelId}, mode ${result.structuredOutputMode.name}, " +
                "${result.latencyMillis} ms."

        is RemoteConnectionTestResult.Failure ->
            "Connection failed - ${result.error.message}"
    }

    /**
     * True when [consentHost] matches the origin derived from [baseUrl].
     * Uses the same canonicalization as the remote parser.
     */
    fun consentGrantedFor(baseUrl: String, consentHost: String?): Boolean {
        val endpoint = when (
            val parsed = RemoteEndpointParser.parse(baseUrl, allowCleartextLoopback = true)
        ) {
            is RemoteEndpointResult.Valid -> parsed.endpoint
            is RemoteEndpointResult.Invalid -> return false
        }
        return RemoteEndpointParser.consentGranted(consentHost, endpoint)
    }

    fun remoteReady(settings: ParserSettings, hasApiKey: Boolean): Boolean =
        settings.remoteBaseUrl.isNotBlank() &&
            settings.remoteModelId.isNotBlank() &&
            hasApiKey

    fun syncReady(settings: ParserSettings, hasSyncToken: Boolean): Boolean =
        settings.syncBaseUrl.isNotBlank() && hasSyncToken
}
