package com.expensetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.BuildConfig
import com.expensetracker.data.llm.local.DeviceCapabilityGate
import com.expensetracker.data.llm.local.LocalModelManager
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.llm.local.ModelStorageLocation
import com.expensetracker.data.llm.remote.RemoteConnectionTestResult
import com.expensetracker.data.llm.remote.RemoteCallError
import com.expensetracker.data.llm.remote.RemoteEndpointParser
import com.expensetracker.data.llm.remote.RemoteEndpointResult
import com.expensetracker.data.llm.remote.RemoteModelCatalog
import com.expensetracker.data.llm.remote.RemoteModelsResult
import com.expensetracker.data.repository.SetupStatusStore
import com.expensetracker.data.secret.SecretStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncEndpointParser
import com.expensetracker.data.sync.SyncEndpointResult
import com.expensetracker.data.sync.SyncEngine
import com.expensetracker.data.sync.SyncRunResult
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.ingest.SmsInboxImporter
import com.expensetracker.ingest.SmsImportRange
import com.expensetracker.ui.permissions.ReadSmsPermissionChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Setup/settings orchestration.
 *
 * Secrets only ever travel through [SecretStore]; the UI state records whether
 * a secret exists and never its value. Every DataStore/SecretStore/network/
 * model interaction is dispatched through the injected IO dispatcher.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val secretStore: SecretStore,
    private val localModelManager: LocalModelManager,
    private val modelStorage: ModelStorageLocation,
    private val deviceCapabilityGate: DeviceCapabilityGate,
    private val remoteModelCatalog: RemoteModelCatalog,
    private val statusStore: SetupStatusStore,
    private val syncScheduler: SyncScheduler,
    private val syncEngine: SyncEngine,
    private val permissionChecker: SmsPermissionChecker,
    private val inboxImporter: SmsInboxImporter,
    private val readPermissionChecker: ReadSmsPermissionChecker,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            localModelId = localModelManager.artifact.modelId,
            localModelSizeBytes = localModelManager.artifact.sizeBytes,
            modelStatus = localModelManager.status.value,
            modelStorageShared = modelStorage.isShared,
            modelStoragePath = modelStorage.dir.path,
        ),
    )

    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var noticeSequence: Long = 0L
    private var startImportAfterPermission: Boolean = false

    /** Test seam for the import window; production uses the system clock. */
    internal var clock: java.time.Clock = java.time.Clock.systemUTC()

    /** Test seam for the locale week; production reads the device locale. */
    internal var firstDayOfWeek: java.time.DayOfWeek =
        java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            localModelManager.status.collect { status ->
                _uiState.update { it.copy(modelStatus = status) }
            }
        }
        viewModelScope.launch {
            refreshEnvironment()
            loadCounts()
        }
        viewModelScope.launch {
            statusStore.observeCounts()
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update { it.copy(countsLoading = false) }
                }
                .collect { counts ->
                    _uiState.update {
                        it.copy(counts = counts, countsLoading = false)
                    }
                }
        }
    }

    /** Called from `ON_RESUME`: permission, secrets, capability, model, and counts. */
    fun onResume() {
        viewModelScope.launch {
            refreshEnvironment()
            continuePendingReadImport()
            loadCounts()
        }
    }

    fun refreshCounts() {
        viewModelScope.launch { loadCounts() }
    }

    fun onSmsPermissionRequested() {
        _uiState.update { it.copy(smsPermissionRequested = true) }
    }

    fun onSmsPermissionResult(granted: Boolean) {
        _uiState.update {
            it.copy(smsPermissionGranted = granted, smsPermissionRequested = true)
        }
        publishNotice(
            message = if (granted) {
                "SMS access granted. Only CIB and HSBC messages will be processed."
            } else {
                "SMS access was not granted. Transactions cannot be received until it is enabled."
            },
            isError = !granted,
        )
    }

    fun onReadPermissionRequested() {
        startImportAfterPermission = true
        _uiState.update { it.copy(readPermissionRequested = true) }
    }

    fun onReadPermissionResult(granted: Boolean) {
        _uiState.update {
            it.copy(
                readSmsPermissionGranted = granted,
                readPermissionRequested = true,
            )
        }
        if (granted) {
            if (startImportAfterPermission) {
                startImportAfterPermission = false
                importInbox()
            }
        } else {
            startImportAfterPermission = false
            publishNotice(SettingsText.READ_PERMISSION_DENIED, isError = true)
        }
    }

    /**
     * Imports older inbox messages through the same raw-first pipeline as live
     * SMS, limited to the selected preset window. Every candidate is queued for
     * [com.expensetracker.ingest.ProcessSmsWorker], so a long import never
     * parses on the UI thread and re-running it is safe.
     */
    fun importInbox() {
        if (_uiState.value.importing) return
        val state = _uiState.value
        if (!state.importRange.canImport(state.customImportFrom, state.customImportTo)) {
            publishNotice(SettingsText.CUSTOM_DATE_MISSING, isError = true)
            return
        }
        val from = state.importRange.lowerBound(
            clock = clock,
            customDate = state.customImportFrom,
            firstDayOfWeek = firstDayOfWeek,
        )
        val toExclusive = state.importRange.upperBoundExclusive(state.customImportTo)
        _uiState.update { it.copy(importing = true, importResult = null) }
        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    inboxImporter.import(from = from, toExclusive = toExclusive)
                }
                _uiState.update { it.copy(importing = false, importResult = result) }
                publishNotice(SettingsText.importSummary(result))
                loadCounts()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update { it.copy(importing = false) }
                publishNotice(
                    "Could not read the SMS inbox. Check inbox access and try again.",
                    isError = true,
                )
            }
        }
    }

    /** Selects the preset import window; the choice applies to the next import. */
    fun selectImportRange(range: SmsImportRange) {
        _uiState.update { it.copy(importRange = range) }
    }

    /**
     * Records the closed range for [SmsImportRange.CUSTOM] and selects that
     * range so both chosen dates are visible immediately.
     */
    fun setCustomImportRange(from: java.time.LocalDate, to: java.time.LocalDate) {
        _uiState.update {
            it.copy(
                importRange = SmsImportRange.CUSTOM,
                customImportFrom = from,
                customImportTo = to,
            )
        }
    }

    fun selectParserType(type: ParserType) {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { settingsRepository.setParserType(type) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not save the parser mode.", isError = true)
            }
        }
    }

    /** Rule/LLM confidence at or above which a parse is saved automatically. */
    fun setConfidenceThreshold(value: Double) {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    settingsRepository.setConfidenceThreshold(value)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not save the confidence threshold.", isError = true)
            }
        }
    }

    /** Whether an unknown financial sender may create a bank and card. */
    fun setAutoCreateEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    settingsRepository.setAutoCreateEnabled(enabled)
                }
                publishNotice(
                    if (enabled) {
                        "Unknown financial senders can create banks and cards for review."
                    } else {
                        "Unknown senders are ignored; only configured banks are parsed."
                    },
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not save the auto-create setting.", isError = true)
            }
        }
    }

    fun downloadModel() {
        if (_uiState.value.modelBusy) return
        _uiState.update { it.copy(modelBusy = true) }
        viewModelScope.launch {
            try {
                val status = withContext(ioDispatcher) { localModelManager.download() }
                if (status is LocalModelStatus.Error) {
                    publishNotice(SettingsText.modelStatusSummary(status), isError = true)
                } else {
                    publishNotice("Model download complete. On-device parsing is ready.")
                }
                loadCounts()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Model download failed.", isError = true)
            } finally {
                _uiState.update { it.copy(modelBusy = false) }
            }
        }
    }

    fun deleteModel() {
        if (_uiState.value.modelBusy) return
        _uiState.update { it.copy(modelBusy = true) }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { localModelManager.delete() }
                publishNotice("Model deleted. Rules fallback applies until it is downloaded again.")
                loadCounts()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not delete the model.", isError = true)
            } finally {
                _uiState.update { it.copy(modelBusy = false) }
            }
        }
    }

    /**
     * One-time move of an already-downloaded app-private model into shared
     * Downloads storage. Never runs at startup: a 3.6 GB copy must stay an
     * explicit user action.
     */
    fun moveModelToSharedStorage() {
        if (_uiState.value.modelBusy) return
        _uiState.update { it.copy(modelBusy = true) }
        viewModelScope.launch {
            try {
                val storage = withContext(ioDispatcher) {
                    modelStorage.refresh()
                    val adopted = localModelManager.adoptLegacyModel(modelStorage.legacyPrivateDir)
                    localModelManager.refresh()
                    Triple(adopted, modelStorage.isShared, modelStorage.dir.path)
                }
                val status = storage.first
                _uiState.update {
                    it.copy(
                        modelStorageShared = storage.second,
                        modelStoragePath = storage.third,
                    )
                }
                publishNotice(
                    if (status == LocalModelStatus.Ready) {
                        "Model moved to shared Downloads storage."
                    } else {
                        "No app-private model was found to move."
                    },
                    isError = status != LocalModelStatus.Ready,
                )
                loadCounts()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not move the model.", isError = true)
            } finally {
                _uiState.update { it.copy(modelBusy = false) }
            }
        }
    }

    /**
     * Validates and persists remote parser settings. The API key draft is
     * written only when non-blank; blank means "keep the saved key".
     */
    fun saveRemoteSettings(
        baseUrl: String,
        modelId: String,
        mode: StructuredOutputMode,
        consent: Boolean,
        apiKeyDraft: String,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(remoteBusy = true) }
            try {
                if (persistRemoteSettings(baseUrl, modelId, mode, consent, apiKeyDraft) != null) {
                    publishNotice("Parser settings saved.")
                }
            } finally {
                _uiState.update { it.copy(remoteBusy = false) }
            }
        }
    }

    /** Saves first, then sends the synthetic connection test to the provider. */
    fun testRemoteConnection(
        baseUrl: String,
        modelId: String,
        mode: StructuredOutputMode,
        consent: Boolean,
        apiKeyDraft: String,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(remoteBusy = true, remoteTest = null) }
            try {
                val saved = persistRemoteSettings(baseUrl, modelId, mode, consent, apiKeyDraft)
                    ?: return@launch
                val result = try {
                    withContext(ioDispatcher) { remoteModelCatalog.testConnection(saved) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    RemoteConnectionTestResult.Failure(RemoteCallError.NetworkFailure)
                }
                _uiState.update { it.copy(remoteTest = result) }
                publishNotice(
                    message = SettingsText.remoteTestText(result),
                    isError = result is RemoteConnectionTestResult.Failure,
                )
            } finally {
                _uiState.update { it.copy(remoteBusy = false) }
            }
        }
    }

    /** Uses the saved base URL and saved API key, never unsaved field text. */
    fun fetchRemoteModels() {
        if (_uiState.value.modelsLoading) return
        _uiState.update { it.copy(modelsLoading = true, models = emptyList()) }
        viewModelScope.launch {
            try {
                val saved = withContext(ioDispatcher) { settingsRepository.settings.first() }
                val hasKey = withContext(ioDispatcher) {
                    !secretStore.remoteLlmApiKey().isNullOrBlank()
                }
                if (!hasKey) {
                    publishNotice(
                        "Save an API key before fetching models. A manual model ID works without fetching.",
                        isError = true,
                    )
                    return@launch
                }
                when (val result = withContext(ioDispatcher) {
                    remoteModelCatalog.listModels(saved)
                }) {
                    is RemoteModelsResult.Success -> {
                        val models = result.models.distinct()
                        _uiState.update { it.copy(models = models) }
                        publishNotice("Found ${models.size} model(s).")
                    }

                    is RemoteModelsResult.ManualModelRequired ->
                        publishNotice(
                            "This provider has no model list (HTTP ${result.statusCode}). " +
                                "Enter the model ID manually.",
                            isError = true,
                        )

                    is RemoteModelsResult.Failure ->
                        publishNotice(result.error.message, isError = true)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not fetch models.", isError = true)
            } finally {
                _uiState.update { it.copy(modelsLoading = false) }
            }
        }
    }

    fun clearRemoteApiKey() {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { secretStore.setRemoteLlmApiKey(null) }
                refreshSecretFlags()
                publishNotice("Saved API key cleared.")
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not clear the saved API key.", isError = true)
            }
        }
    }

    /**
     * Blank [baseUrl] disables sync. A non-blank URL must pass
     * [SyncEndpointParser]; the normalized base URL is persisted. The token
     * draft is written only when non-blank.
     */
    fun saveSyncSettings(baseUrl: String, tokenDraft: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(syncBusy = true) }
            try {
                val trimmed = baseUrl.trim()
                if (trimmed.isEmpty()) {
                    withContext(ioDispatcher) {
                        settingsRepository.setSyncBaseUrl("")
                        if (tokenDraft.isNotBlank()) secretStore.setSyncToken(tokenDraft.trim())
                    }
                    refreshSecretFlags()
                    _uiState.update { it.copy(syncSaveVersion = it.syncSaveVersion + 1) }
                    publishNotice("Sync disabled: no base URL saved.")
                    return@launch
                }

                when (val parsed = SyncEndpointParser.parse(trimmed, BuildConfig.DEBUG)) {
                    is SyncEndpointResult.Invalid ->
                        publishNotice(SettingsText.syncUrlError(parsed.error), isError = true)

                    is SyncEndpointResult.Valid -> {
                        withContext(ioDispatcher) {
                            settingsRepository.setSyncBaseUrl(parsed.endpoint.baseUrl)
                            if (tokenDraft.isNotBlank()) secretStore.setSyncToken(tokenDraft.trim())
                        }
                        refreshSecretFlags()
                        _uiState.update { it.copy(syncSaveVersion = it.syncSaveVersion + 1) }
                        publishNotice("Sync settings saved.")
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not save sync settings.", isError = true)
            } finally {
                _uiState.update { it.copy(syncBusy = false) }
            }
        }
    }

    fun clearSyncToken() {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { secretStore.setSyncToken(null) }
                refreshSecretFlags()
                publishNotice("Saved sync token cleared.")
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not clear the saved sync token.", isError = true)
            }
        }
    }

    /** Queues the unique one-time sync worker and refreshes aggregate counts. */
    fun syncNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(syncBusy = true) }
            try {
                withContext(ioDispatcher) { syncScheduler.scheduleNow() }
                publishNotice("Sync queued. Pending rows retry automatically until they are accepted.")
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                publishNotice("Could not queue a sync.", isError = true)
            } finally {
                _uiState.update { it.copy(syncBusy = false) }
                loadCounts()
            }
        }
    }

    /**
     * Runs one immediate sync pass and reports the terminal state. This uses the
     * existing outbox contract; an empty queue still proves the endpoint and
     * token are accepted.
     */
    fun testSyncConnection() {
        if (_uiState.value.syncTestRunning) return
        _uiState.update { it.copy(syncTestRunning = true, syncTestResult = null) }
        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) { syncEngine.syncOnce() }
                _uiState.update { it.copy(syncTestRunning = false, syncTestResult = result) }
                publishNotice(
                    message = SettingsText.syncTestText(result),
                    isError = result is SyncRunResult.AuthFailure ||
                        result is SyncRunResult.Transient ||
                        result is SyncRunResult.NotConfigured,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _uiState.update { it.copy(syncTestRunning = false) }
                publishNotice("Could not reach the sync server.", isError = true)
            } finally {
                loadCounts()
            }
        }
    }

    fun dismissNotice(id: Long) {
        _uiState.update { state ->
            if (state.notice?.id == id) state.copy(notice = null) else state
        }
    }

    private suspend fun persistRemoteSettings(
        baseUrl: String,
        modelId: String,
        mode: StructuredOutputMode,
        consent: Boolean,
        apiKeyDraft: String,
    ): ParserSettings? {
        val endpoint = when (
            val parsed = RemoteEndpointParser.parse(baseUrl, BuildConfig.DEBUG)
        ) {
            is RemoteEndpointResult.Invalid -> {
                publishNotice(SettingsText.remoteUrlError(parsed.error), isError = true)
                return null
            }

            is RemoteEndpointResult.Valid -> parsed.endpoint
        }

        val trimmedModelId = modelId.trim()
        return try {
            withContext(ioDispatcher) {
                if (apiKeyDraft.isNotBlank()) {
                    secretStore.setRemoteLlmApiKey(apiKeyDraft.trim())
                }
                settingsRepository.setRemoteBaseUrl(endpoint.baseUrl)
                settingsRepository.setRemoteModelId(trimmedModelId)
                settingsRepository.setStructuredOutputMode(mode)
                settingsRepository.setConsentHost(if (consent) endpoint.consentOrigin else null)
                settingsRepository.settings.first()
            }.also { saved ->
                val flags = withContext(ioDispatcher) { readSecretFlags() }
                _uiState.update {
                    it.copy(
                        settings = saved,
                        hasApiKey = flags.hasApiKey,
                        remoteSaveVersion = it.remoteSaveVersion + 1,
                    )
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            publishNotice("Could not save parser settings.", isError = true)
            null
        }
    }

    private suspend fun refreshEnvironment() {
        val granted = permissionChecker.isGranted()
        val readGranted = readPermissionChecker.isGranted()
        val flags = withContext(ioDispatcher) { readSecretFlags() }
        val capability = withContext(ioDispatcher) { deviceCapabilityGate.assess() }
        // A storage grant made in system settings only takes effect after the
        // location is re-resolved; the model manager follows it on refresh.
        val storage = withContext(ioDispatcher) {
            modelStorage.refresh()
            localModelManager.refresh()
            modelStorage.isShared to modelStorage.dir.path
        }
        _uiState.update {
            it.copy(
                smsPermissionGranted = granted,
                readSmsPermissionGranted = readGranted,
                hasApiKey = flags.hasApiKey,
                hasSyncToken = flags.hasSyncToken,
                deviceCapability = capability,
                modelStorageShared = storage.first,
                modelStoragePath = storage.second,
            )
        }
    }

    /** Covers granting READ_SMS from Android settings instead of the dialog. */
    private fun continuePendingReadImport() {
        if (startImportAfterPermission && _uiState.value.readSmsPermissionGranted) {
            startImportAfterPermission = false
            importInbox()
        }
    }

    private suspend fun refreshSecretFlags() {
        val flags = withContext(ioDispatcher) { readSecretFlags() }
        _uiState.update {
            it.copy(hasApiKey = flags.hasApiKey, hasSyncToken = flags.hasSyncToken)
        }
    }

    private fun readSecretFlags(): SecretFlags = SecretFlags(
        hasApiKey = !secretStore.remoteLlmApiKey().isNullOrBlank(),
        hasSyncToken = !secretStore.syncToken().isNullOrBlank(),
    )

    private suspend fun loadCounts() {
        _uiState.update { it.copy(countsLoading = true) }
        try {
            val counts = withContext(ioDispatcher) { statusStore.setupCounts() }
            _uiState.update { it.copy(counts = counts, countsLoading = false) }
        } catch (error: CancellationException) {
            _uiState.update { it.copy(countsLoading = false) }
            throw error
        } catch (_: Exception) {
            _uiState.update { it.copy(countsLoading = false) }
            publishNotice("Could not read local status counts.", isError = true)
        }
    }

    private fun publishNotice(message: String, isError: Boolean = false) {
        noticeSequence += 1
        _uiState.update {
            it.copy(notice = UiNotice(id = noticeSequence, message = message, isError = isError))
        }
    }

    private data class SecretFlags(
        val hasApiKey: Boolean,
        val hasSyncToken: Boolean,
    )
}
