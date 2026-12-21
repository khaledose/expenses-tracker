package com.expensetracker.data.repository

import com.expensetracker.data.local.OutboxEntity
import com.expensetracker.data.local.ReviewItemEntity
import com.expensetracker.data.local.rawSmsEntity
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ReviewReason.LOW_CONFIDENCE
import com.expensetracker.domain.model.ReviewReason.PARSE_FAILURE
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProcessingStatusStoreTest {

    private val database = seededInMemoryDatabase()

    @After
    fun tearDown() {
        database.close()
    }

    private fun store() = RoomProcessingStatusStore(
        rawSmsDao = database.rawSmsDao(),
        reviewDao = database.reviewDao(),
        transactionDao = database.transactionDao(),
        outboxDao = database.outboxDao(),
        reviewQueueStore = EmptyReviewQueueStore,
    )

    @Test
    fun countsAndReceivedStatesCoverParsedReviewFailureAndQueued() = runTest {
        val now = Instant.parse("2026-11-25T09:00:00Z")
        val rawDao = database.rawSmsDao()
        val parsedId = rawDao.insert(rawSmsEntity(fingerprint = "a"))
        val reviewId = rawDao.insert(rawSmsEntity(fingerprint = "b"))
        val failedId = rawDao.insert(rawSmsEntity(fingerprint = "c"))
        rawDao.insert(rawSmsEntity(fingerprint = "d"))

        val transaction = testTransaction(rawSmsId = parsedId)
        database.transactionDao().insert(transaction)

        val reviewDao = database.reviewDao()
        reviewDao.insert(
            ReviewItemEntity(
                id = "review-1",
                rawSmsId = reviewId,
                reason = LOW_CONFIDENCE,
                confidence = 0.4,
                parsedJson = null,
                createdAt = now,
            ),
        )
        reviewDao.insert(
            ReviewItemEntity(
                id = "review-2",
                rawSmsId = failedId,
                reason = PARSE_FAILURE,
                confidence = 0.0,
                parsedJson = null,
                createdAt = now,
            ),
        )

        val outboxDao = database.outboxDao()
        outboxDao.insert(
            OutboxEntity(
                entityType = OutboxEntityType.TRANSACTION,
                entityId = transaction.id,
                state = OutboxState.SYNCED,
                createdAt = now,
            ),
        )
        outboxDao.insert(
            OutboxEntity(
                entityType = OutboxEntityType.PROFILE,
                entityId = "profile-cash",
                state = OutboxState.PENDING,
                createdAt = now,
            ),
        )

        val store = store()
        assertEquals(
            ProcessingCounts(
                received = 4,
                parsed = 1,
                awaitingReview = 1,
                failed = 1,
                synced = 1,
                pending = 1,
            ),
            store.observeCounts().first(),
        )

        val received = store.observeList(ProcessingListKind.RECEIVED).first()
        assertEquals(4, received.size)
        val byState = received.associate { it.status to (it.status to it.tone) }
        assertTrue(byState.containsKey("Parsed"))
        assertTrue(byState.containsKey("Awaiting review"))
        assertTrue(byState.containsKey("Failed"))
        assertTrue(byState.containsKey("Queued"))

        val awaiting = store.observeList(ProcessingListKind.AWAITING_REVIEW).first()
        assertEquals(1, awaiting.size)
        assertEquals("Awaiting review", awaiting.single().status)

        val failed = store.observeList(ProcessingListKind.FAILED).first()
        assertEquals(1, failed.size)
        assertEquals("Failed", failed.single().status)
        assertTrue(failed.single().supporting!!.startsWith("Confidence"))

        val parsed = store.observeList(ProcessingListKind.PARSED).first()
        assertEquals(1, parsed.size)
        assertEquals("Flash Technolog", parsed.single().title)
        assertEquals("Synced", parsed.single().status)

        val pending = store.observeList(ProcessingListKind.PENDING).first()
        assertEquals(1, pending.size)
        assertEquals("Profile", pending.single().title)
        assertEquals("Pending", pending.single().status)
    }

    @Test
    fun noProjectionEverContainsTheSmsBody() = runTest {
        val rawDao = database.rawSmsDao()
        val rawId = rawDao.insert(
            rawSmsEntity(fingerprint = "secret", sender = "CIB"),
        )
        database.reviewDao().insert(
            ReviewItemEntity(
                id = "review-1",
                rawSmsId = rawId,
                reason = LOW_CONFIDENCE,
                confidence = 0.3,
                parsedJson = null,
                createdAt = Instant.parse("2026-11-25T09:00:00Z"),
            ),
        )

        val store = store()
        ProcessingListKind.entries.forEach { kind ->
            store.observeList(kind).first().forEach { row ->
                val rendered = listOf(row.title, row.supporting, row.status)
                    .filterNotNull()
                    .joinToString(" ")
                assertFalse(rendered.contains("synthetic body"))
            }
        }
    }

    @Test
    fun detailIsTheOnlyProjectionThatCarriesTheBody() = runTest {
        val rawId = database.rawSmsDao().insert(
            rawSmsEntity(fingerprint = "detail-secret", sender = "CIB"),
        )

        val detail = store().loadDetail(ProcessingTarget.ReceivedMessage(rawId))

        assertEquals("synthetic body", detail?.body)
        assertEquals(ProcessingListKind.RECEIVED, detail?.kind)
        assertEquals(ProcessingTarget.ReceivedMessage(rawId), detail?.target)
    }

    @Test
    fun receivedDetailUsesTheSameStateWordAsTheList() = runTest {
        val rawId = database.rawSmsDao().insert(
            rawSmsEntity(fingerprint = "detail-state", sender = "CIB"),
        )
        database.reviewDao().insert(
            ReviewItemEntity(
                id = "review-state",
                rawSmsId = rawId,
                reason = LOW_CONFIDENCE,
                confidence = 0.3,
                parsedJson = null,
                createdAt = Instant.parse("2026-11-25T09:00:00Z"),
            ),
        )

        val detail = store().loadDetail(ProcessingTarget.ReceivedMessage(rawId))

        assertEquals("Awaiting review", detail?.status)
        assertEquals(ProcessingTone.ATTENTION, detail?.tone)
    }

    @Test
    fun detailTargetsCarryTheRightEntityId() = runTest {
        val now = Instant.parse("2026-11-25T09:00:00Z")
        val rawId = database.rawSmsDao().insert(rawSmsEntity(fingerprint = "targets"))
        database.reviewDao().insert(
            ReviewItemEntity(
                id = "review-target",
                rawSmsId = rawId,
                reason = LOW_CONFIDENCE,
                confidence = 0.3,
                parsedJson = null,
                createdAt = now,
            ),
        )

        val awaiting = store().observeList(ProcessingListKind.AWAITING_REVIEW).first()
        assertEquals(
            ProcessingTarget.ReviewItem("review-target"),
            awaiting.single().target,
        )

        val received = store().observeList(ProcessingListKind.RECEIVED).first()
        assertTrue(received.all { it.target is ProcessingTarget.ReceivedMessage })
    }
}

private object EmptyReviewQueueStore : ReviewQueueStore {
    override fun observeQueue(): Flow<List<ReviewQueueEntry>> = MutableStateFlow(emptyList())

    override fun observeCount(): Flow<Int> = MutableStateFlow(0)

    override suspend fun loadDetail(reviewItemId: String): ReviewDetail? = null
}
