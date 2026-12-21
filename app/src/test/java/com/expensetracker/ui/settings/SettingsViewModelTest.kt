package com.expensetracker.ui.settings

import com.expensetracker.data.llm.local.DeviceCapabilityAssessment
import com.expensetracker.data.llm.local.DeviceCapabilityGate
import com.expensetracker.data.llm.local.DeviceCapabilityRules
import com.expensetracker.data.llm.local.LocalModelArtifact
import com.expensetracker.data.llm.local.LocalModelArtifacts
import com.expensetracker.data.llm.local.LocalModelManager
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.llm.local.ModelStorageLocation
import com.expensetracker.data.llm.remote.OpenAiCompatibleClient
import com.expensetracker.data.llm.remote.RemoteCallError
import com.expensetracker.data.llm.remote.RemoteConnectionTestResult
import com.expensetracker.data.llm.remote.RemoteModelCatalog
import com.expensetracker.data.repository.SetupCounts
import com.expensetracker.data.repository.SetupStatusStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncEngine
import com.expensetracker.data.sync.SyncRunResult
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.ingest.InboxImportResult
import com.expensetracker.ingest.SmsInboxImporter
import com.expensetracker.testing.FakeSecretStore
import com.expensetracker.testing.InMemoryPreferencesDataStore
import com.expensetracker.testing.MainDispatcherRule
import com.expensetracker.ui.permissions.ReadSmsPermissionChecker
import java.io.File
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var secretStore: FakeSecretStore
    private lateinit var modelManager: FakeLocalModelManager
    private lateinit var modelStorage: FakeModelStorageLocation
    private lateinit var capabilityGate: FakeDeviceCapabilityGate
    private lateinit var statusStore: FakeSetupStatusStore
    private lateinit var syncScheduler: FakeSyncScheduler
    private lateinit var syncEngine: FakeSyncEngine
    private lateinit var permissionChecker: FakeSmsPermissionChecker
    private lateinit var readPermissionChecker: FakeReadSmsPermissionChecker
    private lateinit var inboxImporter: FakeSmsInboxImporter
    private lateinit var remoteCatalog: RemoteModelCatalog

    @Before
    fun setUp() {
        settingsRepository = SettingsRepository(InMemoryPreferencesDataStore())
        secretStore = FakeSecretStore()
        modelManager = FakeLocalModelManager()
        modelStorage = FakeModelStorageLocation()
        capabilityGate = FakeDeviceCapabilityGate()
        statusStore = FakeSetupStatusStore()
        syncScheduler = FakeSyncScheduler()
        syncEngine = FakeSyncEngine()
        permissionChecker = FakeSmsPermissionChecker()
        readPermissionChecker = FakeReadSmsPermissionChecker()
        inboxImporter = FakeSmsInboxImporter()
        remoteCatalog = RemoteModelCatalog(
            client = OpenAiCompatibleClient(
                httpClient = OkHttpClient(),
                retryDelay = {},
            ),
            secretStore = secretStore,
        )
    }

    private fun createViewModel(): SettingsViewModel = SettingsViewModel(
        settingsRepository = settingsRepository,
        secretStore = secretStore,
        localModelManager = modelManager,
        modelStorage = modelStorage,
        deviceCapabilityGate = capabilityGate,
        remoteModelCatalog = remoteCatalog,
        statusStore = statusStore,
        syncScheduler = syncScheduler,
        syncEngine = syncEngine,
        permissionChecker = permissionChecker,
        inboxImporter = inboxImporter,
        readPermissionChecker = readPermissionChecker,
        ioDispatcher = mainDispatcherRule.testDispatcher,
    )

    private fun TestScope.loadedViewModel(): SettingsViewModel {
        val viewModel = createViewModel()
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun initialRefreshLoadsPermissionSecretsCapabilityAndCounts() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            permissionChecker.granted = true
            secretStore.setRemoteLlmApiKey("key")
            secretStore.setSyncToken("token")
            statusStore.counts = SetupCounts(
                transactions = 3,
                rawSms = 4,
                pending = 1,
                synced = 2,
                blocked = 0,
            )

            val state = loadedViewModel().uiState.value

            assertTrue(state.smsPermissionGranted)
            assertTrue(state.hasApiKey)
            assertTrue(state.hasSyncToken)
            assertEquals(statusStore.counts, state.counts)
            assertNotNull(state.deviceCapability)
            assertEquals(1, modelManager.refreshCalls)
        }

    @Test
    fun observedCountsUpdateWithoutManualRefresh() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            assertEquals(SetupCounts(), viewModel.uiState.value.counts)

            statusStore.counts = SetupCounts(
                transactions = 5,
                rawSms = 5,
                pending = 1,
                synced = 4,
                blocked = 0,
            )
            advanceUntilIdle()

            assertEquals(statusStore.counts, viewModel.uiState.value.counts)
        }

    @Test
    fun parserModeSelectionIsPersisted() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.selectParserType(ParserType.REMOTE)
            advanceUntilIdle()

            assertEquals(ParserType.REMOTE, settingsRepository.settings.first().parserType)
            assertEquals(ParserType.REMOTE, viewModel.uiState.value.settings.parserType)
        }

    @Test
    fun saveRemoteSettingsNormalizesUrlConsentAndSecret() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.saveRemoteSettings(
                baseUrl = "  https://api.example.test/v1/  ",
                modelId = "  gpt-test  ",
                mode = StructuredOutputMode.JSON_SCHEMA,
                consent = true,
                apiKeyDraft = "  secret-key  ",
            )
            advanceUntilIdle()

            val saved = settingsRepository.settings.first()
            assertEquals("https://api.example.test/v1", saved.remoteBaseUrl)
            assertEquals("gpt-test", saved.remoteModelId)
            assertEquals(StructuredOutputMode.JSON_SCHEMA, saved.structuredOutputMode)
            assertEquals("https://api.example.test", saved.consentHost)
            assertEquals("secret-key", secretStore.remoteLlmApiKey())

            val state = viewModel.uiState.value
            assertTrue(state.hasApiKey)
            assertEquals(1L, state.remoteSaveVersion)
            assertEquals("Parser settings saved.", state.notice?.message)
            assertEquals(false, state.notice?.isError)
        }

    @Test
    fun saveRemoteSettingsRejectsInvalidUrlWithoutWritingAnything() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.saveRemoteSettings(
                baseUrl = "http://api.example.test/v1",
                modelId = "gpt-test",
                mode = StructuredOutputMode.AUTO,
                consent = true,
                apiKeyDraft = "secret-key",
            )
            advanceUntilIdle()

            assertEquals(ParserSettings.DEFAULT, settingsRepository.settings.first())
            assertNull(secretStore.remoteLlmApiKey())
            val notice = viewModel.uiState.value.notice
            assertNotNull(notice)
            assertTrue(notice!!.isError)
        }

    @Test
    fun savingWithoutConsentClearsPreviouslyStoredConsent() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            settingsRepository.setConsentHost("https://api.openai.com")
            val viewModel = loadedViewModel()

            viewModel.saveRemoteSettings(
                baseUrl = "https://api.openai.com/v1",
                modelId = "gpt-test",
                mode = StructuredOutputMode.AUTO,
                consent = false,
                apiKeyDraft = "",
            )
            advanceUntilIdle()

            assertNull(settingsRepository.settings.first().consentHost)
        }

    @Test
    fun testConnectionSavesSettingsBeforeProducingATypedFailure() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.testRemoteConnection(
                baseUrl = "https://api.example.test/v1",
                modelId = "model-x",
                mode = StructuredOutputMode.JSON_OBJECT,
                consent = false,
                apiKeyDraft = "",
            )
            advanceUntilIdle()

            val saved = settingsRepository.settings.first()
            assertEquals("https://api.example.test/v1", saved.remoteBaseUrl)
            assertEquals("model-x", saved.remoteModelId)
            assertEquals(StructuredOutputMode.JSON_OBJECT, saved.structuredOutputMode)

            val result = viewModel.uiState.value.remoteTest
            assertTrue(result is RemoteConnectionTestResult.Failure)
            assertEquals(
                RemoteCallError.MissingApiKey,
                (result as RemoteConnectionTestResult.Failure).error,
            )
            assertTrue(viewModel.uiState.value.notice?.isError == true)
        }

    @Test
    fun fetchModelsWithoutASavedKeyShowsAnErrorAndDoesNotCallTheNetwork() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.fetchRemoteModels()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertTrue(state.models.isEmpty())
            assertFalse(state.modelsLoading)
            assertTrue(state.notice?.isError == true)
        }

    @Test
    fun clearRemoteApiKeyRemovesTheSecret() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            secretStore.setRemoteLlmApiKey("key")
            val viewModel = loadedViewModel()

            viewModel.clearRemoteApiKey()
            advanceUntilIdle()

            assertNull(secretStore.remoteLlmApiKey())
            assertFalse(viewModel.uiState.value.hasApiKey)
            assertEquals("Saved API key cleared.", viewModel.uiState.value.notice?.message)
        }

    @Test
    fun saveSyncSettingsNormalizesUrlAndStoresTrimmedToken() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.saveSyncSettings(
                baseUrl = "  http://127.0.0.1:8080/v1/  ",
                tokenDraft = "  dev-token  ",
            )
            advanceUntilIdle()

            val saved = settingsRepository.settings.first()
            assertEquals("http://127.0.0.1:8080/v1", saved.syncBaseUrl)
            assertEquals("dev-token", secretStore.syncToken())
            val state = viewModel.uiState.value
            assertTrue(state.hasSyncToken)
            assertEquals(1L, state.syncSaveVersion)
            assertEquals("Sync settings saved.", state.notice?.message)
        }

    @Test
    fun saveSyncSettingsRejectsInvalidUrlWithoutWritingTheToken() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.saveSyncSettings(
                baseUrl = "http://sync.example.test/v1",
                tokenDraft = "dev-token",
            )
            advanceUntilIdle()

            assertEquals("", settingsRepository.settings.first().syncBaseUrl)
            assertNull(secretStore.syncToken())
            assertTrue(viewModel.uiState.value.notice?.isError == true)
        }

    @Test
    fun blankSyncUrlDisablesSyncButKeepsAnExistingToken() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            settingsRepository.setSyncBaseUrl("https://sync.example.test/v1")
            secretStore.setSyncToken("token")
            val viewModel = loadedViewModel()

            viewModel.saveSyncSettings(baseUrl = "   ", tokenDraft = "")
            advanceUntilIdle()

            assertEquals("", settingsRepository.settings.first().syncBaseUrl)
            assertEquals("token", secretStore.syncToken())
            assertEquals("Sync disabled: no base URL saved.", viewModel.uiState.value.notice?.message)
        }

    @Test
    fun clearSyncTokenRemovesTheSecret() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            secretStore.setSyncToken("token")
            val viewModel = loadedViewModel()

            viewModel.clearSyncToken()
            advanceUntilIdle()

            assertNull(secretStore.syncToken())
            assertFalse(viewModel.uiState.value.hasSyncToken)
        }

    @Test
    fun syncNowQueuesWorkAndRefreshesCounts() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            statusStore.counts = SetupCounts(transactions = 7, pending = 2)

            viewModel.syncNow()
            advanceUntilIdle()

            assertEquals(1, syncScheduler.scheduleNowCalls)
            assertEquals(7, viewModel.uiState.value.counts.transactions)
            assertEquals(2, viewModel.uiState.value.counts.pending)
            assertTrue(viewModel.uiState.value.notice?.message?.startsWith("Sync queued") == true)
        }

    @Test
    fun downloadAndDeleteModelTrackManagerState() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            modelManager.nextDownloadStatus = LocalModelStatus.Ready
            val viewModel = loadedViewModel()

            viewModel.downloadModel()
            advanceUntilIdle()

            assertEquals(1, modelManager.downloadCalls)
            assertEquals(LocalModelStatus.Ready, viewModel.uiState.value.modelStatus)
            assertFalse(viewModel.uiState.value.modelBusy)

            viewModel.deleteModel()
            advanceUntilIdle()

            assertEquals(1, modelManager.deleteCalls)
            assertEquals(LocalModelStatus.NotDownloaded, viewModel.uiState.value.modelStatus)
        }

    @Test
    fun modelStorageStateAndExplicitMoveAreTracked() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            assertFalse(viewModel.uiState.value.modelStorageShared)

            modelStorage.grantShared()
            viewModel.onResume()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.modelStorageShared)

            modelManager.nextDownloadStatus = LocalModelStatus.Ready
            viewModel.moveModelToSharedStorage()
            advanceUntilIdle()

            assertEquals(1, modelManager.adoptCalls)
            assertEquals(LocalModelStatus.Ready, viewModel.uiState.value.modelStatus)
            assertTrue(viewModel.uiState.value.notice?.message?.startsWith("Model moved") == true)
        }

    @Test
    fun permissionResultUpdatesStateAndNotice() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.onSmsPermissionResult(granted = false)
            var state = viewModel.uiState.value
            assertFalse(state.smsPermissionGranted)
            assertTrue(state.smsPermissionRequested)
            assertTrue(state.notice?.isError == true)

            viewModel.onSmsPermissionResult(granted = true)
            state = viewModel.uiState.value
            assertTrue(state.smsPermissionGranted)
            assertEquals(false, state.notice?.isError)
        }

    @Test
    fun readPermissionGrantStartsTheImportAndPublishesTheSummary() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            inboxImporter.result = InboxImportResult(scanned = 4, queued = 3, alreadyProcessed = 1)
            val viewModel = loadedViewModel()

            viewModel.onReadPermissionRequested()
            readPermissionChecker.granted = true
            viewModel.onReadPermissionResult(granted = true)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(1, inboxImporter.importCalls)
            assertTrue(state.readSmsPermissionGranted)
            assertEquals(inboxImporter.result, state.importResult)
            assertFalse(state.importing)
            assertTrue(state.notice?.message?.contains("Scanned 4") == true)
        }

    @Test
    fun grantingReadPermissionFromSystemSettingsOnResumeStartsThePendingImport() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            viewModel.onReadPermissionRequested()

            readPermissionChecker.granted = true
            viewModel.onResume()
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.readSmsPermissionGranted)
            assertEquals(1, inboxImporter.importCalls)
        }

    @Test
    fun deniedReadPermissionPublishesAnErrorAndNeverImports() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.onReadPermissionRequested()
            viewModel.onReadPermissionResult(granted = false)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(0, inboxImporter.importCalls)
            assertFalse(state.readSmsPermissionGranted)
            assertTrue(state.notice?.isError == true)
        }

    @Test
    fun importFailureClearsProgressAndPublishesAnError() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            readPermissionChecker.granted = true
            inboxImporter.failure = IllegalStateException("synthetic failure")

            viewModel.importInbox()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(1, inboxImporter.importCalls)
            assertFalse(state.importing)
            assertTrue(state.notice?.isError == true)
        }

    @Test
    fun countsFailureIsReportedWithoutCrashing() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            statusStore.error = IOException("database unavailable")

            val viewModel = loadedViewModel()
            val state = viewModel.uiState.value

            assertFalse(state.countsLoading)
            assertTrue(state.notice?.isError == true)
        }

    @Test
    fun dismissNoticeOnlyClearsTheMatchingNotice() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            viewModel.onSmsPermissionResult(granted = true)
            val notice = requireNotNull(viewModel.uiState.value.notice)

            viewModel.dismissNotice(notice.id + 1)
            assertNotNull(viewModel.uiState.value.notice)

            viewModel.dismissNotice(notice.id)
            assertNull(viewModel.uiState.value.notice)
        }

    @Test
    fun selectedImportRangeBoundsTheImportAndNoSecretEntersState() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            viewModel.clock = java.time.Clock.fixed(
                java.time.Instant.parse("2026-11-25T10:00:00Z"),
                java.time.ZoneOffset.UTC,
            )

            viewModel.firstDayOfWeek = java.time.DayOfWeek.MONDAY
            viewModel.selectImportRange(com.expensetracker.ingest.SmsImportRange.THIS_WEEK)
            viewModel.importInbox()
            advanceUntilIdle()

            assertEquals(
                java.time.Instant.parse("2026-11-22T22:00:00Z"),
                inboxImporter.lastFrom,
            )
            assertEquals(1, inboxImporter.importCalls)

            secretStore.setRemoteLlmApiKey("super-secret-key")
            secretStore.setSyncToken("super-secret-token")
            viewModel.onResume()
            advanceUntilIdle()
            val rendered = viewModel.uiState.value.toString()
            assertFalse(rendered.contains("super-secret-key"))
            assertFalse(rendered.contains("super-secret-token"))
        }

    @Test
    fun customRangePassesTheChosenClosedRange() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            viewModel.clock = java.time.Clock.fixed(
                java.time.Instant.parse("2026-11-25T10:00:00Z"),
                java.time.ZoneOffset.UTC,
            )

            viewModel.setCustomImportRange(
                java.time.LocalDate.of(2026, 9, 1),
                java.time.LocalDate.of(2026, 9, 3),
            )
            assertEquals(
                com.expensetracker.ingest.SmsImportRange.CUSTOM,
                viewModel.uiState.value.importRange,
            )
            viewModel.importInbox()
            advanceUntilIdle()

            // Egypt summer time is UTC+3, so 00:00 Cairo is 21:00Z the day before.
            assertEquals(
                java.time.Instant.parse("2026-08-31T21:00:00Z"),
                inboxImporter.lastFrom,
            )
            // The end date is inclusive: the bound is midnight after 3 September.
            assertEquals(
                java.time.Instant.parse("2026-09-03T21:00:00Z"),
                inboxImporter.lastToExclusive,
            )
            assertEquals(1, inboxImporter.importCalls)
        }

    @Test
    fun customRangeWithReversedBoundsNeverImports() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.setCustomImportRange(
                java.time.LocalDate.of(2026, 9, 5),
                java.time.LocalDate.of(2026, 9, 1),
            )
            viewModel.importInbox()
            advanceUntilIdle()

            assertEquals(0, inboxImporter.importCalls)
            assertTrue(viewModel.uiState.value.notice?.isError == true)
        }

    @Test
    fun customRangeWithoutADateNeverImportsEverything() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.selectImportRange(com.expensetracker.ingest.SmsImportRange.CUSTOM)
            viewModel.importInbox()
            advanceUntilIdle()

            assertEquals(0, inboxImporter.importCalls)
            assertNull(inboxImporter.lastFrom)
            val notice = viewModel.uiState.value.notice
            assertTrue(notice?.isError == true)
            assertEquals(SettingsText.CUSTOM_DATE_MISSING, notice?.message)
        }

    @Test
    fun confidenceAndAutoCreatePreferencesArePersisted() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.setConfidenceThreshold(1.4)
            viewModel.setAutoCreateEnabled(false)
            advanceUntilIdle()

            val saved = settingsRepository.settings.first()
            assertEquals(1.0, saved.confidenceThreshold, 0.0)
            assertEquals(false, saved.autoCreateEnabled)
        }

    @Test
    fun testSyncConnectionRunsOnePassAndReportsTheResult() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            syncEngine.result = com.expensetracker.data.sync.SyncRunResult.AuthFailure

            viewModel.testSyncConnection()
            advanceUntilIdle()

            assertEquals(1, syncEngine.calls)
            assertEquals(
                com.expensetracker.data.sync.SyncRunResult.AuthFailure,
                viewModel.uiState.value.syncTestResult,
            )
            assertFalse(viewModel.uiState.value.syncTestRunning)
            assertTrue(viewModel.uiState.value.notice?.isError == true)
        }
}

