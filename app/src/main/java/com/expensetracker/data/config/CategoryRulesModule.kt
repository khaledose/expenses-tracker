package com.expensetracker.data.config

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class CategoryRulesModule {

    @Binds
    @Singleton
    abstract fun bindCategoryRulesJsonSource(
        source: AssetCategoryRulesJsonSource,
    ): CategoryRulesJsonSource

    companion object {
        @Provides
        @Singleton
        fun provideCategoryRulesLoader(source: CategoryRulesJsonSource): CategoryRulesLoader =
            CategoryRulesLoader(source)
    }
}
