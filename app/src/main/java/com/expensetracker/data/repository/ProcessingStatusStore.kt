package com.expensetracker.data.repository

import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.local.ReviewDao
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ReviewReason
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * The six counters on Sync status. Each one opens a list of the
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
 * What a status row points at. The detail screen uses it to load the message,
 * the parsed transaction, or the sync row without parsing display ids.
 */
sealed interface ProcessingTarget {
    data class ReceivedMessage(val rawSmsId: Long) : ProcessingTarget

    data class ParsedTransaction(val transactionId: String, val rawSmsId: Long?) :
        ProcessingTarget

    data class ReviewItem(val reviewItemId: String) : ProcessingTarget

    data class SyncRow(
        val outboxId: Long,
        val entityType: OutboxEntityType,
        val entityId: String,
    ) : ProcessingTarget
}

/**
 * Read-only summary of a parsed transaction for the status detail. It carries
 * only parsed fields; the raw message text lives in [ProcessingDetail.body].
 */
data class ProcessingTransactionSummary(
    val merchant: String?,
    val amountMinor: Long,
    val currency: String,
    val direction: Direction,
    val occurredOn: LocalDate,
    val occurredTime: LocalTime,
    val reference: String?,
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
    val target: ProcessingTarget,
)

/**
 * Everything the one status detail surface renders. [body] is the original SMS
 * text and must only be displayed here, never in a list, notification, log, or
 * sync payload.
 */
