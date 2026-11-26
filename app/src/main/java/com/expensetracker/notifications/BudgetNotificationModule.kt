package com.expensetracker.notifications

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/**
 * T13 contributes its budget pass to the T08 daily evaluator multibinding.
 * T08's own module is untouched; the no-op default remains harmless alongside.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class BudgetNotificationModule {

    @Binds
    @IntoSet
    abstract fun bindDailyBudgetNotificationEvaluator(
        evaluator: DailyBudgetNotificationEvaluator,
    ): DailyNotificationEvaluator
}
