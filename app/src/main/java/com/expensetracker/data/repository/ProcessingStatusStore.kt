package com.expensetracker.data.repository

import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.local.ReviewDao
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ReviewReason
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * The six counters on Processing & sync status. Each one opens a list of the
 * rows it counts, so the summary can always be audited.
 */
data class ProcessingCounts(
    val received: Int = 0,
    val parsed: Int = 0,
    val awaitingReview: Int = 0,
    val failed: Int = 0,
    val synced: Int = 0,
    val pending: Int = 0,
)

/**
 * One row in a status list. [supporting] is optional metadata (confidence or
 * message id); it never contains an SMS body or a secret.
 */
data class ProcessingListRow(
    val id: String,
    val title: String,
    val supporting: String?,
    val timestamp: Instant,
    val status: String,
    val tone: ProcessingTone,
)

/** Presentation intent; the screen maps it to theme roles, never a raw color. */
enum class ProcessingTone {
    NORMAL,
    ATTENTION,
    ERROR,
    NEUTRAL,
}

/** The six lists reachable from the counters. */
enum class ProcessingListKind(val label: String, val emptyTitle: String) {
    RECEIVED("Received messages", "No messages received"),
    PARSED("Parsed transactions", "No transactions parsed"),
    AWAITING_REVIEW("Awaiting review", "Nothing waiting for review"),
    FAILED("Failed parses", "No failed parses"),
    SYNCED("Synced rows", "Nothing synced yet"),
    PENDING("Pending sync", "No pending rows"),
}

/**
 * Read-only seam for the Processing & sync status screen. Implementations must
 * never expose SMS bodies: received/failed rows carry sender, time, state, and
 * confidence only.
 */
interface ProcessingStatusStore {
    fun observeCounts(): Flow<ProcessingCounts>

    fun observeList(kind: ProcessingListKind): Flow<List<ProcessingListRow>>
}

/** Room-backed implementation; every projection excludes the SMS body. */
class RoomProcessingStatusStore(
    private val rawSmsDao: RawSmsDao,
    private val reviewDao: ReviewDao,
    private val transactionDao: TransactionDao,
    private val outboxDao: OutboxDao,
) : ProcessingStatusStore {

    override fun observeCounts(): Flow<ProcessingCounts> = combine(
        combine(
            rawSmsDao.observeCount(),
            transactionDao.observeCount(),
        ) { received, parsed -> received to parsed },
        combine(
            reviewDao.observeCountByReason(ReviewReason.LOW_CONFIDENCE),
            reviewDao.observeCountByReason(ReviewReason.PARSE_FAILURE),
            outboxDao.observeCountByState(OutboxState.SYNCED),
            outboxDao.observeCountByState(OutboxState.PENDING),
        ) { awaitingReview, failed, synced, pending ->
            ReviewAndSync(awaitingReview, failed, synced, pending)
        },
    ) { receivedParsed, reviewAndSync ->
        ProcessingCounts(
            received = receivedParsed.first,
            parsed = receivedParsed.second,
            awaitingReview = reviewAndSync.awaitingReview,
            failed = reviewAndSync.failed,
            synced = reviewAndSync.synced,
            pending = reviewAndSync.pending,
        )
    }

    override fun observeList(kind: ProcessingListKind): Flow<List<ProcessingListRow>> = when (kind) {
        ProcessingListKind.RECEIVED -> rawSmsDao.observeStatusRows(LIST_LIMIT).map { rows ->
            rows.map { row ->
                val state = when (row.reviewReason) {
                    ReviewReason.LOW_CONFIDENCE -> "Awaiting review" to ProcessingTone.ATTENTION
                    ReviewReason.PARSE_FAILURE -> "Failed" to ProcessingTone.ERROR
                    null -> if (row.hasTransaction) {
                        "Parsed" to ProcessingTone.NORMAL
                    } else {
                        "Queued" to ProcessingTone.NEUTRAL
                    }
                }
                ProcessingListRow(
                    id = "raw-${row.id}",
                    title = row.sender,
                    supporting = "Message ${row.id}",
                    timestamp = row.receivedAt,
                    status = state.first,
                    tone = state.second,
                )
            }
        }

        ProcessingListKind.PARSED -> transactionDao.observeStatusRows(LIST_LIMIT).map { rows ->
            rows.map { row ->
                val state = when (row.syncState) {
                    OutboxState.SYNCED -> "Synced" to ProcessingTone.NORMAL
                    OutboxState.PENDING -> "Pending sync" to ProcessingTone.ATTENTION
                    OutboxState.BLOCKED -> "Blocked" to ProcessingTone.ERROR
                    null -> "Local" to ProcessingTone.NEUTRAL
                }
                ProcessingListRow(
                    id = row.id,
                    title = row.merchant?.takeIf { it.isNotBlank() } ?: "Transaction",
                    supporting = "Parse ${row.parseStatus.name.lowercase()}",
                    timestamp = row.occurredAt,
                    status = state.first,
                    tone = state.second,
                )
            }
        }

        ProcessingListKind.AWAITING_REVIEW -> reviewRows(ReviewReason.LOW_CONFIDENCE)
            .map { rows -> rows.map { it.toListRow() } }

        ProcessingListKind.FAILED -> reviewRows(ReviewReason.PARSE_FAILURE)
            .map { rows -> rows.map { it.toListRow() } }

        ProcessingListKind.SYNCED -> outboxRows(OutboxState.SYNCED)
            .map { rows -> rows.map { it.toListRow() } }

        ProcessingListKind.PENDING -> outboxRows(OutboxState.PENDING)
            .map { rows -> rows.map { it.toListRow() } }
    }

    private fun reviewRows(reason: ReviewReason) =
        reviewDao.observeStatusRows(reason, LIST_LIMIT)

    private fun outboxRows(state: OutboxState) =
        outboxDao.observeByState(state, LIST_LIMIT)

    private fun com.expensetracker.data.local.ReviewStatusRow.toListRow(): ProcessingListRow {
        val (label, tone) = when (reason) {
            ReviewReason.LOW_CONFIDENCE -> "Awaiting review" to ProcessingTone.ATTENTION
            ReviewReason.PARSE_FAILURE -> "Failed" to ProcessingTone.ERROR
        }
        return ProcessingListRow(
            id = id,
            title = sender,
            supporting = "Confidence ${(confidence * 100).toInt()}%",
            timestamp = receivedAt,
            status = label,
            tone = tone,
        )
    }

    private fun com.expensetracker.data.local.OutboxEntity.toListRow(): ProcessingListRow {
        val (label, tone) = when (state) {
            OutboxState.SYNCED -> "Synced" to ProcessingTone.NORMAL
            OutboxState.PENDING -> "Pending" to ProcessingTone.ATTENTION
            OutboxState.BLOCKED -> "Blocked" to ProcessingTone.ERROR
        }
        return ProcessingListRow(
            id = "outbox-$id",
            title = entityType.displayName,
            supporting = "ID ${entityId.take(8)}",
            timestamp = createdAt,
            status = label,
            tone = tone,
        )
    }

    private val OutboxEntityType.displayName: String
        get() = when (this) {
            OutboxEntityType.TRANSACTION -> "Transaction"
            OutboxEntityType.PROFILE -> "Profile"
            OutboxEntityType.CATEGORY -> "Category"
        }

    private companion object {
        const val LIST_LIMIT = 200
    }
}

private data class ReviewAndSync(
    val awaitingReview: Int,
    val failed: Int,
    val synced: Int,
    val pending: Int,
)
