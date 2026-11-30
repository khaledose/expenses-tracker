package com.expensetracker.data.local

import android.content.Context
import androidx.room.Room
import com.expensetracker.data.secret.SecretStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Opens the single encrypted database.
 *
 * SQLCipher's native library must be loaded once per process before Room opens
 * the helper. The passphrase is a random 32-byte value owned by
 * [SecretStore] and wrapped by Android Keystore AES-GCM.
 *
 * There is deliberately no `fallbackToDestructiveMigration()`: a schema
 * mismatch must be handled with an explicit migration, never by silently
 * deleting financial data.
 */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        secretStore: SecretStore,
    ): ExpensesDatabase {
        // Loaded on first database access rather than at application startup.
        System.loadLibrary("sqlcipher")
        val passphrase = secretStore.databasePassphrase()
        check(passphrase.size == SecretStore.PASSPHRASE_BYTES) {
            "Database passphrase must be ${SecretStore.PASSPHRASE_BYTES} bytes"
        }
        val factory = SupportOpenHelperFactory(passphrase)
        return Room.databaseBuilder(
            context,
            ExpensesDatabase::class.java,
            ExpensesDatabase.DATABASE_NAME,
        )
            .openHelperFactory(factory)
            .addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
            )
            .addCallback(DatabaseSeeder.callback)
            .build()
    }

    @Provides
    fun provideRawSmsDao(database: ExpensesDatabase): RawSmsDao = database.rawSmsDao()

    @Provides
    fun provideTransactionDao(database: ExpensesDatabase): TransactionDao = database.transactionDao()

    @Provides
    fun provideOutboxDao(database: ExpensesDatabase): OutboxDao = database.outboxDao()

    @Provides
    fun provideBankDao(database: ExpensesDatabase): BankDao = database.bankDao()

    @Provides
    fun provideProfileDao(database: ExpensesDatabase): ProfileDao = database.profileDao()

    @Provides
    fun provideCategoryDao(database: ExpensesDatabase): CategoryDao = database.categoryDao()

    @Provides
    fun provideReviewDao(database: ExpensesDatabase): ReviewDao = database.reviewDao()

    @Provides
    fun provideRejectedMessageDao(database: ExpensesDatabase): RejectedMessageDao =
        database.rejectedMessageDao()

    @Provides
    fun provideBudgetDao(database: ExpensesDatabase): BudgetDao = database.budgetDao()

    @Provides
    fun provideNotificationEventDao(database: ExpensesDatabase): NotificationEventDao =
        database.notificationEventDao()

    @Provides
    fun provideProfileGroupDao(database: ExpensesDatabase): ProfileGroupDao =
        database.profileGroupDao()

    @Provides
    fun provideProfileSenderOverrideDao(database: ExpensesDatabase): ProfileSenderOverrideDao =
        database.profileSenderOverrideDao()

    @Provides
    fun provideMerchantDao(database: ExpensesDatabase): MerchantDao = database.merchantDao()

    @Provides
    fun provideDashboardDao(database: ExpensesDatabase): DashboardDao = database.dashboardDao()
}
