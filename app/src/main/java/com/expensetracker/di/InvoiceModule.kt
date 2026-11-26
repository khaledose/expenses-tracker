package com.expensetracker.di

import com.expensetracker.data.repository.InvoiceRepository
import com.expensetracker.data.repository.RoomInvoiceRepository
import com.expensetracker.domain.billing.BillingClock
import com.expensetracker.domain.billing.SystemBillingClock
import com.expensetracker.notifications.DailyInvoiceReminderEvaluator
import com.expensetracker.notifications.DailyNotificationEvaluator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/**
 * T14 wiring. The invoice read seam, the bank-local clock, and the daily
 * reminder evaluator are all additive bindings; T08's notification module and
 * T11's feed stores are untouched.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class InvoiceBindingsModule {

    @Binds
    @Singleton
    abstract fun bindInvoiceRepository(repository: RoomInvoiceRepository): InvoiceRepository

    @Binds
    @Singleton
    abstract fun bindBillingClock(clock: SystemBillingClock): BillingClock

    @Binds
    @IntoSet
    abstract fun bindDailyInvoiceReminderEvaluator(
        evaluator: DailyInvoiceReminderEvaluator,
    ): DailyNotificationEvaluator
}
