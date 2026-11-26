package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.local.TransactionDao
import dagger.Binds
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

/**
 * The setup screen only needs aggregate counts. Binding the narrow interface
 * keeps its ViewModel free of Room and lets unit tests provide a fake.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class SetupStatusBindingsModule {

    @Binds
    @Singleton
    abstract fun bindSetupStatusStore(repository: TransactionRepository): SetupStatusStore

    @Binds
    @Singleton
    abstract fun bindTransactionFeedStore(repository: TransactionRepository): TransactionFeedStore

    @Binds
    @Singleton
    abstract fun bindTransactionEditor(repository: TransactionRepository): TransactionEditor
}
