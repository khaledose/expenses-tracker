package com.expensetracker.data.local

import androidx.room.Room
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionOrigin
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import org.robolectric.RuntimeEnvironment

/** Shared v2 test fixtures. No real bank or SMS data. */
internal val TEST_NOW: Instant = Instant.parse("2026-11-25T10:00:00Z")

internal fun seededInMemoryDatabase(
    now: Instant = TEST_NOW,
    seed: Boolean = true,
    queryExecutor: java.util.concurrent.Executor? = null,
    transactionExecutor: java.util.concurrent.Executor? = null,
): ExpensesDatabase {
    val builder = Room.inMemoryDatabaseBuilder(
        RuntimeEnvironment.getApplication(),
        ExpensesDatabase::class.java,
    )
        .allowMainThreadQueries()
    if (queryExecutor != null) builder.setQueryExecutor(queryExecutor)
    if (transactionExecutor != null) builder.setTransactionExecutor(transactionExecutor)
    val database = builder.build()
    if (seed) {
        DatabaseSeeder.seed(database.openHelper.writableDatabase, now.toEpochMilli())
    }
    return database
}

/**
 * Explicit Cash wallet for tests that need one. Fresh installs deliberately
 * seed the Cash group with zero wallets, so tests must opt in.
 */
internal fun testCashProfile(
    id: String = "profile-cash-test",
    name: String = "Cash",
    now: Instant = TEST_NOW,
): ProfileEntity = ProfileEntity(
    id = id,
    groupId = SeedData.CASH_PROFILE_GROUP_ID,
    type = ProfileType.CASH,
    name = name,
    bankId = null,
    last4 = null,
    billingStartDay = null,
    billingCycleDays = null,
    autoCreated = false,
    needsSetup = false,
    createdAt = now,
    updatedAt = now,
)

internal fun rawSmsEntity(
    fingerprint: String = UUID.randomUUID().toString(),
    sender: String = "CIB",
    bankId: String? = "CIB",
): RawSmsEntity = RawSmsEntity(
    fingerprint = fingerprint,
    sender = sender,
    body = "synthetic body",
    receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
    subscriptionId = null,
    bankId = bankId,
)

internal fun testTransaction(
    id: UUID = UUID.randomUUID(),
    rawSmsId: Long? = null,
    bankId: String? = "CIB",
    profileId: String? = null,
    category: Category = Category.SHOPPING,
    categoryId: String? = null,
    instrumentType: InstrumentType = InstrumentType.CREDIT_CARD,
    instrumentLast4: String? = "4017",
    origin: TransactionOrigin = TransactionOrigin.SMS,
    notes: String? = null,
    amountMinor: Long = 8721,
): TransactionEntity = TransactionEntity(
    id = id.toString(),
    rawSmsId = rawSmsId,
    bankId = bankId,
    profileId = profileId,
    occurredAt = Instant.parse("2026-11-25T09:02:00Z"),
    occurredOn = LocalDate.of(2026, 11, 25),
    occurredTime = LocalTime.of(11, 2),
    timePrecision = TimePrecision.EXACT,
    receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
    amountMinor = amountMinor,
    currency = "EGP",
    direction = Direction.DEBIT,
    merchant = "Flash Technolog",
    merchantNormalized = "FLASH TECHNOLOG",
    category = category,
    categoryId = categoryId,
    channel = Channel.CARD,
    instrumentType = instrumentType,
    instrumentLast4 = instrumentLast4,
    reference = null,
    parseStatus = ParseStatus.PARSED,
    confidence = 0.9,
    parserMode = ParserMode.RULES,
    parserVersion = "rules-1",
    llmProvider = null,
    llmModel = null,
    promptVersion = null,
    serverId = null,
    origin = origin,
    notes = notes,
    createdAt = Instant.parse("2026-11-25T09:05:00Z"),
    updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
)
