package com.expensetracker.ingest

import androidx.room.withTransaction
import com.expensetracker.data.config.BankResolver
import com.expensetracker.data.config.CategoryRulesProvider
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.ProfileResolution
import com.expensetracker.data.repository.RawTransactionPersistResult
import com.expensetracker.data.repository.RejectedMessageRepository
import com.expensetracker.data.repository.ReviewRepository
import com.expensetracker.data.repository.SenderRoute
import com.expensetracker.data.repository.SenderRouteResolver
import com.expensetracker.data.repository.SenderRouteSource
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
 * The wallet is resolved from the two-level sender route (forced override,
 * then the routed group + last-4). A forced wallet is never reassigned by the
 * parsed card suffix.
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
    private val senderRouteResolver: SenderRouteResolver,
    private val settingsRepository: SettingsRepository,
    private val llmParserProvider: LlmParserProvider,
    private val categoryRulesProvider: CategoryRulesProvider,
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

        // Resolve the route again: the sender bindings may have changed since
        // ingestion. A forced wallet wins; otherwise the bank decides the group.
        val route = senderRouteResolver.resolve(raw.sender)
        val bank = resolveBank(route, raw.bankId, raw.sender)
            ?: return SmsProcessResult.ParseFailed(
                rawSmsId = rawSmsId,
                failure = ParseFailure(ParseFailureCode.UNKNOWN_SENDER),
            )

        val settings: ParserSettings = settingsRepository.settings.first()
        val parser: LlmParser? = llmParserProvider.parserFor(settings)
        val pipeline = ParserPipeline(
            llmParser = parser,
            categoryRules = categoryRulesProvider.rules(),
        )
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
                route = route,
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
     * Picks the bank to parse with. A forced wallet or group sender keeps its
     * routed bank even when the raw row carries a different id; an unknown
     * sender falls back to the row's stored bank id (legacy rows).
     */
    private suspend fun resolveBank(
        route: SenderRoute,
        rawBankId: String?,
        sender: String,
    ): com.expensetracker.domain.config.ResolvedBank? {
        val routedBankId = when (route.source) {
            SenderRouteSource.WALLET_OVERRIDE -> route.bank?.id
            SenderRouteSource.GROUP_SENDER -> route.bank?.id
            SenderRouteSource.UNKNOWN -> null
        }
        return bankResolver.resolveById(routedBankId ?: rawBankId, sender)
    }

    /**
     * Wallet resolution for the two-level route.
     *
     * - A forced override wallet is used exactly; the parsed last-4 never
     *   reassigns it.
     * - A routed group matches/creates a wallet by last-4 inside that group.
     * - No last-4 uses the single null-last4 wallet; auto-create on creates an
     *   "Account" wallet, several candidates stay Unassigned.
     * - The legacy bank fallback (no live group) keeps the previous bank-based
     *   behavior for rows whose sender no longer resolves.
     */
    private suspend fun resolveProfile(
        route: SenderRoute,
        bankId: String,
        draft: TransactionDraft,
        autoCreateEnabled: Boolean,
        now: Instant,
    ): ProfileResolution {
        if (route.source == SenderRouteSource.WALLET_OVERRIDE) {
            return ProfileResolution(profile = route.forcedProfile, created = false)
        }

        val groupId = route.group?.id
            ?: return resolveProfileByBank(bankId, draft, autoCreateEnabled, now)

        val last4 = draft.instrumentLast4?.trim()?.takeIf { it.isNotEmpty() }
            ?: return resolveProfileWithoutLast4(groupId, autoCreateEnabled, now)

        return if (autoCreateEnabled) {
            profileRepository.findOrCreateInGroupDetailed(
                groupId = groupId,
                inferredType = draft.instrumentType.toProfileType(),
                last4 = last4,
                now = now,
            )
        } else {
            ProfileResolution(
                profile = profileRepository.findByGroupAndLast4(groupId, last4),
                created = false,
            )
        }
    }

    /** No card suffix: single null-last4 wallet, Account fallback, else Unassigned. */
    private suspend fun resolveProfileWithoutLast4(
        groupId: String,
        autoCreateEnabled: Boolean,
        now: Instant,
    ): ProfileResolution {
        val nullLast4 = profileRepository.listProfilesForGroup(groupId)
            .filter { it.last4 == null }
        return when {
            nullLast4.size == 1 ->
                ProfileResolution(profile = nullLast4.single(), created = false)
            nullLast4.size > 1 ->
                ProfileResolution(profile = null, created = false)
            autoCreateEnabled ->
                profileRepository.findOrCreateAccountInGroup(groupId = groupId, now = now)
            else ->
                ProfileResolution(profile = null, created = false)
        }
    }

    /**
     * Compatibility path for a raw row whose sender no longer has a live group
     * (for example a bank that was deleted or a pre-v4 row). It keeps the
     * previous bank-scoped matching, and no last-4 stays Unassigned.
     */
    private suspend fun resolveProfileByBank(
        bankId: String,
        draft: TransactionDraft,
        autoCreateEnabled: Boolean,
        now: Instant,
    ): ProfileResolution {
        val last4 = draft.instrumentLast4?.trim()?.takeIf { it.isNotEmpty() }
            ?: return ProfileResolution(profile = null, created = false)
        return if (autoCreateEnabled) {
            profileRepository.findOrCreateDetailed(
                bankId = bankId,
                inferredType = draft.instrumentType.toProfileType(),
                last4 = last4,
                now = now,
            )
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
