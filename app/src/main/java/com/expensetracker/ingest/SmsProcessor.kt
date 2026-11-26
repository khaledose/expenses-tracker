package com.expensetracker.ingest

import androidx.room.withTransaction
import com.expensetracker.data.config.BankResolver
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.ProfileResolution
import com.expensetracker.data.repository.RawTransactionPersistResult
import com.expensetracker.data.repository.RejectedMessageRepository
import com.expensetracker.data.repository.ReviewRepository
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.events.ProfileCreatedEvent
import com.expensetracker.domain.events.ProfileEventSink
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.ReviewItem
import com.expensetracker.domain.model.ReviewMessageHash
import com.expensetracker.domain.model.ReviewParsedDraft
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.domain.model.TransactionDraft
import com.expensetracker.domain.parse.ParseFailure
import com.expensetracker.domain.parse.ParseFailureCode
import com.expensetracker.domain.parse.ParseInput
import com.expensetracker.domain.parse.ParserPipeline
import com.expensetracker.domain.parse.llm.LlmParser
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Testable processing use case behind [ProcessSmsWorker].
 *
 * Rules remain authoritative: a missing or failing LLM simply produces a
 * rule-only result. After parsing, the outcome is routed by confidence:
 *
 * - no draft for a recognised financial message -> PARSE_FAILURE review item;
 * - draft below the user threshold -> LOW_CONFIDENCE review item with the
 *   parsed fields stored as a body-free snapshot;
 * - draft at/above the threshold -> transaction + outbox exactly as before.
 *
 * A rejected-message hash is checked before parsing, so a rejected delivery is
 * skipped and its freshly stored raw row is removed. Unknown senders and
 * non-financial messages never enter review. Database failures are deliberately
 * allowed to propagate so the worker can return `Result.retry()`.
 */
interface SmsProcessor {
    suspend fun process(rawSmsId: Long): SmsProcessResult
}

