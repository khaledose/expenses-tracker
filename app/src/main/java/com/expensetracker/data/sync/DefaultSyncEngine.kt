package com.expensetracker.data.sync

import com.expensetracker.data.secret.SecretStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.model.OutboxItem
import com.expensetracker.domain.model.Transaction
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex

/**
 * Drains `PENDING` outbox rows through [SyncBatchSender].
 *
 * Invariants:
 * - one run at a time ([Mutex]); a concurrent caller returns [SyncRunResult.Completed]
 *   because the active run already owns the queue;
 * - a blank base URL or token never issues a request;
 * - per-item results are the only way a row leaves `PENDING`;
 * - transient batch failures leave rows untouched and return
 *   [SyncRunResult.Transient] so WorkManager backs off;
 * - `409` is success because the server upserts on `clientId`;
 * - `400`/`422` splits the batch and retries each item once, so one bad
 *   transaction cannot block the rest;
 * - everything persisted in `lastError` is a short, sanitized code.
 */
class DefaultSyncEngine(
    private val store: SyncStore,
    private val settingsRepository: SettingsRepository,
    private val secretStore: SecretStore,
    private val sender: SyncBatchSender,
    private val clock: () -> Instant = { Instant.now() },
    private val maxBatchesPerRun: Int = DEFAULT_MAX_BATCHES_PER_RUN,
) : SyncEngine {

    private val mutex = Mutex()

    override suspend fun syncOnce(): SyncRunResult {
        if (!mutex.tryLock()) return SyncRunResult.Completed
        return try {
            drain()
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun drain(): SyncRunResult {
        val settings = settingsRepository.settings.first()
        val endpoint = when (val parsed = sender.normalizeEndpoint(settings.syncBaseUrl)) {
            is SyncEndpointResult.Invalid -> return SyncRunResult.NotConfigured
            is SyncEndpointResult.Valid -> parsed.endpoint
        }

        val token = secretStore.syncToken()?.trim().orEmpty()
        if (token.isEmpty()) return SyncRunResult.NotConfigured

        repeat(maxBatchesPerRun) {
            val now = clock()
            val pending = store.pendingOutbox(now, MAX_BATCH_SIZE)
            if (pending.isEmpty()) return SyncRunResult.Completed

            val batch = ArrayList<BatchEntry>(pending.size)
            pending.forEach { item ->
                val transaction = store.findTransaction(item.transactionId)
                if (transaction == null) {
                    // Defensive: the foreign key cascade should have removed the
                    // outbox row. Never leave an unsatisfiable row in PENDING.
                    store.markBlocked(item.transactionId, CODE_LOCAL_TRANSACTION_MISSING)
                } else {
                    batch += BatchEntry(outbox = item, transaction = transaction)
                }
            }
            if (batch.isEmpty()) return@repeat

            when (val outcome = sendBatch(endpoint, token, batch, allowSplit = true)) {
                BatchOutcome.Continue -> Unit
                is BatchOutcome.Stop -> return outcome.result
            }
        }

        return if (store.pendingOutbox(clock(), 1).isEmpty()) {
            SyncRunResult.Completed
        } else {
            SyncRunResult.HasMore
        }
    }

    private suspend fun sendBatch(
        endpoint: SyncEndpoint,
        token: String,
        batch: List<BatchEntry>,
        allowSplit: Boolean,
    ): BatchOutcome {
        val result = sender.send(endpoint, token, batch.map { it.transaction })
        return when (result) {
            is SyncBatchResult.Parsed -> {
                applyItemResults(batch, result)
                BatchOutcome.Continue
            }

            SyncBatchResult.Conflict -> {
                // The server already accepted this clientId set.
                val now = clock()
                batch.forEach { entry ->
                    store.markSynced(entry.outbox.transactionId, serverId = null, now = now)
                }
                BatchOutcome.Continue
            }

            SyncBatchResult.AuthFailure -> BatchOutcome.Stop(SyncRunResult.AuthFailure)

            is SyncBatchResult.WholeBatchRejected -> {
                if (allowSplit && batch.size > 1) {
                    splitBatch(endpoint, token, batch)
                } else {
                    batch.forEach { entry ->
                        store.markBlocked(
                            entry.outbox.transactionId,
                            "HTTP_${result.statusCode}",
                        )
                    }
                    BatchOutcome.Continue
                }
            }

            is SyncBatchResult.RateLimited -> {
                val retryAt = clock().plusSeconds(
                    rateLimitDelaySeconds(result.retryAfterSeconds),
                )
                batch.forEach { entry ->
                    store.markRetry(
                        entry.outbox.transactionId,
                        CODE_HTTP_429,
                        retryAt,
                    )
                }
                BatchOutcome.Stop(SyncRunResult.Transient)
            }

            is SyncBatchResult.ServerFailure,
            is SyncBatchResult.UnexpectedStatus,
            SyncBatchResult.MalformedResponse,
            SyncBatchResult.Timeout,
            SyncBatchResult.NetworkFailure,
            -> BatchOutcome.Stop(SyncRunResult.Transient)
        }
    }

    /**
     * Whole-batch 400/422 means at least one item is unprocessable. Retry each
     * item in its own request exactly once: accepted items are stored normally,
     * an item the server rejects again is blocked, and a transport failure
     * stops the split (the untouched rows stay PENDING).
     */
    private suspend fun splitBatch(
        endpoint: SyncEndpoint,
        token: String,
        batch: List<BatchEntry>,
    ): BatchOutcome {
        for (entry in batch) {
            val single = sender.send(endpoint, token, listOf(entry.transaction))
            when (single) {
                is SyncBatchResult.Parsed -> applyItemResults(listOf(entry), single)

                SyncBatchResult.Conflict -> store.markSynced(
                    entry.outbox.transactionId,
                    serverId = null,
                    now = clock(),
                )

                is SyncBatchResult.WholeBatchRejected -> store.markBlocked(
                    entry.outbox.transactionId,
                    "HTTP_${single.statusCode}",
                )

                SyncBatchResult.AuthFailure -> return BatchOutcome.Stop(SyncRunResult.AuthFailure)

                is SyncBatchResult.RateLimited -> {
                    store.markRetry(
                        entry.outbox.transactionId,
                        CODE_HTTP_429,
                        clock().plusSeconds(rateLimitDelaySeconds(single.retryAfterSeconds)),
                    )
                    return BatchOutcome.Stop(SyncRunResult.Transient)
                }

                is SyncBatchResult.ServerFailure,
                is SyncBatchResult.UnexpectedStatus,
                SyncBatchResult.MalformedResponse,
                SyncBatchResult.Timeout,
                SyncBatchResult.NetworkFailure,
                -> return BatchOutcome.Stop(SyncRunResult.Transient)
            }
        }
        return BatchOutcome.Continue
    }

    private suspend fun applyItemResults(
        batch: List<BatchEntry>,
        result: SyncBatchResult.Parsed,
    ) {
        val accepted = result.accepted.associateBy { it.clientId }
        val rejected = result.rejected.associateBy { it.clientId }
        val now = clock()

        batch.forEach { entry ->
            val clientId = entry.transaction.id.toString()
            val acceptedItem = accepted[clientId]
            val rejectedItem = rejected[clientId]

            when {
                acceptedItem != null -> store.markSynced(
                    transactionId = entry.outbox.transactionId,
                    serverId = acceptedItem.serverId,
                    now = now,
                )

                rejectedItem != null ->
                    if (rejectedItem.retryable) {
                        store.markRetry(
                            entry.outbox.transactionId,
                            sanitizeErrorCode(rejectedItem.code),
                            retryAt(now, entry.outbox.attemptCount),
                        )
                    } else {
                        store.markBlocked(
                            entry.outbox.transactionId,
                            sanitizeErrorCode(rejectedItem.code),
                        )
                    }

                else -> store.markRetry(
                    entry.outbox.transactionId,
                    CODE_NO_RESULT,
                    retryAt(now, entry.outbox.attemptCount),
                )
            }
        }
    }

    private fun retryAt(now: Instant, attemptCount: Int): Instant =
        now.plusSeconds(itemRetryDelaySeconds(attemptCount))

    private data class BatchEntry(
        val outbox: OutboxItem,
        val transaction: Transaction,
    )

    private sealed interface BatchOutcome {
        data object Continue : BatchOutcome

        data class Stop(val result: SyncRunResult) : BatchOutcome
    }

    companion object {
        /** Batch size cap; the server treats each item independently. */
        const val MAX_BATCH_SIZE: Int = 50

        /** Batches per worker run before returning [SyncRunResult.HasMore]. */
        const val DEFAULT_MAX_BATCHES_PER_RUN: Int = 5

        const val CODE_LOCAL_TRANSACTION_MISSING: String = "LOCAL_TRANSACTION_MISSING"
        const val CODE_NO_RESULT: String = "NO_RESULT"
        const val CODE_HTTP_429: String = "HTTP_429"

        private const val BASE_RETRY_SECONDS: Long = 60
        private const val MAX_RETRY_SECONDS: Long = 3_600
        private const val DEFAULT_RATE_LIMIT_SECONDS: Long = 60
        private const val MAX_RATE_LIMIT_SECONDS: Long = 1_800
        private const val MAX_ERROR_CODE_LENGTH: Int = 64

        /** 60 s, 120 s, 240 s, ... capped at one hour. */
        internal fun itemRetryDelaySeconds(attemptCount: Int): Long {
            val exponent = attemptCount.coerceIn(0, 10)
            return (BASE_RETRY_SECONDS shl exponent).coerceAtMost(MAX_RETRY_SECONDS)
        }

        /** Honors `Retry-After` but never sleeps longer than 30 minutes. */
        internal fun rateLimitDelaySeconds(retryAfterSeconds: Long?): Long =
            (retryAfterSeconds ?: DEFAULT_RATE_LIMIT_SECONDS)
                .coerceIn(1, MAX_RATE_LIMIT_SECONDS)

        /**
         * Server codes are persisted in `lastError` and may later reach a log or
         * the setup screen. Keep only a short identifier-shaped string.
         */
        internal fun sanitizeErrorCode(raw: String?): String {
            val cleaned = raw
                ?.trim()
                ?.take(MAX_ERROR_CODE_LENGTH)
                ?.map { character ->
                    if (character.isLetterOrDigit() || character in "_-.:") character else '_'
                }
                ?.joinToString("")
                .orEmpty()
            return cleaned.takeIf { it.isNotBlank() } ?: SyncBatchClient.CODE_UNKNOWN
        }
    }
}
