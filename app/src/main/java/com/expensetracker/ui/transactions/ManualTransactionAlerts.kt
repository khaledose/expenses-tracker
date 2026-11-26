package com.expensetracker.ui.transactions

import com.expensetracker.domain.model.Transaction
import com.expensetracker.notifications.BudgetAlertEvaluator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Post-save notification hook for manually created rows.
 *
 * The T13 evaluator owns threshold math, dedupe, permission, and copy. Manual
 * entry only asks it to look at the row that was just committed, so a debit in
 * a budgeted category can alert immediately instead of waiting for the daily
 * pass. The transaction is already durable when this runs; the editor treats
 * any failure as best-effort and never rolls the save back.
 */
fun interface ManualTransactionAlertHook {
    suspend fun onTransactionCreated(transaction: Transaction)
}

@Singleton
class BudgetAlertTransactionHook @Inject constructor(
    private val evaluator: BudgetAlertEvaluator,
) : ManualTransactionAlertHook {

    override suspend fun onTransactionCreated(transaction: Transaction) {
        evaluator.evaluateTransaction(transaction)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object ManualTransactionAlertModule {

    @Provides
    @Singleton
    fun provideManualTransactionAlertHook(
        evaluator: BudgetAlertEvaluator,
    ): ManualTransactionAlertHook = BudgetAlertTransactionHook(evaluator)
}
