package com.expensetracker.testing

import com.expensetracker.data.sync.SyncOutboxWriter
import java.time.Instant

/**
 * Test double for repositories that accept a [SyncOutboxWriter] but do not
 * exercise sync in a given test. Production always uses the Room-backed writer.
 */
object NoOpSyncOutboxWriter : SyncOutboxWriter {

    override suspend fun enqueueCategory(id: String, now: Instant) = Unit

    override suspend fun enqueueProfile(id: String, now: Instant) = Unit

    override suspend fun enqueueTransaction(id: String, now: Instant) = Unit

    override suspend fun enqueueCategories(ids: Collection<String>, now: Instant): Int = 0

    override suspend fun enqueueProfiles(ids: Collection<String>, now: Instant): Int = 0

    override suspend fun requeueTransactions(ids: Collection<String>, now: Instant): Int = 0

    override suspend fun requeueTransactionsForProfile(profileId: String, now: Instant): Int = 0

    override suspend fun requeueTransactionsForCategory(categoryId: String, now: Instant): Int = 0
}
