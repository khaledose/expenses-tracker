package com.expensetracker.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        RawSmsEntity::class,
        TransactionEntity::class,
        OutboxEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class ExpensesDatabase : RoomDatabase() {

    abstract fun rawSmsDao(): RawSmsDao

    abstract fun transactionDao(): TransactionDao

    abstract fun outboxDao(): OutboxDao

    companion object {
        const val DATABASE_NAME: String = "expenses.db"
    }
}
