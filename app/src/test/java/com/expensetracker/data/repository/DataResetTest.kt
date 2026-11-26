package com.expensetracker.data.repository

import com.expensetracker.data.llm.local.LocalModelArtifact
import com.expensetracker.data.llm.local.LocalModelManager
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.local.rawSmsEntity
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testCashProfile
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.notifications.NotificationDedupeStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.notifications.DailyNotificationScheduler
import com.expensetracker.testing.FakeSecretStore
import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.io.File
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Real Room wipe/reseed behaviour with in-memory dependencies for the pieces
 * that would otherwise hit the network, files, or WorkManager.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataResetTest {

    private val database = seededInMemoryDatabase()
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var secretStore: FakeSecretStore
    private lateinit var modelManager: RecordingLocalModelManager
    private lateinit var dedupeStore: RecordingDedupeStore
    private lateinit var syncScheduler: RecordingSyncScheduler
    private lateinit var dailyScheduler: RecordingDailyScheduler

    @Before
    fun setUp() {
        settingsRepository = SettingsRepository(InMemoryPreferencesDataStore())
        secretStore = FakeSecretStore()
        modelManager = RecordingLocalModelManager()
        dedupeStore = RecordingDedupeStore()
        syncScheduler = RecordingSyncScheduler()
        dailyScheduler = RecordingDailyScheduler()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun reset() = DefaultDataReset(
        context = RuntimeEnvironment.getApplication(),
        database = database,
        settingsRepository = settingsRepository,
        secretStore = secretStore,
        localModelManager = modelManager,
        dedupeStore = dedupeStore,
        syncScheduler = syncScheduler,
        dailyNotificationScheduler = dailyScheduler,
    )

    @Test
    fun wipeRemovesUserRowsAndReseedsInstallDefaults() = runTest {
        database.rawSmsDao().insert(rawSmsEntity(fingerprint = "one"))
        database.transactionDao().insert(testTransaction())
        database.budgetDao().insert(
            com.expensetracker.data.local.BudgetEntity(
                id = "budget-1",
                categoryId = "category-dining",
                amountMinor = 100_00,
                currency = "EGP",
                periodType = com.expensetracker.domain.model.BudgetPeriodType.MONTHLY,
                intervalDays = null,
                startDate = java.time.LocalDate.of(2026, 11, 1),
                endDate = null,
                thresholdPercent = 80,
                createdAt = Instant.parse("2026-11-01T00:00:00Z"),
                updatedAt = Instant.parse("2026-11-01T00:00:00Z"),
            ),
        )
        // Fresh installs have no Cash wallet, so add one only for this fixture.
        val cash = testCashProfile()
        database.profileDao().insert(cash)
        database.profileSenderOverrideDao().insert(
            com.expensetracker.data.local.ProfileSenderOverrideEntity(
                profileId = cash.id,
                sender = "CASH-SENDER",
                normalizedSender = "CASH-SENDER",
            ),
        )
        database.merchantDao().insert(
            com.expensetracker.data.local.MerchantEntity(
                id = "merchant-reset",
                name = "Flash Technolog",
                normalizedName = "FLASH TECHNOLOG",
                alias = null,
                categoryId = "category-other",
                createdAt = Instant.parse("2026-11-01T00:00:00Z"),
                updatedAt = Instant.parse("2026-11-01T00:00:00Z"),
            ),
        )
        settingsRepository.setSyncBaseUrl("https://sync.example.test/v1")
        settingsRepository.setConfidenceThreshold(0.2)
        settingsRepository.setAutoCreateEnabled(false)
        secretStore.setRemoteLlmApiKey("key-value")
        secretStore.setSyncToken("token-value")

        val result = reset().resetAllData(Instant.parse("2026-11-25T10:00:00Z"))

        assertEquals(Instant.parse("2026-11-25T10:00:00Z"), result.completedAt)
        assertEquals(0, database.rawSmsDao().count())
        assertEquals(0, database.transactionDao().count())
        assertEquals(0, database.budgetDao().count())
        assertEquals(
            com.expensetracker.domain.model.Category.entries.size,
            database.categoryDao().count(),
        )
        assertEquals(2, database.bankDao().count())
        assertEquals("data reset restores Cash with zero wallets", 0, database.profileDao().count())
        assertTrue(database.profileDao().listActive().isEmpty())
        assertEquals(0, database.profileSenderOverrideDao().count())
        assertEquals(0, database.merchantDao().count())
        assertEquals(3, database.profileGroupDao().count())
        assertNotNull(
            database.profileGroupDao()
                .findActive(com.expensetracker.data.local.SeedData.CASH_PROFILE_GROUP_ID),
        )

        val settings = settingsRepository.settings.first()
        assertEquals(ParserSettings.DEFAULT, settings)
        assertNull(secretStore.remoteLlmApiKey())
        assertNull(secretStore.syncToken())
        // The database passphrase must survive; otherwise the file is unusable.
        assertEquals(32, secretStore.databasePassphrase().size)

        assertTrue(modelManager.deleted)
        assertTrue(dedupeStore.cleared)
        assertTrue(syncScheduler.cancelled)
        assertTrue(syncScheduler.periodicEnsured)
        assertTrue(dailyScheduler.cancelled)
        assertTrue(dailyScheduler.ensuredEnabled)
    }

    @Test
    fun wipeKeepsSchemaUsableAfterReseed() = runTest {
        reset().resetAllData(Instant.parse("2026-11-25T10:00:00Z"))

        database.rawSmsDao().insert(rawSmsEntity(fingerprint = "after-reset"))
        database.transactionDao().insert(testTransaction())

        assertEquals(1, database.rawSmsDao().count())
        assertEquals(1, database.transactionDao().count())
        assertFalse(database.categoryDao().listActive().isEmpty())
    }
}

private class RecordingLocalModelManager : LocalModelManager {
    var deleted: Boolean = false

    override val artifact: LocalModelArtifact = com.expensetracker.data.llm.local.LocalModelArtifacts.DEFAULT
    override val status: MutableStateFlow<LocalModelStatus> =
        MutableStateFlow(LocalModelStatus.NotDownloaded)

    override fun modelFileIfReady(): File? = null

    override suspend fun download(): LocalModelStatus = LocalModelStatus.NotDownloaded

    override suspend fun delete() {
        deleted = true
    }

    override fun refresh() = Unit
}

private class RecordingDedupeStore : NotificationDedupeStore {
    var cleared: Boolean = false

    override suspend fun isFired(identity: String): Boolean = false

    override suspend fun tryMarkFired(identity: String): Boolean = true

    override suspend fun clear() {
        cleared = true
    }
}

private class RecordingSyncScheduler : SyncScheduler {
    var cancelled: Boolean = false
    var periodicEnsured: Boolean = false

    override suspend fun scheduleNow() = Unit

    override fun ensurePeriodic() {
        periodicEnsured = true
    }

    override fun cancelAll() {
        cancelled = true
    }
}

private class RecordingDailyScheduler : DailyNotificationScheduler {
    var cancelled: Boolean = false
    var ensuredEnabled: Boolean = false

    override fun ensureScheduled(enabled: Boolean) {
        ensuredEnabled = enabled
    }

    override fun cancel() {
        cancelled = true
    }

    override fun runNow() = Unit
}
