package com.expensetracker.data.local

import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Merchant
import com.expensetracker.domain.model.NotificationEvent
import com.expensetracker.domain.model.OutboxItem
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileSenderOverride
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.domain.model.RejectedMessage
import com.expensetracker.domain.model.ReviewItem
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionDraft
import com.expensetracker.domain.model.TransactionListItem
import java.util.UUID

fun RawSmsDraft.toEntity(): RawSmsEntity = RawSmsEntity(
    fingerprint = fingerprint,
    sender = sender,
    body = body,
    receivedAt = receivedAt,
    subscriptionId = subscriptionId,
    bankId = bankId,
)

fun RawSmsEntity.toDraft(): RawSmsDraft = RawSmsDraft(
    fingerprint = fingerprint,
    sender = sender,
    body = body,
    receivedAt = receivedAt,
    subscriptionId = subscriptionId,
    bankId = bankId,
)

fun Transaction.toEntity(): TransactionEntity = TransactionEntity(
    id = id.toString(),
    rawSmsId = rawSmsId,
    bankId = bankId,
    profileId = profileId,
    occurredAt = occurredAt,
    occurredOn = occurredOn,
    occurredTime = occurredTime,
    timePrecision = timePrecision,
    receivedAt = receivedAt,
    amountMinor = amountMinor,
    currency = currency,
    direction = direction,
    merchant = merchant,
    merchantNormalized = merchantNormalized,
    merchantId = merchantId,
    category = category,
    categoryId = categoryId,
    channel = channel,
    instrumentType = instrumentType,
    instrumentLast4 = instrumentLast4,
    reference = reference,
    parseStatus = parseStatus,
    confidence = confidence,
    parserMode = parserMode,
    parserVersion = parserVersion,
    llmProvider = llmProvider,
    llmModel = llmModel,
    promptVersion = promptVersion,
    serverId = serverId,
    origin = origin,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun TransactionDraft.toEntity(rawSmsId: Long): TransactionEntity =
    toEntityWithRawSmsId(rawSmsId)

/**
 * Manual rows have no raw SMS link. Kept as a separate overload so ingestion
 * code cannot accidentally pass a null id where provenance is expected.
 */
fun TransactionDraft.toEntity(): TransactionEntity = toEntityWithRawSmsId(null)

private fun TransactionDraft.toEntityWithRawSmsId(rawSmsId: Long?): TransactionEntity =
    TransactionEntity(
        id = id.toString(),
        rawSmsId = rawSmsId,
        bankId = bankId,
        profileId = profileId,
        occurredAt = occurredAt,
        occurredOn = occurredOn,
        occurredTime = occurredTime,
        timePrecision = timePrecision,
        receivedAt = receivedAt,
        amountMinor = amountMinor,
        currency = currency,
        direction = direction,
        merchant = merchant,
        merchantNormalized = merchantNormalized,
        merchantId = merchantId,
        category = category,
        categoryId = categoryId,
        channel = channel,
        instrumentType = instrumentType,
        instrumentLast4 = instrumentLast4,
        reference = reference,
        parseStatus = parseStatus,
        confidence = confidence,
        parserMode = parserMode,
        parserVersion = parserVersion,
        llmProvider = llmProvider,
        llmModel = llmModel,
        promptVersion = promptVersion,
        serverId = null,
        origin = origin,
        notes = notes,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

fun TransactionEntity.toDomain(): Transaction = Transaction(
    id = UUID.fromString(id),
    rawSmsId = rawSmsId,
    bankId = bankId,
    profileId = profileId,
    occurredAt = occurredAt,
    occurredOn = occurredOn,
    occurredTime = occurredTime,
    timePrecision = timePrecision,
    receivedAt = receivedAt,
    amountMinor = amountMinor,
    currency = currency,
    direction = direction,
    merchant = merchant,
    merchantNormalized = merchantNormalized,
    merchantId = merchantId,
    category = category,
    categoryId = categoryId,
    channel = channel,
    instrumentType = instrumentType,
    instrumentLast4 = instrumentLast4,
    reference = reference,
    parseStatus = parseStatus,
    confidence = confidence,
    parserMode = parserMode,
    parserVersion = parserVersion,
    llmProvider = llmProvider,
    llmModel = llmModel,
    promptVersion = promptVersion,
    serverId = serverId,
    origin = origin,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun TransactionWithSyncRow.toDomain(): TransactionListItem = TransactionListItem(
    transaction = transaction.toDomain(),
    sender = sender,
    syncState = syncState,
    syncAttemptCount = syncAttemptCount ?: 0,
    syncLastError = syncLastError,
    syncNextAttemptAt = syncNextAttemptAt,
    profileName = profileName,
    categoryName = categoryName,
    merchantName = merchantName,
    merchantAlias = merchantAlias,
)

fun OutboxEntity.toDomain(): OutboxItem = OutboxItem(
    id = id,
    entityType = entityType,
    entityId = entityId,
    state = state,
    attemptCount = attemptCount,
    lastError = lastError,
    nextAttemptAt = nextAttemptAt,
    createdAt = createdAt,
)

fun BankEntity.toDomain(): Bank = Bank(
    id = id,
    name = name,
    autoCreated = autoCreated,
    needsSetup = needsSetup,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun Bank.toEntity(): BankEntity = BankEntity(
    id = id,
    name = name,
    autoCreated = autoCreated,
    needsSetup = needsSetup,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun BankSenderEntity.toDomain(): BankSender = BankSender(
    id = id,
    bankId = bankId,
    sender = sender,
    normalizedSender = normalizedSender,
)

fun BankSender.toEntity(): BankSenderEntity = BankSenderEntity(
    id = id,
    bankId = bankId,
    sender = sender,
    normalizedSender = normalizedSender,
)

fun ProfileGroupEntity.toDomain(): ProfileGroup = ProfileGroup(
    id = id,
    type = type,
    name = name,
    bankId = bankId,
    autoCreated = autoCreated,
    needsSetup = needsSetup,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun ProfileGroup.toEntity(): ProfileGroupEntity = ProfileGroupEntity(
    id = id,
    type = type,
    name = name,
    bankId = bankId,
    autoCreated = autoCreated,
    needsSetup = needsSetup,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun ProfileSenderOverrideEntity.toDomain(): ProfileSenderOverride = ProfileSenderOverride(
    id = id,
    profileId = profileId,
    sender = sender,
    normalizedSender = normalizedSender,
)

fun ProfileSenderOverride.toEntity(): ProfileSenderOverrideEntity = ProfileSenderOverrideEntity(
    id = id,
    profileId = profileId,
    sender = sender,
    normalizedSender = normalizedSender,
)

fun MerchantEntity.toDomain(): Merchant = Merchant(
    id = id,
    name = name,
    normalizedName = normalizedName,
    alias = alias,
    categoryId = categoryId,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun Merchant.toEntity(): MerchantEntity = MerchantEntity(
    id = id,
    name = name,
    normalizedName = normalizedName,
    alias = alias,
    categoryId = categoryId,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun ProfileEntity.toDomain(): Profile = Profile(
    id = id,
    groupId = groupId,
    type = type,
    name = name,
    bankId = bankId,
    last4 = last4,
    billingStartDay = billingStartDay,
    billingCycleDays = billingCycleDays,
    autoCreated = autoCreated,
    needsSetup = needsSetup,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun Profile.toEntity(): ProfileEntity = ProfileEntity(
    id = id,
    groupId = groupId,
    type = type,
    name = name,
    bankId = bankId,
    last4 = last4,
    billingStartDay = billingStartDay,
    billingCycleDays = billingCycleDays,
    // Legacy columns stay null for every new or edited row.
    closingDate = null,
    dueDate = null,
    autoCreated = autoCreated,
    needsSetup = needsSetup,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun CategoryEntity.toDomain(): CategoryRecord = CategoryRecord(
    id = id,
    systemKey = systemKey,
    name = name,
    icon = icon,
    color = color,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun CategoryRecord.toEntity(): CategoryEntity = CategoryEntity(
    id = id,
    systemKey = systemKey,
    name = name,
    icon = icon,
    color = color,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun ReviewItemEntity.toDomain(): ReviewItem = ReviewItem(
    id = id,
    rawSmsId = rawSmsId,
    reason = reason,
    confidence = confidence,
    parsedJson = parsedJson,
    createdAt = createdAt,
)

fun ReviewItem.toEntity(): ReviewItemEntity = ReviewItemEntity(
    id = id,
    rawSmsId = rawSmsId,
    reason = reason,
    confidence = confidence,
    parsedJson = parsedJson,
    createdAt = createdAt,
)

fun RejectedMessageEntity.toDomain(): RejectedMessage = RejectedMessage(
    id = id,
    messageHash = messageHash,
    createdAt = createdAt,
)

fun RejectedMessage.toEntity(): RejectedMessageEntity = RejectedMessageEntity(
    id = id,
    messageHash = messageHash,
    createdAt = createdAt,
)

fun BudgetEntity.toDomain(): Budget = Budget(
    id = id,
    categoryId = categoryId,
    amountMinor = amountMinor,
    currency = currency,
    periodType = periodType,
    intervalDays = intervalDays,
    startDate = startDate,
    endDate = endDate,
    thresholdPercent = thresholdPercent,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun Budget.toEntity(): BudgetEntity = BudgetEntity(
    id = id,
    categoryId = categoryId,
    amountMinor = amountMinor,
    currency = currency,
    periodType = periodType,
    intervalDays = intervalDays,
    startDate = startDate,
    endDate = endDate,
    thresholdPercent = thresholdPercent,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun NotificationEventEntity.toDomain(): NotificationEvent = NotificationEvent(
    key = key,
    firedAt = firedAt,
)

fun NotificationEvent.toEntity(): NotificationEventEntity = NotificationEventEntity(
    key = key,
    firedAt = firedAt,
)
