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
import com.expensetracker.data.sync.SyncRunResult
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.ingest.InboxImportResult
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Static setup copy plus pure formatting/validation helpers.
 *
 * Everything here is deterministic and free of secrets, so it is unit-tested
 * directly and reused by both the screen and the ViewModel notices.
 */
object SettingsText {

    /**
     * The single short prominent-disclosure sentence shown next to the import
     * action. The full permission explanation lives behind
     * [SMS_ACCESS_HELP_ACTION] so the page stays scannable.
     */
    const val SMS_ACCESS_DISCLOSURE =
        "Reads bank transaction messages only when you import. Message text stays on this device."
    const val SMS_ACCESS_HELP_ACTION = "How SMS access works"
    const val SMS_ACCESS_HELP_BODY =
        "Expenses Tracker reads only transaction messages from configured bank senders and " +
            "strong financial messages from unknown senders when auto-create is on; OTP and " +
            "promotions are ignored. Raw messages stay encrypted on this device, and SMS " +
            "access is optional: inbox access is used only to import older messages and to " +
            "list sender IDs when you choose a bank channel from the inbox. Channel selection " +
            "reads sender IDs and dates only, never message text. Message text leaves the " +
            "device only if you configure API parsing and give consent on the Parser page. " +
            "If Android no longer shows the permission prompt, enable SMS access for " +
            "Expenses Tracker in app settings."
    const val SMS_PERMISSION_GRANTED = "SMS access granted"
    const val SMS_PERMISSION_MISSING = "SMS access not granted"

    const val IMPORT_SECTION_TITLE = "Import messages"
    const val READ_PERMISSION_GRANTED = "Inbox access granted"
    const val READ_PERMISSION_MISSING = "Inbox access not granted"
    const val READ_PERMISSION_DENIED =
        "Inbox access was not granted. Enable it in app settings and try again."
    const val IMPORT_IN_PROGRESS = "Scanning the inbox..."
    const val IMPORT_BUTTON = "Import messages"
    const val READ_PERMISSION_BUTTON = "Allow inbox access"
    const val CUSTOM_DATE_LABEL = "Import from"
    const val CUSTOM_DATE_PLACEHOLDER = "Choose a date"
    const val CUSTOM_DATE_MISSING = "Choose a date to import from."
    const val HELP_DIALOG_CLOSE = "Close"

    const val PARSER_SECTION_SUBTITLE = "Rules always run first; the selected provider fills gaps."
    const val LOCAL_MODE_NOTE =
        "On-device parsing keeps message text on this phone; bank rules are used when the model " +
            "is unavailable or fails."
    const val MODEL_KEEP_OPEN_NOTE = "Keep this screen open while the model downloads."
    const val API_MODE_NOTE =
        "API mode sends bank message text to the configured host; the app never switches to it silently."
    const val CONSENT_NOTE =
        "Consent covers this exact scheme, host, and port; changing the base URL clears it."

    const val SYNC_SECTION_TITLE = "Sync"
    const val SYNC_SECTION_SUBTITLE =
        "Parsed transactions are queued in an encrypted outbox and uploaded when the network is available."
    const val SYNC_NOT_CONFIGURED = "Sync is disabled until a base URL and token are saved."

    /** Compact but complete bank-local date, e.g. "12 Nov 2026". */
    fun formatImportDate(date: java.time.LocalDate): String =
        date.format(
            java.time.format.DateTimeFormatter.ofPattern(
                "d MMM yyyy",
                java.util.Locale.getDefault(),
            ),
        )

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

    fun syncTestText(result: SyncRunResult): String = when (result) {
        SyncRunResult.Completed -> "Connection OK - the outbox was accepted."
        SyncRunResult.HasMore -> "Connection OK - more rows are waiting; sync continues automatically."
        SyncRunResult.Transient -> "Connection failed - the server or network did not answer. Retry later."
        SyncRunResult.AuthFailure -> "Connection failed - the server rejected the token."
        SyncRunResult.NotConfigured -> "Connection failed - save a base URL and token first."
    }

    fun importSummary(result: InboxImportResult): String {
        if (result.scanned == 0) {
            return "No matching bank messages were found in the inbox."
        }
        val detail = buildList {
            add("${result.queued} queued for parsing")
            if (result.alreadyQueued > 0) add("${result.alreadyQueued} already waiting")
            if (result.alreadyProcessed > 0) add("${result.alreadyProcessed} already imported")
            if (result.rejected > 0) add("${result.rejected} rejected by the message filter")
            if (result.unknownSender > 0) add("${result.unknownSender} not from an allowlisted bank")
        }
        val truncated = if (result.truncated) {
            " Older messages beyond the scan limit were skipped."
        } else {
            ""
        }
        return "Scanned ${result.scanned} message(s): " +
            "${detail.joinToString(", ")}.$truncated"
    }
}
