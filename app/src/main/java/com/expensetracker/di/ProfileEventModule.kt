package com.expensetracker.di

import com.expensetracker.domain.events.NoOpProfileEventSink
import com.expensetracker.domain.events.ProfileEventSink
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Ingestion emits new-card events through [ProfileEventSink]. T08 replaces this
 * no-op provider with the notification-backed implementation.
 */
@Module
@InstallIn(SingletonComponent::class)
object ProfileEventModule {

    @Provides
    @Singleton
    fun provideProfileEventSink(): ProfileEventSink = NoOpProfileEventSink
}