private class FakeLocalModelManager : LocalModelManager {
    override val artifact: LocalModelArtifact = LocalModelArtifacts.DEFAULT
    private val statusState = MutableStateFlow<LocalModelStatus>(LocalModelStatus.NotDownloaded)
    override val status: StateFlow<LocalModelStatus> = statusState.asStateFlow()

    var downloadCalls: Int = 0
    var deleteCalls: Int = 0
    var adoptCalls: Int = 0
    var refreshCalls: Int = 0
    var nextDownloadStatus: LocalModelStatus = LocalModelStatus.Ready

    override fun modelFileIfReady(): File? = null

    override suspend fun download(): LocalModelStatus {
        downloadCalls += 1
        statusState.value = nextDownloadStatus
        return nextDownloadStatus
    }

    override suspend fun delete() {
        deleteCalls += 1
        statusState.value = LocalModelStatus.NotDownloaded
    }

    override suspend fun adoptLegacyModel(legacyDir: File): LocalModelStatus {
        adoptCalls += 1
        statusState.value = nextDownloadStatus
        return nextDownloadStatus
    }

    override fun refresh() {
        refreshCalls += 1
    }
}

private class FakeModelStorageLocation(
    private var shared: Boolean = false,
) : ModelStorageLocation {
    override val legacyPrivateDir: File = File("private", "models")
    override val dir: File = if (shared) File("shared", "models") else legacyPrivateDir
    override val isShared: Boolean get() = shared

    var refreshes: Int = 0

    fun grantShared() {
        shared = true
    }

    override fun refresh() {
        refreshes += 1
    }
}

