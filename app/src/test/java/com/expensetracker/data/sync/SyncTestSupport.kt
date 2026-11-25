package com.expensetracker.data.sync

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionDraft
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** Shared, synthetic sync fixtures. Never a real bank message or token. */
internal const val SYNC_TEST_TOKEN: String = "sync-token-do-not-log"

internal const val SYNC_TEST_BASE_URL: String = "https://sync.example.test/v1"

internal val SYNC_TEST_NOW: Instant = Instant.parse("2026-11-25T10:00:00Z")

internal fun syncTransaction(
    id: UUID = UUID.randomUUID(),
    amountMinor: Long = 8_721,
    occurredAt: Instant = Instant.parse("2026-11-25T09:02:00Z"),
    merchant: String? = "Flash Technolog",
    reference: String? = null,
): Transaction = syncTransactionDraft(
    id = id,
    amountMinor = amountMinor,
    occurredAt = occurredAt,
    merchant = merchant,
    reference = reference,
).withRawSmsId(rawSmsId = 1L)

internal fun syncTransactionDraft(
    id: UUID = UUID.randomUUID(),
    amountMinor: Long = 8_721,
    occurredAt: Instant = Instant.parse("2026-11-25T09:02:00Z"),
    merchant: String? = "Flash Technolog",
    reference: String? = null,
): TransactionDraft = TransactionDraft(
    id = id,
    bankId = "CIB",
    occurredAt = occurredAt,
    occurredOn = LocalDate.of(2026, 11, 25),
    occurredTime = LocalTime.of(11, 2),
    timePrecision = TimePrecision.EXACT,
    receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
    amountMinor = amountMinor,
    currency = "EGP",
    direction = Direction.DEBIT,
    merchant = merchant,
    merchantNormalized = merchant?.uppercase(),
    category = Category.SHOPPING,
    channel = Channel.CARD,
    instrumentType = InstrumentType.CREDIT_CARD,
    // Present locally but must never be uploaded.
    instrumentLast4 = "4017",
    reference = reference,
    parseStatus = ParseStatus.PARSED,
    confidence = 0.75,
    parserMode = ParserMode.RULES,
    parserVersion = "rules-1.0",
    createdAt = Instant.parse("2026-11-25T09:05:00Z"),
    updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
)

/** Fake sender that records every batch and delegates the response to a lambda. */
internal class RecordingSyncSender(
    private val responder: (List<Transaction>) -> SyncBatchResult = ::acceptAll,
) : SyncBatchSender {

    val batches: MutableList<List<Transaction>> = mutableListOf()

    val callCount: Int get() = batches.size

    override fun normalizeEndpoint(baseUrl: String): SyncEndpointResult =
        SyncEndpointParser.parse(baseUrl)

    override suspend fun send(
        endpoint: SyncEndpoint,
        token: String,
        transactions: List<Transaction>,
    ): SyncBatchResult {
        batches += transactions.toList()
        return responder(transactions)
    }

    private companion object {
        fun acceptAll(transactions: List<Transaction>): SyncBatchResult = SyncBatchResult.Parsed(
            accepted = transactions.map {
                SyncAcceptedItem(clientId = it.id.toString(), serverId = "srv-${it.id}")
            },
            rejected = emptyList(),
        )
    }
}
