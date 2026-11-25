package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.local.TransactionDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object RepositoryModule {

    @Provides
    @Singleton
    fun provideTransactionRepository(
        database: ExpensesDatabase,
        rawSmsDao: RawSmsDao,
        transactionDao: TransactionDao,
        outboxDao: OutboxDao,
    ): TransactionRepository = TransactionRepository(
        database = database,
        rawSmsDao = rawSmsDao,
        transactionDao = transactionDao,
        outboxDao = outboxDao,
    )
}