private class FakeDeviceCapabilityGate :
    DeviceCapabilityGate {
    override fun assess(): DeviceCapabilityAssessment = DeviceCapabilityRules.assess(
        is64Bit = true,
        totalRamBytes = 8L * 1024L * 1024L * 1024L,
        isLowRamDevice = false,
    )
}

private class FakeSetupStatusStore : SetupStatusStore {
    private val countsFlow = MutableStateFlow(SetupCounts())

    var counts: SetupCounts
        get() = countsFlow.value
        set(value) {
            countsFlow.value = value
        }
    var error: Exception? = null
    var reads: Int = 0

    override suspend fun setupCounts(): SetupCounts {
        reads += 1
        error?.let { throw it }
        return counts
    }

    override fun observeCounts(): Flow<SetupCounts> = countsFlow
}

private class FakeSyncScheduler : SyncScheduler {
    var scheduleNowCalls: Int = 0

    override suspend fun scheduleNow() {
        scheduleNowCalls += 1
    }

    override fun ensurePeriodic() = Unit
}

private class FakeSmsPermissionChecker(
    var granted: Boolean = false,
) : SmsPermissionChecker {
    override fun isGranted(): Boolean = granted
}

private class FakeReadSmsPermissionChecker(
    var granted: Boolean = false,
) : ReadSmsPermissionChecker {
    override fun isGranted(): Boolean = granted
}

private class FakeSmsInboxImporter : SmsInboxImporter {
    var result: InboxImportResult = InboxImportResult()
    var failure: Exception? = null
    var importCalls: Int = 0
    var lastFrom: java.time.Instant? = null
    var lastToExclusive: java.time.Instant? = null

    override suspend fun import(
        limit: Int,
        from: java.time.Instant?,
        toExclusive: java.time.Instant?,
    ): InboxImportResult {
        importCalls += 1
        lastFrom = from
        lastToExclusive = toExclusive
        failure?.let { throw it }
        return result
    }
}

private class FakeSyncEngine : SyncEngine {
    var result: SyncRunResult = SyncRunResult.Completed
    var calls: Int = 0

    override suspend fun syncOnce(): SyncRunResult {
        calls += 1
        return result
    }
}
