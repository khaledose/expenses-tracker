package com.expensetracker.data.config

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BankConfigModule {

    @Binds
    @Singleton
    abstract fun bindBankConfigJsonSource(source: AssetBankConfigJsonSource): BankConfigJsonSource

    companion object {
        @Provides
        @Singleton
        fun provideBankConfigLoader(source: BankConfigJsonSource): BankConfigLoader =
            BankConfigLoader(source)
    }
}
