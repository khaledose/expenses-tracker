package com.expensetracker.data.sync

import com.expensetracker.data.secret.SecretStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxItem
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.Transaction
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex

/**
 * Drains `PENDING` outbox rows through [SyncBatchSender].
 *
 * Ordering is strict and repeated every run: bootstrap missing parent rows,
 * then CATEGORY -> PROFILE -> TRANSACTION. A transaction whose profile or
 * category is still `PENDING` is not attempted; the parent gets the chance to
 * sync first. A permanently `BLOCKED` parent blocks the dependent transaction
 * with `PARENT_BLOCKED` instead of deadlocking the queue forever (a later
 * parent edit re-queues the dependents through [SyncOutboxWriter]).
 *
 * Per-item semantics are unchanged from the transaction-only engine:
 * - 2xx accepted marks SYNCED and stores a transaction serverId;
 * - 409 = already accepted;
 * - 400/422 splits the batch and retries each item once;
 * - 401/403 pauses the run without touching rows;
 * - 429/5xx/timeout/network stop the run and WorkManager backs off;
 * - `lastError` only ever holds a short sanitized code.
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

        // First launch/upgrade: the seeded categories and Cash profile may have
        // no outbox rows yet. Insert PENDING rows only where none exists, so a
        // transaction is never the first thing the server hears about.
        store.ensureParentRowsExist(clock())

        var batchesSent = 0
        for (type in OutboxEntityType.SYNC_ORDER) {
            while (batchesSent < maxBatchesPerRun) {
                val pending = store.pendingOutbox(
                    now = clock(),
                    limit = scanLimit(type),
                    entityType = type,
                )
                if (pending.isEmpty()) break

                val entries = prepare(type, pending)
                if (entries.isEmpty()) break

                batchesSent++
                when (val outcome = sendBatch(endpoint, token, type, entries, allowSplit = true)) {
                    BatchOutcome.Continue -> Unit
                    is BatchOutcome.Stop -> return outcome.result
                }
            }
        }

        val dueRemaining = store.duePendingCount(clock()) > 0
        return if (batchesSent >= maxBatchesPerRun && dueRemaining) {
            SyncRunResult.HasMore
        } else {
            SyncRunResult.Completed
        }
    }

    /**
     * Resolve rows to sendable entries. Missing entities and blocked parents
     * are transitioned to `BLOCKED`; parents that are still pending are left
     * alone. The returned list is already capped at [MAX_BATCH_SIZE].
     */
    private suspend fun prepare(
        type: OutboxEntityType,
        pending: List<OutboxItem>,
    ): List<BatchEntry> {
        val entries = ArrayList<BatchEntry>(minOf(pending.size, MAX_BATCH_SIZE))
        for (item in pending) {
            if (entries.size >= MAX_BATCH_SIZE) break
            when (type) {
                OutboxEntityType.CATEGORY -> {
                    val category = store.findCategory(item.entityId)
                    if (category == null) {
                        store.markBlocked(item, CODE_LOCAL_CATEGORY_MISSING)
                    } else {
                        entries += BatchEntry.CategoryEntry(item, category)
                    }
                }

                OutboxEntityType.PROFILE -> {
                    val profile = store.findProfile(item.entityId)
                    if (profile == null) {
                        store.markBlocked(item, CODE_LOCAL_PROFILE_MISSING)
                    } else {
                        entries += BatchEntry.ProfileEntry(item, profile)
                    }
                }

                OutboxEntityType.TRANSACTION -> {
                    val id = runCatching { UUID.fromString(item.entityId) }.getOrNull()
                    val transaction = id?.let { store.findTransaction(it) }
                    if (transaction == null) {
                        store.markBlocked(item, CODE_LOCAL_TRANSACTION_MISSING)
                    } else {
                        when (val verdict = parentVerdict(transaction)) {
                            ParentVerdict.Ready ->
                                entries += BatchEntry.TransactionEntry(item, transaction)

                            ParentVerdict.Wait -> Unit

                            ParentVerdict.Blocked ->
                                store.markBlocked(item, CODE_PARENT_BLOCKED)
                        }
                    }
                }
            }
        }
        return entries
    }

    /**
     * A transaction may only be sent when neither of its parents is waiting.
     * A missing outbox row means the parent was already synced (or predates
     * the multi-entity queue), so it is safe to send.
     */
    private suspend fun parentVerdict(transaction: Transaction): ParentVerdict {
        val category = transaction.categoryId?.let {
            store.outboxFor(OutboxEntityType.CATEGORY, it)
        }
        val profile = transaction.profileId?.let {
            store.outboxFor(OutboxEntityType.PROFILE, it)
        }
        if (category?.state == OutboxState.BLOCKED || profile?.state == OutboxState.BLOCKED) {
            return ParentVerdict.Blocked
        }
        if (category?.state == OutboxState.PENDING || profile?.state == OutboxState.PENDING) {
            return ParentVerdict.Wait
        }
        return ParentVerdict.Ready
    }

    private fun scanLimit(type: OutboxEntityType): Int = when (type) {
        // Transactions may be waiting on a parent at the head of the queue;
        // scan further so a newer sendable row is not starved.
        OutboxEntityType.TRANSACTION -> MAX_BATCH_SIZE * WAITING_SCAN_FACTOR
        OutboxEntityType.CATEGORY,
        OutboxEntityType.PROFILE,
        -> MAX_BATCH_SIZE
    }

    private suspend fun sendBatch(
        endpoint: SyncEndpoint,
        token: String,
        type: OutboxEntityType,
        batch: List<BatchEntry>,
        allowSplit: Boolean,
    ): BatchOutcome {
        val result = when (type) {
            OutboxEntityType.TRANSACTION -> sender.sendTransactions(
                endpoint,
                token,
                batch.map { (it as BatchEntry.TransactionEntry).transaction },
            )

            OutboxEntityType.PROFILE -> sender.sendProfiles(
                endpoint,
                token,
                batch.map { (it as BatchEntry.ProfileEntry).profile },
            )

            OutboxEntityType.CATEGORY -> sender.sendCategories(
                endpoint,
                token,
                batch.map { (it as BatchEntry.CategoryEntry).category },
            )
        }
        return when (result) {
            is SyncBatchResult.Parsed -> {
                applyItemResults(batch, result)
                BatchOutcome.Continue
            }

            SyncBatchResult.Conflict -> {
                // The server already accepted this clientId set.
                val now = clock()
                batch.forEach { entry ->
                    store.markSynced(entry.outbox, serverId = null, now = now)
                }
                BatchOutcome.Continue
            }

            SyncBatchResult.AuthFailure -> BatchOutcome.Stop(SyncRunResult.AuthFailure)

            is SyncBatchResult.WholeBatchRejected -> {
                if (allowSplit && batch.size > 1) {
                    splitBatch(endpoint, token, type, batch)
                } else {
                    batch.forEach { entry ->
                        store.markBlocked(entry.outbox, "HTTP_${result.statusCode}")
                    }
                    BatchOutcome.Continue
                }
            }

            is SyncBatchResult.RateLimited -> {
                val retryAt = clock().plusSeconds(
                    rateLimitDelaySeconds(result.retryAfterSeconds),
                )
                batch.forEach { entry ->
                    store.markRetry(entry.outbox, CODE_HTTP_429, retryAt)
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
        type: OutboxEntityType,
        batch: List<BatchEntry>,
    ): BatchOutcome {
        for (entry in batch) {
            val single = sendSingle(endpoint, token, type, entry)
            when (single) {
                is SyncBatchResult.Parsed -> applyItemResults(listOf(entry), single)

                SyncBatchResult.Conflict -> store.markSynced(
                    entry.outbox,
                    serverId = null,
                    now = clock(),
                )

                is SyncBatchResult.WholeBatchRejected -> store.markBlocked(
                    entry.outbox,
                    "HTTP_${single.statusCode}",
                )

                SyncBatchResult.AuthFailure -> return BatchOutcome.Stop(SyncRunResult.AuthFailure)

                is SyncBatchResult.RateLimited -> {
                    store.markRetry(
                        entry.outbox,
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

    private suspend fun sendSingle(
        endpoint: SyncEndpoint,
        token: String,
        type: OutboxEntityType,
        entry: BatchEntry,
    ): SyncBatchResult = when (entry) {
        is BatchEntry.TransactionEntry ->
            sender.sendTransactions(endpoint, token, listOf(entry.transaction))

        is BatchEntry.ProfileEntry -> sender.sendProfiles(endpoint, token, listOf(entry.profile))

        is BatchEntry.CategoryEntry ->
            sender.sendCategories(endpoint, token, listOf(entry.category))
    }

    private suspend fun applyItemResults(
        batch: List<BatchEntry>,
        result: SyncBatchResult.Parsed,
    ) {
        val accepted = result.accepted.associateBy { it.clientId }
        val rejected = result.rejected.associateBy { it.clientId }
        val now = clock()

        batch.forEach { entry ->
            val clientId = entry.clientId
            val acceptedItem = accepted[clientId]
            val rejectedItem = rejected[clientId]

            when {
                acceptedItem != null -> store.markSynced(
                    item = entry.outbox,
                    serverId = acceptedItem.serverId,
                    now = now,
                )

                rejectedItem != null ->
                    if (rejectedItem.retryable) {
                        store.markRetry(
                            entry.outbox,
                            sanitizeErrorCode(rejectedItem.code),
                            retryAt(now, entry.outbox.attemptCount),
                        )
                    } else {
                        store.markBlocked(
                            entry.outbox,
                            sanitizeErrorCode(rejectedItem.code),
                        )
                    }

                else -> store.markRetry(
                    entry.outbox,
                    CODE_NO_RESULT,
                    retryAt(now, entry.outbox.attemptCount),
                )
            }
        }
    }

    private fun retryAt(now: Instant, attemptCount: Int): Instant =
        now.plusSeconds(itemRetryDelaySeconds(attemptCount))

    private sealed interface ParentVerdict {
        data object Ready : ParentVerdict

        data object Wait : ParentVerdict

        data object Blocked : ParentVerdict
    }

    private sealed interface BatchEntry {
        val outbox: OutboxItem

        val clientId: String

        data class TransactionEntry(
            override val outbox: OutboxItem,
            val transaction: Transaction,
        ) : BatchEntry {
            override val clientId: String get() = transaction.id.toString()
        }

        data class ProfileEntry(
            override val outbox: OutboxItem,
            val profile: Profile,
        ) : BatchEntry {
            override val clientId: String get() = profile.id
        }

        data class CategoryEntry(
            override val outbox: OutboxItem,
            val category: CategoryRecord,
        ) : BatchEntry {
            override val clientId: String get() = category.id
        }
    }

    private sealed interface BatchOutcome {
        data object Continue : BatchOutcome

        data class Stop(val result: SyncRunResult) : BatchOutcome
    }

    companion object {
        /** Batch size cap; the server treats each item independently. */
        const val MAX_BATCH_SIZE: Int = 50

        /** Batches per worker run before returning [SyncRunResult.HasMore]. */
        const val DEFAULT_MAX_BATCHES_PER_RUN: Int = 5

        /** How far past the batch size a waiting transaction row is looked for. */
        const val WAITING_SCAN_FACTOR: Int = 4

        const val CODE_LOCAL_TRANSACTION_MISSING: String = "LOCAL_TRANSACTION_MISSING"
        const val CODE_LOCAL_PROFILE_MISSING: String = "LOCAL_PROFILE_MISSING"
        const val CODE_LOCAL_CATEGORY_MISSING: String = "LOCAL_CATEGORY_MISSING"

        /**
         * The dependent transaction references a profile/category whose own
         * outbox row is permanently `BLOCKED`. Blocking the child (instead of
         * sending a dangling reference or retrying forever) keeps the queue
         * moving; a parent edit re-queues it.
         */
        const val CODE_PARENT_BLOCKED: String = "PARENT_BLOCKED"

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
