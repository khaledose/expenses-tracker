package com.expensetracker.ingest

import com.expensetracker.data.sync.NoOpSyncScheduler
import com.expensetracker.data.sync.SyncScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Phase 4 wiring. `SyncScheduler` is bound to the deliberate no-op; Phase 5
 * replaces only that binding.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class SmsModule {

    @Binds
    @Singleton
    abstract fun bindSmsProcessor(processor: DefaultSmsProcessor): SmsProcessor

    @Binds
    @Singleton
    abstract fun bindLlmParserProvider(provider: RouterLlmParserProvider): LlmParserProvider

    @Binds
    @Singleton
    abstract fun bindSmsWorkScheduler(scheduler: WorkManagerSmsWorkScheduler): SmsWorkScheduler

    @Binds
    @Singleton
    abstract fun bindSyncScheduler(scheduler: NoOpSyncScheduler): SyncScheduler
}
