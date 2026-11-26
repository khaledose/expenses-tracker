package com.expensetracker.di

import com.expensetracker.domain.events.ProfileEventSink
import com.expensetracker.notifications.NotificationProfileEventSink
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Ingestion emits new-card events through [ProfileEventSink]. The production
 * binding posts the "New card detected" notification through T08's coordinator;
 * tests can still provide a fake sink.
 */
@Module
@InstallIn(SingletonComponent::class)
object ProfileEventModule {

    @Provides
    @Singleton
    fun provideProfileEventSink(sink: NotificationProfileEventSink): ProfileEventSink = sink
}
