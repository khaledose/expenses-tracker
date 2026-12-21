package com.expensetracker.ui.settings

import com.expensetracker.data.llm.local.DeviceCapabilityAssessment
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.llm.remote.RemoteConnectionTestResult
import com.expensetracker.data.repository.SetupCounts
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.data.sync.SyncRunResult
import com.expensetracker.ingest.InboxImportResult
import com.expensetracker.ingest.SmsImportRange
import java.time.LocalDate

/**
 * One-shot user feedback rendered as a snackbar. [id] makes repeated identical
 * messages observable and lets the UI dismiss exactly the notice it showed.
 */
data class UiNotice(
    val id: Long,
    val message: String,
    val isError: Boolean,
)

/**
 * Everything the setup screen renders. Secrets are represented only by
 * booleans; their values never enter this state.
 */
data class SettingsUiState(
    val settings: ParserSettings = ParserSettings.DEFAULT,
    val smsPermissionGranted: Boolean = false,
    val smsPermissionRequested: Boolean = false,
    val readSmsPermissionGranted: Boolean = false,
    val readPermissionRequested: Boolean = false,
    val importing: Boolean = false,
    val importResult: InboxImportResult? = null,
    val importRange: SmsImportRange = SmsImportRange.DEFAULT,
    /** Inclusive start date for [SmsImportRange.CUSTOM]; null until chosen. */
    val customImportFrom: LocalDate? = null,
    /** Inclusive end date for [SmsImportRange.CUSTOM]; null until chosen. */
    val customImportTo: LocalDate? = null,
    val deviceCapability: DeviceCapabilityAssessment? = null,
    val modelStatus: LocalModelStatus = LocalModelStatus.NotDownloaded,
    val localModelId: String = ParserSettings.DEFAULT_LOCAL_MODEL_ID,
    val localModelSizeBytes: Long = 0L,
    /** True when the model lives in the shared Downloads folder. */
    val modelStorageShared: Boolean = false,
    /** Human-readable active model directory, for the storage status line. */
    val modelStoragePath: String = "",
    val modelBusy: Boolean = false,
    val counts: SetupCounts = SetupCounts(),
    val countsLoading: Boolean = false,
    val hasApiKey: Boolean = false,
    val hasSyncToken: Boolean = false,
    val models: List<String> = emptyList(),
    val modelsLoading: Boolean = false,
    val remoteBusy: Boolean = false,
    val remoteTest: RemoteConnectionTestResult? = null,
    val remoteSaveVersion: Long = 0L,
    val syncBusy: Boolean = false,
    val syncSaveVersion: Long = 0L,
    val syncTestRunning: Boolean = false,
    val syncTestResult: SyncRunResult? = null,
    val notice: UiNotice? = null,
)
