package com.expensetracker.data.local

import com.expensetracker.domain.model.OutboxItem
import com.expensetracker.domain.model.RawSmsDraft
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
    category = category,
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
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun TransactionDraft.toEntity(rawSmsId: Long): TransactionEntity =
    withRawSmsId(rawSmsId).toEntity()

fun TransactionEntity.toDomain(): Transaction = Transaction(
    id = UUID.fromString(id),
    rawSmsId = rawSmsId,
    bankId = bankId,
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
    category = category,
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
)

fun OutboxEntity.toDomain(): OutboxItem = OutboxItem(
    id = id,
    transactionId = UUID.fromString(transactionId),
    state = state,
    attemptCount = attemptCount,
    lastError = lastError,
    nextAttemptAt = nextAttemptAt,
    createdAt = createdAt,
)