data class ProcessingDetail(
    val target: ProcessingTarget,
    val kind: ProcessingListKind,
    val title: String,
    val supporting: String?,
    val timestamp: Instant,
    val status: String,
    val tone: ProcessingTone,
    val sender: String?,
    val body: String?,
    val transaction: ProcessingTransactionSummary?,
    /** Present only for the review kinds; drives the approve form. */
    val review: ReviewDetail?,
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
 * Read seam for the Sync status screen. Implementations must never expose SMS
 * bodies in list projections; [loadDetail] is the one explicit opt-in.
 */
interface ProcessingStatusStore {
    fun observeCounts(): Flow<ProcessingCounts>

    fun observeList(kind: ProcessingListKind): Flow<List<ProcessingListRow>>

    suspend fun loadDetail(target: ProcessingTarget): ProcessingDetail?
}

/** Room-backed implementation; list projections exclude the SMS body. */
class RoomProcessingStatusStore(
    private val rawSmsDao: RawSmsDao,
    private val reviewDao: ReviewDao,
    private val transactionDao: TransactionDao,
    private val outboxDao: OutboxDao,
    private val reviewQueueStore: ReviewQueueStore,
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
                    target = ProcessingTarget.ReceivedMessage(row.id),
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
                    target = ProcessingTarget.ParsedTransaction(row.id, row.rawSmsId),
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

    override suspend fun loadDetail(target: ProcessingTarget): ProcessingDetail? =
        when (target) {
            is ProcessingTarget.ReceivedMessage -> {
                val raw = rawSmsDao.findById(target.rawSmsId) ?: return null
                val transaction = transactionDao.findByRawSmsId(target.rawSmsId)
                // The Received list is a superset: a message may still be a
                // review item. Use the same state words as the list so opening
                // a row never contradicts the row the user tapped.
                val review = reviewDao.findByRawSmsId(target.rawSmsId)
                detailForRaw(
                    target = target,
                    kind = ProcessingListKind.RECEIVED,
                    sender = raw.sender,
                    body = raw.body,
                    receivedAt = raw.receivedAt,
                    transaction = transaction,
                    status = when {
                        review?.reason == ReviewReason.PARSE_FAILURE -> "Failed"
                        review != null -> "Awaiting review"
                        transaction != null -> "Parsed"
                        else -> "Queued"
                    },
                    tone = when {
                        review?.reason == ReviewReason.PARSE_FAILURE -> ProcessingTone.ERROR
                        review != null -> ProcessingTone.ATTENTION
                        transaction != null -> ProcessingTone.NORMAL
                        else -> ProcessingTone.NEUTRAL
                    },
                    supporting = "Message ${raw.id}",
                )
            }

            is ProcessingTarget.ParsedTransaction -> {
                val transaction = transactionDao.findById(target.transactionId) ?: return null
                val raw = target.rawSmsId?.let { rawSmsDao.findById(it) }
                val outboxState = outboxDao
                    .findByEntity(OutboxEntityType.TRANSACTION, transaction.id)
                    ?.state
                val tone = when (outboxState) {
                    OutboxState.SYNCED -> ProcessingTone.NORMAL
                    OutboxState.PENDING -> ProcessingTone.ATTENTION
                    OutboxState.BLOCKED -> ProcessingTone.ERROR
                    null -> ProcessingTone.NEUTRAL
                }
                ProcessingDetail(
                    target = target,
                    kind = ProcessingListKind.PARSED,
                    title = transaction.merchant?.takeIf { it.isNotBlank() } ?: "Transaction",
                    supporting = "Parse ${transaction.parseStatus.name.lowercase()}",
                    timestamp = transaction.occurredAt,
                    status = statusFor(outboxState),
                    tone = tone,
                    sender = raw?.sender,
                    body = raw?.body,
                    transaction = transaction.toSummary(),
                    review = null,
                )
            }

            is ProcessingTarget.ReviewItem -> {
                val review = reviewQueueStore.loadDetail(target.reviewItemId) ?: return null
                val kind = when (review.item.reason) {
                    ReviewReason.LOW_CONFIDENCE -> ProcessingListKind.AWAITING_REVIEW
                    ReviewReason.PARSE_FAILURE -> ProcessingListKind.FAILED
                }
                ProcessingDetail(
                    target = target,
                    kind = kind,
                    title = review.sender,
                    supporting = "Confidence ${(review.item.confidence * 100).toInt()}%",
                    timestamp = review.receivedAt,
                    status = if (kind == ProcessingListKind.FAILED) "Failed" else "Awaiting review",
                    tone = if (kind == ProcessingListKind.FAILED) {
                        ProcessingTone.ERROR
                    } else {
                        ProcessingTone.ATTENTION
                    },
                    sender = review.sender,
                    body = review.body,
                    transaction = null,
                    review = review,
                )
            }

            is ProcessingTarget.SyncRow -> {
                val outbox = outboxDao.findById(target.outboxId) ?: return null
                val transaction = if (outbox.entityType == OutboxEntityType.TRANSACTION) {
                    transactionDao.findById(outbox.entityId)
                } else {
                    null
                }
                val raw = transaction?.rawSmsId?.let { rawSmsDao.findById(it) }
                val kind = when (outbox.state) {
                    OutboxState.SYNCED -> ProcessingListKind.SYNCED
                    OutboxState.PENDING -> ProcessingListKind.PENDING
                    OutboxState.BLOCKED -> ProcessingListKind.PENDING
                }
                ProcessingDetail(
                    target = target,
                    kind = kind,
                    title = outbox.entityType.displayName,
                    supporting = "ID ${outbox.entityId.take(8)}",
                    timestamp = outbox.createdAt,
                    status = when (outbox.state) {
                        OutboxState.SYNCED -> "Synced"
                        OutboxState.PENDING -> "Pending"
                        OutboxState.BLOCKED -> "Blocked"
                    },
                    tone = when (outbox.state) {
                        OutboxState.SYNCED -> ProcessingTone.NORMAL
                        OutboxState.PENDING -> ProcessingTone.ATTENTION
                        OutboxState.BLOCKED -> ProcessingTone.ERROR
                    },
                    sender = raw?.sender,
                    body = raw?.body,
                    transaction = transaction?.toSummary(),
                    review = null,
                )
            }
        }

    private fun detailForRaw(
        target: ProcessingTarget,
        kind: ProcessingListKind,
        sender: String,
        body: String,
        receivedAt: Instant,
        transaction: com.expensetracker.data.local.TransactionEntity?,
        status: String,
        tone: ProcessingTone,
        supporting: String?,
    ): ProcessingDetail = ProcessingDetail(
        target = target,
        kind = kind,
        title = sender,
        supporting = supporting,
        timestamp = receivedAt,
        status = status,
        tone = tone,
        sender = sender,
        body = body,
        transaction = transaction?.toSummary(),
        review = null,
    )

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
            target = ProcessingTarget.ReviewItem(id),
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
            target = ProcessingTarget.SyncRow(id, entityType, entityId),
        )
    }

    private fun statusFor(outboxState: OutboxState?): String = when (outboxState) {
        OutboxState.SYNCED -> "Synced"
        OutboxState.PENDING -> "Pending sync"
        OutboxState.BLOCKED -> "Blocked"
        null -> "Local"
    }

    private fun com.expensetracker.data.local.TransactionEntity.toSummary() =
        ProcessingTransactionSummary(
            merchant = merchant,
            amountMinor = amountMinor,
            currency = currency,
            direction = direction,
            occurredOn = occurredOn,
            occurredTime = occurredTime,
            reference = reference,
        )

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
