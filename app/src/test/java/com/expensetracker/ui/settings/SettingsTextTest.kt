package com.expensetracker.ui.settings

import com.expensetracker.data.llm.local.DeviceCapabilityRules
import com.expensetracker.data.llm.local.LocalModelError
import com.expensetracker.data.llm.local.LocalModelErrorCode
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.llm.remote.RemoteCallError
import com.expensetracker.data.llm.remote.RemoteConnectionTestResult
import com.expensetracker.data.llm.remote.RemoteEndpointError
import com.expensetracker.data.sync.SyncEndpointError
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.ingest.InboxImportResult
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTextTest {

    @Test
    fun formatBytesUsesReadableUnits() {
        assertEquals("0 B", SettingsText.formatBytes(0))
        assertEquals("512 B", SettingsText.formatBytes(512))
        assertEquals("1.0 KB", SettingsText.formatBytes(1024))
        assertEquals("1.5 KB", SettingsText.formatBytes(1536))
        assertEquals("1.0 MB", SettingsText.formatBytes(1024L * 1024L))
        assertEquals("327.6 MB", SettingsText.formatBytes(343_490_560L))
        assertEquals("2.0 GB", SettingsText.formatBytes(2L * 1024L * 1024L * 1024L))
    }

    @Test
    fun modelStatusSummaryCoversEveryState() {
        assertEquals("Not downloaded", SettingsText.modelStatusSummary(LocalModelStatus.NotDownloaded))
        assertEquals("Verifying checksum", SettingsText.modelStatusSummary(LocalModelStatus.Verifying))
        assertEquals("Ready", SettingsText.modelStatusSummary(LocalModelStatus.Ready))

        val downloading = SettingsText.modelStatusSummary(
            LocalModelStatus.Downloading(
                bytesDownloaded = 1024L * 1024L,
                totalBytes = 343_490_560L,
            ),
        )
        assertTrue(downloading.contains("1.0 MB"))
        assertTrue(downloading.contains("327.6 MB"))
        assertTrue(downloading.startsWith("Downloading"))

        val failed = SettingsText.modelStatusSummary(
            LocalModelStatus.Error(LocalModelError(LocalModelErrorCode.HTTP_ERROR, 503)),
        )
        assertTrue(failed.startsWith("Download failed"))
        assertTrue(failed.contains("503"))
    }

    @Test
    fun modelErrorTextIsSpecificAndNeverEmpty() {
        assertEquals(
            "not enough free storage",
            SettingsText.modelErrorText(LocalModelError(LocalModelErrorCode.INSUFFICIENT_STORAGE)),
        )
        assertTrue(
            SettingsText.modelErrorText(LocalModelError(LocalModelErrorCode.CHECKSUM_MISMATCH))
                .contains("SHA-256"),
        )
        LocalModelErrorCode.entries.forEach { code ->
            assertTrue(SettingsText.modelErrorText(LocalModelError(code)).isNotBlank())
        }
    }

    @Test
    fun deviceCapabilityTextExplainsFallback() {
        val supported = DeviceCapabilityRules.assess(
            is64Bit = true,
            totalRamBytes = 6L * 1024L * 1024L * 1024L,
            isLowRamDevice = false,
        )
        assertTrue(SettingsText.deviceCapabilityText(supported).contains("supported"))

        val preferred = DeviceCapabilityRules.assess(
            is64Bit = true,
            totalRamBytes = 8L * 1024L * 1024L * 1024L,
            isLowRamDevice = false,
        )
        assertTrue(SettingsText.deviceCapabilityText(preferred).contains("preferred"))

        val lowRam = DeviceCapabilityRules.assess(
            is64Bit = true,
            totalRamBytes = 2L * 1024L * 1024L * 1024L,
            isLowRamDevice = false,
        )
        assertTrue(SettingsText.deviceCapabilityText(lowRam).contains("at least 6 GB"))

        val not64 = DeviceCapabilityRules.assess(
            is64Bit = false,
            totalRamBytes = 8L * 1024L * 1024L * 1024L,
            isLowRamDevice = false,
        )
        assertTrue(SettingsText.deviceCapabilityText(not64).contains("not 64-bit"))
        assertTrue(SettingsText.deviceCapabilityText(not64).contains("Rules fallback"))
    }

    @Test
    fun structuredOutputLabelsAreDistinct() {
        val labels = StructuredOutputMode.entries.map(SettingsText::structuredOutputModeLabel)
        assertEquals(StructuredOutputMode.entries.size, labels.distinct().size)
        assertTrue(labels.all { it.isNotBlank() })
        assertTrue(labels.first().startsWith("Auto"))
    }

    @Test
    fun remoteUrlErrorsAreMapped() {
        RemoteEndpointError.entries.forEach { error ->
            assertTrue(SettingsText.remoteUrlError(error).isNotBlank())
        }
        assertEquals(
            "Only http and https URLs are supported.",
            SettingsText.remoteUrlError(RemoteEndpointError.UNSUPPORTED_SCHEME),
        )
    }

    @Test
    fun syncUrlErrorsAreMapped() {
        SyncEndpointError.entries.forEach { error ->
            assertTrue(SettingsText.syncUrlError(error).isNotBlank())
        }
        assertEquals(
            "The URL is missing a host.",
            SettingsText.syncUrlError(SyncEndpointError.MISSING_HOST),
        )
    }

    @Test
    fun remoteTestTextIncludesTypedFailureOrSuccessDetails() {
        val success = SettingsText.remoteTestText(
            RemoteConnectionTestResult.Success(
                modelId = "mock-parser",
                structuredOutputMode = StructuredOutputMode.JSON_OBJECT,
                latencyMillis = 42,
            ),
        )
        assertTrue(success.contains("mock-parser"))
        assertTrue(success.contains("JSON_OBJECT"))
        assertTrue(success.contains("42 ms"))

        val failure = SettingsText.remoteTestText(
            RemoteConnectionTestResult.Failure(RemoteCallError.MissingApiKey),
        )
        assertTrue(failure.startsWith("Connection failed"))
        assertTrue(failure.contains("API key"))
    }

    @Test
    fun consentMatchesExactOrigin() {
        assertTrue(
            SettingsText.consentGrantedFor(
                baseUrl = "https://api.openai.com/v1",
                consentHost = "https://api.openai.com",
            ),
        )
        // A legacy host-only consent is valid only for https on the default port.
        assertTrue(
            SettingsText.consentGrantedFor(
                baseUrl = "https://api.openai.com/v1",
                consentHost = "api.openai.com",
            ),
        )
        assertFalse(
            SettingsText.consentGrantedFor(
                baseUrl = "https://api.openai.com/v1",
                consentHost = "http://api.openai.com",
            ),
        )
        assertFalse(
            SettingsText.consentGrantedFor(
                baseUrl = "https://api.openai.com:8443/v1",
                consentHost = "https://api.openai.com",
            ),
        )
        assertTrue(
            SettingsText.consentGrantedFor(
                baseUrl = "http://127.0.0.1:11434/v1",
                consentHost = "http://127.0.0.1:11434",
            ),
        )
    }

    @Test
    fun importSummaryExplainsEveryOutcomeAndTruncation() {
        val summary = SettingsText.importSummary(
            InboxImportResult(
                scanned = 10,
                queued = 3,
                alreadyQueued = 2,
                alreadyProcessed = 1,
                rejected = 4,
                unknownSender = 0,
                truncated = true,
            ),
        )

        assertTrue(summary.contains("Scanned 10 message(s)"))
        assertTrue(summary.contains("3 queued for parsing"))
        assertTrue(summary.contains("2 already waiting"))
        assertTrue(summary.contains("1 already imported"))
        assertTrue(summary.contains("4 rejected by the message filter"))
        assertTrue(summary.contains("older messages", ignoreCase = true))
    }

    @Test
    fun emptyImportHasItsOwnSummary() {
        assertEquals(
            "No matching bank messages were found in the inbox.",
            SettingsText.importSummary(InboxImportResult()),
        )
    }

    @Test
    fun importDateIsCompactAndComplete() {
        val text = SettingsText.formatImportDate(LocalDate.of(2026, 11, 12))
        assertTrue(text.contains("12"))
        assertTrue(text.contains("Nov"))
        assertTrue(text.contains("2026"))
    }

    @Test
    fun smsAccessCopyKeepsTheOnDeviceGuarantee() {
        assertTrue(SettingsText.SMS_ACCESS_DISCLOSURE.contains("stays on this device"))
        assertTrue(SettingsText.SMS_ACCESS_HELP_BODY.contains("never message text"))
        assertTrue(SettingsText.SMS_ACCESS_HELP_ACTION.isNotBlank())
        assertTrue(SettingsText.CUSTOM_DATE_MISSING.contains("date"))
    }

    @Test
    fun readinessRequiresSavedUrlModelKeyAndToken() {
        assertFalse(SettingsText.remoteReady(ParserSettings.DEFAULT, hasApiKey = false))
        assertFalse(SettingsText.remoteReady(ParserSettings.DEFAULT, hasApiKey = true))
        assertTrue(
            SettingsText.remoteReady(
                ParserSettings.DEFAULT.copy(remoteModelId = "model-x"),
                hasApiKey = true,
            ),
        )

        assertFalse(SettingsText.syncReady(ParserSettings.DEFAULT, hasSyncToken = true))
        assertFalse(
            SettingsText.syncReady(
                ParserSettings.DEFAULT.copy(syncBaseUrl = "https://sync.example.test/v1"),
                hasSyncToken = false,
            ),
        )
        assertTrue(
            SettingsText.syncReady(
                ParserSettings.DEFAULT.copy(syncBaseUrl = "https://sync.example.test/v1"),
                hasSyncToken = true,
            ),
        )
    }
}
