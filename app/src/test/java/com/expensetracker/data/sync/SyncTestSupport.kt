package com.expensetracker.data.sync

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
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
    bankId: String? = "CIB",
    profileId: String? = "profile-cib-primary",
    categoryId: String? = "category-shopping",
    origin: com.expensetracker.domain.model.TransactionOrigin =
        com.expensetracker.domain.model.TransactionOrigin.SMS,
    notes: String? = null,
): Transaction = syncTransactionDraft(
    id = id,
    amountMinor = amountMinor,
    occurredAt = occurredAt,
    merchant = merchant,
    reference = reference,
    bankId = bankId,
    profileId = profileId,
    categoryId = categoryId,
    origin = origin,
    notes = notes,
).withRawSmsId(rawSmsId = 1L)

internal fun syncTransactionDraft(
    id: UUID = UUID.randomUUID(),
    amountMinor: Long = 8_721,
    occurredAt: Instant = Instant.parse("2026-11-25T09:02:00Z"),
    merchant: String? = "Flash Technolog",
    reference: String? = null,
    bankId: String? = "CIB",
    profileId: String? = "profile-cib-primary",
    categoryId: String? = "category-shopping",
    origin: com.expensetracker.domain.model.TransactionOrigin =
        com.expensetracker.domain.model.TransactionOrigin.SMS,
    notes: String? = null,
): TransactionDraft = TransactionDraft(
    id = id,
    bankId = bankId,
    profileId = profileId,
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
    categoryId = categoryId,
    channel = Channel.CARD,
    instrumentType = InstrumentType.CREDIT_CARD,
    // Present locally but must never be uploaded.
    instrumentLast4 = "4017",
    reference = reference,
    parseStatus = ParseStatus.PARSED,
    confidence = 0.75,
    parserMode = ParserMode.RULES,
    parserVersion = "rules-1.0",
    origin = origin,
    notes = notes,
    createdAt = Instant.parse("2026-11-25T09:05:00Z"),
    updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
)

internal fun syncProfile(
    id: String = "profile-cib-primary",
    type: ProfileType = ProfileType.CREDIT,
    name: String = "CIB",
    bankId: String? = "CIB",
    last4: String? = "4017",
    deletedAt: Instant? = null,
): Profile = Profile(
    id = id,
    groupId = if (bankId == null) "profile-group-cash" else "profile-group-bank-$bankId",
    type = type,
    name = name,
    bankId = bankId,
    last4 = last4,
    billingStartDay = null,
    billingCycleDays = null,
    autoCreated = false,
    needsSetup = false,
    createdAt = Instant.parse("2026-11-01T00:00:00Z"),
    updatedAt = Instant.parse("2026-11-20T00:00:00Z"),
    deletedAt = deletedAt,
)

internal fun syncCategory(
    id: String = "category-shopping",
    name: String = "Shopping",
    icon: String = "shopping",
    color: String = "#7A5C00",
    deletedAt: Instant? = null,
): CategoryRecord = CategoryRecord(
    id = id,
    systemKey = "SHOPPING",
    name = name,
    icon = icon,
    color = color,
    createdAt = Instant.parse("2026-11-01T00:00:00Z"),
    updatedAt = Instant.parse("2026-11-20T00:00:00Z"),
    deletedAt = deletedAt,
)

/**
 * Fake sender that records every batch per entity kind and delegates each
 * response to a lambda. [callOrder] records the endpoint order so tests can
 * assert categories -> profiles -> transactions.
 */
internal class RecordingSyncSender(
    private val profileResponder: (List<Profile>) -> SyncBatchResult = ::acceptProfiles,
    private val categoryResponder: (List<CategoryRecord>) -> SyncBatchResult = ::acceptCategories,
    private val transactionResponder: (List<Transaction>) -> SyncBatchResult =
        ::acceptTransactions,
) : SyncBatchSender {

    val batches: MutableList<List<Transaction>> = mutableListOf()
    val profileBatches: MutableList<List<Profile>> = mutableListOf()
    val categoryBatches: MutableList<List<CategoryRecord>> = mutableListOf()
    val callOrder: MutableList<OutboxEntityType> = mutableListOf()

    val callCount: Int get() = batches.size
    val totalCalls: Int get() = callOrder.size

    override fun normalizeEndpoint(baseUrl: String): SyncEndpointResult =
        SyncEndpointParser.parse(baseUrl)

    override suspend fun sendTransactions(
        endpoint: SyncEndpoint,
        token: String,
        transactions: List<Transaction>,
    ): SyncBatchResult {
        callOrder += OutboxEntityType.TRANSACTION
        batches += transactions.toList()
        return transactionResponder(transactions)
    }

    override suspend fun sendProfiles(
        endpoint: SyncEndpoint,
        token: String,
        profiles: List<Profile>,
    ): SyncBatchResult {
        callOrder += OutboxEntityType.PROFILE
        profileBatches += profiles.toList()
        return profileResponder(profiles)
    }

    override suspend fun sendCategories(
        endpoint: SyncEndpoint,
        token: String,
        categories: List<CategoryRecord>,
    ): SyncBatchResult {
        callOrder += OutboxEntityType.CATEGORY
        categoryBatches += categories.toList()
        return categoryResponder(categories)
    }

    private companion object {
        fun acceptTransactions(transactions: List<Transaction>): SyncBatchResult =
            SyncBatchResult.Parsed(
                accepted = transactions.map {
                    SyncAcceptedItem(clientId = it.id.toString(), serverId = "srv-${it.id}")
                },
                rejected = emptyList(),
            )

        fun acceptProfiles(profiles: List<Profile>): SyncBatchResult = SyncBatchResult.Parsed(
            accepted = profiles.map { SyncAcceptedItem(clientId = it.id, serverId = null) },
            rejected = emptyList(),
        )

        fun acceptCategories(categories: List<CategoryRecord>): SyncBatchResult =
            SyncBatchResult.Parsed(
                accepted = categories.map {
                    SyncAcceptedItem(clientId = it.id, serverId = null)
                },
                rejected = emptyList(),
            )
    }
}
