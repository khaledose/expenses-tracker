package com.expensetracker.data.repository

import com.expensetracker.domain.model.ReviewItem
import com.expensetracker.domain.model.ReviewParsedDraft
import com.expensetracker.domain.model.ReviewReason
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * One row of the review queue. Deliberately excludes the raw SMS body so the
 * list can never leak message text; [ReviewDetail] is the only model that
 * carries it.
 */
data class ReviewQueueEntry(
    val reviewItemId: String,
    val rawSmsId: Long,
    val reason: ReviewReason,
    val confidence: Double,
    val sender: String,
    val receivedAt: Instant,
    val merchant: String?,
    val createdAt: Instant,
)

/** Everything the review detail surface may display, including the raw body. */
data class ReviewDetail(
    val item: ReviewItem,
    val sender: String,
    val body: String,
    val receivedAt: Instant,
    val parsed: ReviewParsedDraft?,
)

/**
 * Read seam for the review queue. T11 consumes [observeCount] for the feed
 * banner; the queue/detail screens consume the rest.
 */
interface ReviewQueueStore {

    fun observeQueue(): Flow<List<ReviewQueueEntry>>

    fun observeCount(): Flow<Int>

    suspend fun loadDetail(reviewItemId: String): ReviewDetail?
}

@Singleton
class RoomReviewQueueStore @Inject constructor(
    private val reviewRepository: ReviewRepository,
    private val transactionRepository: TransactionRepository,
) : ReviewQueueStore {

    override fun observeQueue(): Flow<List<ReviewQueueEntry>> =
        reviewRepository.observeAll().map { items -> items.mapNotNull { toEntry(it) } }

    override fun observeCount(): Flow<Int> = reviewRepository.observeCount()

    override suspend fun loadDetail(reviewItemId: String): ReviewDetail? {
        val item = reviewRepository.findById(reviewItemId) ?: return null
        val raw = transactionRepository.findRawSms(item.rawSmsId) ?: return null
        return ReviewDetail(
            item = item,
            sender = raw.sender,
            body = raw.body,
            receivedAt = raw.receivedAt,
            parsed = ReviewParsedDraft.decode(item.parsedJson),
        )
    }

    private suspend fun toEntry(item: ReviewItem): ReviewQueueEntry? {
        val raw = transactionRepository.findRawSms(item.rawSmsId) ?: return null
        val parsed = ReviewParsedDraft.decode(item.parsedJson)
        return ReviewQueueEntry(
            reviewItemId = item.id,
            rawSmsId = item.rawSmsId,
            reason = item.reason,
            confidence = item.confidence,
            sender = raw.sender,
            receivedAt = raw.receivedAt,
            merchant = parsed?.merchant,
            createdAt = item.createdAt,
        )
    }
}
