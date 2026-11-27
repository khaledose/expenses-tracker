package com.expensetracker.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        RawSmsEntity::class,
        TransactionEntity::class,
        OutboxEntity::class,
        BankEntity::class,
        BankSenderEntity::class,
        ProfileEntity::class,
        CategoryEntity::class,
        ReviewItemEntity::class,
        RejectedMessageEntity::class,
        BudgetEntity::class,
        NotificationEventEntity::class,
        ProfileGroupEntity::class,
        ProfileSenderOverrideEntity::class,
        MerchantEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class ExpensesDatabase : RoomDatabase() {

    abstract fun rawSmsDao(): RawSmsDao

    abstract fun transactionDao(): TransactionDao

    abstract fun outboxDao(): OutboxDao

    abstract fun bankDao(): BankDao

    abstract fun profileDao(): ProfileDao

    abstract fun categoryDao(): CategoryDao

    abstract fun reviewDao(): ReviewDao

    abstract fun rejectedMessageDao(): RejectedMessageDao

    abstract fun budgetDao(): BudgetDao

    abstract fun notificationEventDao(): NotificationEventDao

    abstract fun profileGroupDao(): ProfileGroupDao

    abstract fun profileSenderOverrideDao(): ProfileSenderOverrideDao

    abstract fun merchantDao(): MerchantDao

    abstract fun dashboardDao(): DashboardDao

    companion object {
        const val DATABASE_NAME: String = "expenses.db"
    }
}