@Singleton
class DefaultSmsProcessor @Inject constructor(
    private val database: ExpensesDatabase,
    private val repository: TransactionRepository,
    private val bankResolver: BankResolver,
    private val settingsRepository: SettingsRepository,
    private val llmParserProvider: LlmParserProvider,
    private val syncScheduler: SyncScheduler,
    private val profileRepository: ProfileRepository,
    private val categoryRepository: CategoryRepository,
    private val reviewRepository: ReviewRepository,
    private val rejectedMessageRepository: RejectedMessageRepository,
    private val rawSmsDao: RawSmsDao,
    private val profileEventSink: ProfileEventSink,
    private val reviewEventSink: ReviewEventSink,
) : SmsProcessor {

    override suspend fun process(rawSmsId: Long): SmsProcessResult {
        val raw = repository.findRawSms(rawSmsId)
            ?: return SmsProcessResult.RawSmsMissing(rawSmsId)

        repository.findTransactionForRawSms(rawSmsId)?.let { existing ->
            return SmsProcessResult.AlreadyProcessed(
                rawSmsId = rawSmsId,
                transactionId = existing.id,
            )
        }

        // Rejected tombstones win before any parsing or bank work. The raw row
        // is deleted so a rejected body is not retained.
        val messageHash = ReviewMessageHash.compute(raw.sender, raw.body)
        if (rejectedMessageRepository.exists(messageHash)) {
            rawSmsDao.deleteById(rawSmsId)
            return SmsProcessResult.SkippedRejected(rawSmsId)
        }

        reviewRepository.findByRawSmsId(rawSmsId)?.let { existing ->
            return SmsProcessResult.QueuedForReview(
                rawSmsId = rawSmsId,
                reviewItemId = existing.id,
                reason = existing.reason,
            )
        }

        val bank = bankResolver.resolveById(raw.bankId, raw.sender)
            ?: return SmsProcessResult.ParseFailed(
                rawSmsId = rawSmsId,
                failure = ParseFailure(ParseFailureCode.UNKNOWN_SENDER),
            )

        val settings: ParserSettings = settingsRepository.settings.first()
        val parser: LlmParser? = llmParserProvider.parserFor(settings)
        val pipeline = ParserPipeline(parser)
        val now = Instant.now()

        val parsed = pipeline.parse(
            input = ParseInput(
                sender = raw.sender,
                body = raw.body,
                receivedAt = raw.receivedAt,
                bank = bank.parseProfile,
            ),
            now = now,
        )
        val draft = parsed.draft
        if (draft == null) {
            val item = queueForReview(
                rawSmsId = rawSmsId,
                reason = ReviewReason.PARSE_FAILURE,
                confidence = 0.0,
                parsedJson = null,
                now = now,
            )
            notifyParserFailure(item)
            return SmsProcessResult.QueuedForReview(
                rawSmsId = rawSmsId,
                reviewItemId = item.id,
                reason = item.reason,
            )
        }

        if (draft.confidence < settings.confidenceThreshold) {
            val item = queueForReview(
                rawSmsId = rawSmsId,
                reason = ReviewReason.LOW_CONFIDENCE,
                confidence = draft.confidence,
                parsedJson = ReviewParsedDraft.encode(draft),
                now = now,
            )
            notifyReviewAdded(item = item, merchantLabel = draft.merchant)
            return SmsProcessResult.QueuedForReview(
                rawSmsId = rawSmsId,
                reviewItemId = item.id,
                reason = item.reason,
            )
        }

        val categoryId = categoryRepository.resolve(draft.category)?.id

        // Profile creation and transaction persistence share one transaction.
        val (persisted, resolution) = database.withTransaction {
            val profileResolution = resolveProfile(
                bankId = bank.id,
                draft = draft,
                autoCreateEnabled = settings.autoCreateEnabled,
                now = now,
            )
            val stamped = draft.copy(
                profileId = profileResolution.profile?.id,
                categoryId = categoryId,
            )
            repository.persistTransactionForRaw(rawSmsId, stamped, now) to profileResolution
        }

        return when (persisted) {
            is RawTransactionPersistResult.Inserted -> {
                val profile = resolution.profile
                if (resolution.created && profile != null) {
                    // Best effort: a notification sink must never turn a
                    // committed transaction into a worker retry.
                    try {
                        profileEventSink.onProfileCreated(
                            ProfileCreatedEvent(
                                profileId = profile.id,
                                bankId = bank.id,
                                bankName = bank.displayName,
                                profileName = profile.name,
                                autoCreatedBank = bank.autoCreated,
                            ),
                        )
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        // Notification delivery is T08's concern.
                    }
                }
                syncScheduler.scheduleNow()
                SmsProcessResult.Persisted(rawSmsId, persisted.transactionId)
            }

            is RawTransactionPersistResult.AlreadyExists ->
                SmsProcessResult.AlreadyProcessed(rawSmsId, persisted.transactionId)

            RawTransactionPersistResult.RawSmsMissing ->
                SmsProcessResult.RawSmsMissing(rawSmsId)
        }
    }

    /**
     * Inserts one review row or returns the existing row for this raw SMS. The
     * unique `rawSmsId` index makes concurrent workers idempotent.
     */
    private suspend fun queueForReview(
        rawSmsId: Long,
        reason: ReviewReason,
        confidence: Double,
        parsedJson: String?,
        now: Instant,
    ): ReviewItem {
        val candidate = ReviewItem(
            id = UUID.randomUUID().toString(),
            rawSmsId = rawSmsId,
            reason = reason,
            confidence = confidence,
            parsedJson = parsedJson,
            createdAt = now,
        )
        if (reviewRepository.insert(candidate)) return candidate
        return requireNotNull(reviewRepository.findByRawSmsId(rawSmsId)) {
            "Review insert conflicted without an existing row"
        }
    }

    private suspend fun notifyReviewAdded(item: ReviewItem, merchantLabel: String?) {
        val pendingCount = pendingReviewCount()
        try {
            reviewEventSink.onReviewAdded(
                ReviewAddedEvent(
                    reviewItemId = item.id,
                    merchantLabel = merchantLabel,
                    pendingCount = pendingCount,
                ),
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Review routing is already durable; notification is best effort.
        }
    }

    private suspend fun notifyParserFailure(item: ReviewItem) {
        val pendingCount = pendingReviewCount()
        try {
            reviewEventSink.onParserFailure(
                ParserFailureEvent(
                    reviewItemId = item.id,
                    pendingCount = pendingCount,
                ),
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Review routing is already durable; notification is best effort.
        }
    }

    private suspend fun pendingReviewCount(): Int = try {
        reviewRepository.count()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        1
    }

    /**
     * Auto-create on: match a live card/account or create it. Auto-create off:
     * only an existing live profile is used; anything else stays Unassigned.
     * No last-4 always means Unassigned.
     */
    private suspend fun resolveProfile(
        bankId: String,
        draft: TransactionDraft,
        autoCreateEnabled: Boolean,
        now: Instant,
    ): ProfileResolution {
        val last4 = draft.instrumentLast4 ?: return ProfileResolution(null, created = false)
        val inferredType = draft.instrumentType.toProfileType()
        return if (autoCreateEnabled) {
            profileRepository.findOrCreateDetailed(bankId, inferredType, last4, now)
        } else {
            ProfileResolution(
                profile = profileRepository.findByBankAndLast4(bankId, last4),
                created = false,
            )
        }
    }

    private fun InstrumentType.toProfileType(): ProfileType = when (this) {
        InstrumentType.CREDIT_CARD -> ProfileType.CREDIT
        InstrumentType.DEBIT_CARD -> ProfileType.DEBIT
        InstrumentType.ACCOUNT -> ProfileType.UNSPECIFIED
    }
}
