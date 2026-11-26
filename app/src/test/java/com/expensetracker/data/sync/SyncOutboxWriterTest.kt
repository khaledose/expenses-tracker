package com.expensetracker.data.sync

import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.local.toEntity
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncOutboxWriterTest {

    private lateinit var database: com.expensetracker.data.local.ExpensesDatabase
    private lateinit var writer: DefaultSyncOutboxWriter
    private lateinit var profiles: ProfileRepository
    private lateinit var categories: CategoryRepository

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        writer = DefaultSyncOutboxWriter(
            database = database,
            outboxDao = database.outboxDao(),
            transactionDao = database.transactionDao(),
        )
        profiles = ProfileRepository(
            database = database,
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            syncOutboxWriter = writer,
        )
        categories = CategoryRepository(database.categoryDao(), writer)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun enqueueIsIdempotentPerEntityType() = runBlocking {
        writer.enqueueCategory("category-x", TEST_NOW)
        writer.enqueueCategory("category-x", TEST_NOW.plusSeconds(10))
        writer.enqueueProfile("category-x", TEST_NOW)

        val category = database.outboxDao()
            .findByEntity(OutboxEntityType.CATEGORY, "category-x")!!
        val profile = database.outboxDao()
            .findByEntity(OutboxEntityType.PROFILE, "category-x")!!

        assertEquals(OutboxState.PENDING, category.state)
        assertEquals(OutboxState.PENDING, profile.state)
        // One row per (type, id), even though the string id is reused.
        assertEquals(2, database.outboxDao().count())
    }

    @Test
    fun enqueueRequeuesABlockedRowAndClearsBackoff() = runBlocking {
        writer.enqueueProfile("profile-requeue", TEST_NOW)
        database.outboxDao().markBlocked(
            OutboxEntityType.PROFILE,
            "profile-requeue",
            "VALIDATION_ERROR",
        )
        database.outboxDao().markRetry(
            OutboxEntityType.PROFILE,
            "profile-requeue",
            "UPSTREAM",
            TEST_NOW.plusSeconds(600),
        )

        writer.enqueueProfile("profile-requeue", TEST_NOW)

        val row = database.outboxDao()
            .findByEntity(OutboxEntityType.PROFILE, "profile-requeue")!!
        assertEquals(OutboxState.PENDING, row.state)
        assertEquals(0, row.attemptCount)
        assertNull(row.lastError)
        assertNull(row.nextAttemptAt)
        assertEquals(1, database.outboxDao().count())
    }

    @Test
    fun requeueTransactionsForProfileUsesTheCurrentAssignment() = runBlocking {
        val first = testTransaction(profileId = "profile-target", rawSmsId = null)
        val second = testTransaction(profileId = "profile-other", rawSmsId = null)
        database.transactionDao().insert(first)
        database.transactionDao().insert(second)

        assertEquals(1, writer.requeueTransactionsForProfile("profile-target", TEST_NOW))

        val outbox = database.outboxDao()
            .findByEntity(OutboxEntityType.TRANSACTION, first.id)
        assertNotNull(outbox)
        assertEquals(OutboxState.PENDING, outbox!!.state)
        assertNull(
            database.outboxDao().findByEntity(OutboxEntityType.TRANSACTION, second.id),
        )
    }

    @Test
    fun profileMergeUploadsTheTombstoneAndRequeuesMovedTransactions() = runBlocking {
        val source = syncProfile(id = "profile-source", bankId = null)
        val target = syncProfile(id = "profile-target", bankId = null)
        database.profileDao().insert(source.toEntity())
        database.profileDao().insert(target.toEntity())
        val transaction = testTransaction(profileId = source.id, rawSmsId = null)
        database.transactionDao().insert(transaction)
        database.outboxDao().markSynced(OutboxEntityType.TRANSACTION, transaction.id)

        assertEquals(1, profiles.merge(source.id, target.id, TEST_NOW))

        val sourceRow = database.outboxDao()
            .findByEntity(OutboxEntityType.PROFILE, source.id)!!
        assertEquals(OutboxState.PENDING, sourceRow.state)
        assertNotNull(
            "merge must leave the tombstone on the profile row",
            database.profileDao().findById(source.id)!!.deletedAt,
        )

        val moved = database.outboxDao()
            .findByEntity(OutboxEntityType.TRANSACTION, transaction.id)!!
        assertEquals(OutboxState.PENDING, moved.state)
        assertEquals(target.id, database.transactionDao().findById(transaction.id)!!.profileId)
    }

    @Test
    fun profileDeleteToUnassignedRequeuesTheAffectedTransaction() = runBlocking {
        val profile = syncProfile(id = "profile-delete", bankId = null)
        database.profileDao().insert(profile.toEntity())
        val transaction = testTransaction(profileId = profile.id, rawSmsId = null)
        database.transactionDao().insert(transaction)
        database.outboxDao().markSynced(OutboxEntityType.TRANSACTION, transaction.id)

        assertEquals(1, profiles.deleteToUnassigned(profile.id, TEST_NOW))

        assertNull(database.transactionDao().findById(transaction.id)!!.profileId)
        val outbox = database.outboxDao()
            .findByEntity(OutboxEntityType.TRANSACTION, transaction.id)!!
        assertEquals(OutboxState.PENDING, outbox.state)
        assertNotNull(
            database.outboxDao().findByEntity(OutboxEntityType.PROFILE, profile.id),
        )
    }

    @Test
    fun categoryUpdateEnqueuesItsRowIncludingTheTombstone() = runBlocking {
        val live = com.expensetracker.domain.model.CategoryRecord(
            id = "category-edit",
            systemKey = null,
            name = "Food",
            icon = "restaurant",
            color = "#123456",
            createdAt = TEST_NOW,
            updatedAt = TEST_NOW,
        )
        categories.insert(live)
        assertEquals(
            OutboxState.PENDING,
            database.outboxDao()
                .findByEntity(OutboxEntityType.CATEGORY, live.id)!!.state,
        )

        database.outboxDao().markSynced(OutboxEntityType.CATEGORY, live.id)
        val deletedAt = Instant.parse("2026-11-26T08:00:00Z")
        assertEquals(
            true,
            categories.update(live.copy(name = "Dining", updatedAt = TEST_NOW, deletedAt = deletedAt)),
        )

        val row = database.outboxDao()
            .findByEntity(OutboxEntityType.CATEGORY, live.id)!!
        assertEquals(OutboxState.PENDING, row.state)
        assertEquals(deletedAt, database.categoryDao().findById(live.id)!!.deletedAt)
    }
}
