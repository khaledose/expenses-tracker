package com.expensetracker.data.repository

import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.BudgetDao
import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.DashboardDao
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.MerchantDao
import com.expensetracker.data.local.NotificationEventDao
import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.ProfileGroupDao
import com.expensetracker.data.local.ProfileSenderOverrideDao
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.local.RejectedMessageDao
import com.expensetracker.data.local.ReviewDao
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.sync.SyncOutboxWriter
import com.expensetracker.notifications.DailyNotificationScheduler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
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
        merchantDao: MerchantDao,
    ): TransactionRepository = TransactionRepository(
        database = database,
        rawSmsDao = rawSmsDao,
        transactionDao = transactionDao,
        outboxDao = outboxDao,
        merchantDao = merchantDao,
    )

    @Provides
    @Singleton
    fun provideBankRepository(
        database: ExpensesDatabase,
        bankDao: BankDao,
        profileGroupDao: ProfileGroupDao,
    ): BankRepository = BankRepository(database, bankDao, profileGroupDao)

    @Provides
    @Singleton
    fun provideProfileRepository(
        database: ExpensesDatabase,
        profileDao: ProfileDao,
        bankDao: BankDao,
        profileGroupDao: ProfileGroupDao,
        syncOutboxWriter: SyncOutboxWriter,
    ): ProfileRepository = ProfileRepository(
        database = database,
        profileDao = profileDao,
        bankDao = bankDao,
        profileGroupDao = profileGroupDao,
        syncOutboxWriter = syncOutboxWriter,
    )

    @Provides
    @Singleton
    fun provideProfileManagementService(
        database: ExpensesDatabase,
        profileDao: ProfileDao,
        bankDao: BankDao,
        profileGroupDao: ProfileGroupDao,
        profileSenderOverrideRepository: ProfileSenderOverrideRepository,
        profileRepository: ProfileRepository,
    ): ProfileManagementService = ProfileManagementService(
        database = database,
        profileDao = profileDao,
        bankDao = bankDao,
        profileGroupDao = profileGroupDao,
        overrideRepository = profileSenderOverrideRepository,
        profileRepository = profileRepository,
    )

    @Provides
    @Singleton
    fun provideProfileGroupManagementService(
        database: ExpensesDatabase,
        profileGroupDao: ProfileGroupDao,
        profileDao: ProfileDao,
        bankDao: BankDao,
        profileSenderOverrideDao: ProfileSenderOverrideDao,
        bankRepository: BankRepository,
    ): ProfileGroupManagementService = ProfileGroupManagementService(
        database = database,
        profileGroupDao = profileGroupDao,
        profileDao = profileDao,
        bankDao = bankDao,
        overrideDao = profileSenderOverrideDao,
        bankRepository = bankRepository,
    )

    @Provides
    @Singleton
    fun provideProfileGroupRepository(profileGroupDao: ProfileGroupDao): ProfileGroupRepository =
        ProfileGroupRepository(profileGroupDao)

    @Provides
    @Singleton
    fun provideProfileSenderOverrideRepository(
        overrideDao: ProfileSenderOverrideDao,
    ): ProfileSenderOverrideRepository = ProfileSenderOverrideRepository(overrideDao)

    @Provides
    @Singleton
    fun provideMerchantRepository(merchantDao: MerchantDao): MerchantRepository =
        MerchantRepository(merchantDao)

    @Provides
    @Singleton
    fun provideMerchantManagementService(
        merchantDao: MerchantDao,
        categoryDao: CategoryDao,
    ): MerchantManagementService = MerchantManagementService(
        merchantDao = merchantDao,
        categoryDao = categoryDao,
    )

    @Provides
    @Singleton
    fun provideMerchantUsageStore(transactionDao: TransactionDao): MerchantUsageStore =
        RoomMerchantUsageStore(transactionDao)

    @Provides
    @Singleton
    fun provideSenderRouteResolver(
        bankDao: BankDao,
        profileDao: ProfileDao,
        profileGroupDao: ProfileGroupDao,
        overrideDao: ProfileSenderOverrideDao,
    ): SenderRouteResolver = SenderRouteResolver(
        bankDao = bankDao,
        profileDao = profileDao,
        profileGroupDao = profileGroupDao,
        overrideDao = overrideDao,
    )

    @Provides
    @Singleton
    fun provideBankManagementService(
        database: ExpensesDatabase,
        bankDao: BankDao,
        profileDao: ProfileDao,
    ): BankManagementService = BankManagementService(
        database = database,
        bankDao = bankDao,
        profileDao = profileDao,
    )

    @Provides
    @Singleton
    fun provideCategoryRepository(
        categoryDao: CategoryDao,
        syncOutboxWriter: SyncOutboxWriter,
    ): CategoryRepository = CategoryRepository(
        categoryDao = categoryDao,
        syncOutboxWriter = syncOutboxWriter,
    )

    @Provides
    @Singleton
    fun provideCategoryManagementService(
        database: ExpensesDatabase,
        categoryDao: CategoryDao,
        transactionDao: TransactionDao,
        merchantDao: MerchantDao,
        budgetDao: BudgetDao,
        syncOutboxWriter: SyncOutboxWriter,
    ): CategoryManagementService = CategoryManagementService(
        database = database,
        categoryDao = categoryDao,
        transactionDao = transactionDao,
        merchantDao = merchantDao,
        budgetDao = budgetDao,
        syncOutboxWriter = syncOutboxWriter,
    )

    @Provides
    @Singleton
    fun provideCategoryUsageStore(transactionDao: TransactionDao): CategoryUsageStore =
        RoomCategoryUsageStore(transactionDao)

    @Provides
    @Singleton
    fun provideReviewRepository(reviewDao: ReviewDao): ReviewRepository =
        ReviewRepository(reviewDao)

    @Provides
    @Singleton
    fun provideRejectedMessageRepository(
        rejectedMessageDao: RejectedMessageDao,
    ): RejectedMessageRepository = RejectedMessageRepository(rejectedMessageDao)

    @Provides
    @Singleton
    fun provideNotificationEventRepository(
        notificationEventDao: NotificationEventDao,
    ): NotificationEventRepository = NotificationEventRepository(notificationEventDao)

    @Provides
    @Singleton
    fun provideBudgetRepository(
        database: ExpensesDatabase,
        budgetDao: BudgetDao,
    ): BudgetRepository = RoomBudgetRepository(database = database, budgetDao = budgetDao)

    @Provides
    @Singleton
    fun provideBudgetSpendStore(transactionDao: TransactionDao): BudgetSpendStore =
        RoomBudgetSpendStore(transactionDao)

    @Provides
    @Singleton
    fun provideDashboardRepository(
        dashboardDao: DashboardDao,
        profileRepository: ProfileRepository,
        budgetRepository: BudgetRepository,
        categoryRepository: CategoryRepository,
        budgetSpendStore: BudgetSpendStore,
    ): DashboardRepository = RoomDashboardRepository(
        dashboardDao = dashboardDao,
        profileRepository = profileRepository,
        budgetRepository = budgetRepository,
        categoryRepository = categoryRepository,
        spendStore = budgetSpendStore,
    )

    @Provides
    @Singleton
    fun provideTransactionFilterOptionsStore(
        transactionDao: TransactionDao,
        profileDao: ProfileDao,
        categoryDao: CategoryDao,
    ): TransactionFilterOptionsStore = RoomTransactionFilterOptionsStore(
        transactionDao = transactionDao,
        profileDao = profileDao,
        categoryDao = categoryDao,
    )

    @Provides
    @Singleton
    fun provideTransactionEditorOptionsStore(
        profileDao: ProfileDao,
        categoryDao: CategoryDao,
        merchantDao: MerchantDao,
    ): TransactionEditorOptionsStore = RoomTransactionEditorOptionsStore(
        profileDao = profileDao,
        categoryDao = categoryDao,
        merchantDao = merchantDao,
    )

    @Provides
    @Singleton
    fun provideProfileUsageStore(transactionDao: TransactionDao): ProfileUsageStore =
        RoomProfileUsageStore(transactionDao)

    @Provides
    @Singleton
    fun provideProcessingStatusStore(
        rawSmsDao: RawSmsDao,
        reviewDao: ReviewDao,
        transactionDao: TransactionDao,
        outboxDao: OutboxDao,
    ): ProcessingStatusStore = RoomProcessingStatusStore(
        rawSmsDao = rawSmsDao,
        reviewDao = reviewDao,
        transactionDao = transactionDao,
        outboxDao = outboxDao,
    )

    @Provides
    @Singleton
    fun provideDataReset(
        @ApplicationContext context: android.content.Context,
        database: ExpensesDatabase,
        settingsRepository: com.expensetracker.data.settings.SettingsRepository,
        secretStore: com.expensetracker.data.secret.SecretStore,
        localModelManager: com.expensetracker.data.llm.local.LocalModelManager,
        dedupeStore: com.expensetracker.data.notifications.NotificationDedupeStore,
        syncScheduler: com.expensetracker.data.sync.SyncScheduler,
        dailyNotificationScheduler: DailyNotificationScheduler,
    ): DataReset = DefaultDataReset(
        context = context,
        database = database,
        settingsRepository = settingsRepository,
        secretStore = secretStore,
        localModelManager = localModelManager,
        dedupeStore = dedupeStore,
        syncScheduler = syncScheduler,
        dailyNotificationScheduler = dailyNotificationScheduler,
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
