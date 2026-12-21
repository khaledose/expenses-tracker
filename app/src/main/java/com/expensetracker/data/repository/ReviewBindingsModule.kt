package com.expensetracker.data.repository

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Review queue seams. Binding the narrow interfaces keeps the ViewModels free
 * of Room and lets Compose/ViewModel tests provide deterministic fakes.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ReviewBindingsModule {

    @Binds
    @Singleton
    abstract fun bindReviewApprovalGateway(service: ReviewApprovalService): ReviewApprovalGateway

    @Binds
    @Singleton
    abstract fun bindReviewQueueStore(store: RoomReviewQueueStore): ReviewQueueStore

    @Binds
    @Singleton
    abstract fun bindProcessingActions(actions: RoomProcessingActions): ProcessingActions
}
