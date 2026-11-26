package com.expensetracker.ingest

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Phase 4 wiring. Phase 5 moved the `SyncScheduler` binding to
 * `SyncBindingsModule`, which binds the WorkManager-backed implementation.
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
    abstract fun bindSmsInboxReader(reader: AndroidSmsInboxReader): SmsInboxReader

    @Binds
    @Singleton
    abstract fun bindSmsSenderDirectory(
        directory: AndroidSmsSenderDirectory,
    ): SmsSenderDirectory

    @Binds
    @Singleton
    abstract fun bindSmsInboxImporter(importer: DefaultSmsInboxImporter): SmsInboxImporter

    @Binds
    @Singleton
    abstract fun bindReviewEventSink(sink: NotificationReviewEventSink): ReviewEventSink
}
