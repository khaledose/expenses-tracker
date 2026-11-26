package com.expensetracker.notifications

import com.expensetracker.data.notifications.DataStoreNotificationDedupeStore
import com.expensetracker.data.notifications.NotificationDedupeStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/**
 * Hilt wiring for notifications. Feature tasks extend the daily pass by binding
 * their own `DailyNotificationEvaluator` with `@IntoSet`; they do not edit this
 * module.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class NotificationBindingsModule {

    @Binds
    @Singleton
    abstract fun bindNotifier(notifier: AndroidNotifier): Notifier

    @Binds
    @Singleton
    abstract fun bindNewCardNotifier(coordinator: NotificationCoordinator): NewCardNotifier

    @Binds
    @Singleton
    abstract fun bindNotificationPermissionChecker(
        checker: AndroidNotificationPermissionChecker,
    ): NotificationPermissionChecker

    @Binds
    @Singleton
    abstract fun bindNotificationDedupeStore(
        store: DataStoreNotificationDedupeStore,
    ): NotificationDedupeStore

    @Binds
    @Singleton
    abstract fun bindDailyNotificationScheduler(
        scheduler: WorkManagerDailyNotificationScheduler,
    ): DailyNotificationScheduler

    @Binds
    @IntoSet
    abstract fun bindNoOpDailyNotificationEvaluator(
        evaluator: NoOpDailyNotificationEvaluator,
    ): DailyNotificationEvaluator
}

@Module
@InstallIn(SingletonComponent::class)
object NotificationProvidersModule {

    @Provides
    @Singleton
    fun provideNotificationDateProvider(): NotificationDateProvider =
        SystemNotificationDateProvider
}
