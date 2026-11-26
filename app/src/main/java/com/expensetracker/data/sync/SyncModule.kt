package com.expensetracker.data.sync

import com.expensetracker.BuildConfig
import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.secret.SecretStore
import com.expensetracker.data.settings.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Sync wiring. The sync transport is a singleton with its own OkHttp client,
 * separate from the LLM clients, and it never receives the LLM API key.
 *
 * Cleartext HTTP is enabled only in debug builds and only for loopback hosts
 * (see [SyncEndpointParser]); release builds accept HTTPS only.
 */
@Module
@InstallIn(SingletonComponent::class)
object SyncModule {

    @Provides
    @Singleton
    fun provideSyncBatchClient(): SyncBatchClient = SyncBatchClient(
        httpClient = buildSyncHttpClient(),
        allowCleartextLoopback = BuildConfig.DEBUG,
    )

    @Provides
    @Singleton
    fun provideSyncEngine(
        store: SyncStore,
        settingsRepository: SettingsRepository,
        secretStore: SecretStore,
        sender: SyncBatchSender,
    ): SyncEngine = DefaultSyncEngine(
        store = store,
        settingsRepository = settingsRepository,
        secretStore = secretStore,
        sender = sender,
    )

    @Provides
    @Singleton
    fun provideDatabaseSyncStore(
        database: ExpensesDatabase,
        transactionDao: TransactionDao,
        outboxDao: OutboxDao,
        profileDao: ProfileDao,
        categoryDao: CategoryDao,
    ): DatabaseSyncStore = DatabaseSyncStore(
        database = database,
        transactionDao = transactionDao,
        outboxDao = outboxDao,
        profileDao = profileDao,
        categoryDao = categoryDao,
    )

    @Provides
    @Singleton
    fun provideSyncOutboxWriter(
        database: ExpensesDatabase,
        outboxDao: OutboxDao,
        transactionDao: TransactionDao,
    ): SyncOutboxWriter = DefaultSyncOutboxWriter(
        database = database,
        outboxDao = outboxDao,
        transactionDao = transactionDao,
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SyncBindingsModule {

    @Binds
    @Singleton
    abstract fun bindSyncStore(store: DatabaseSyncStore): SyncStore

    @Binds
    @Singleton
    abstract fun bindSyncBatchSender(client: SyncBatchClient): SyncBatchSender

    @Binds
    @Singleton
    abstract fun bindSyncScheduler(scheduler: WorkManagerSyncScheduler): SyncScheduler
}
