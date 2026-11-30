package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.local.RejectedMessageDao
import com.expensetracker.data.local.RejectedMessageEntity
import com.expensetracker.data.local.ReviewDao
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.ReviewMessageHash
import com.expensetracker.domain.model.ReviewParsedDraft
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionDraft
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.domain.parse.ParserVersions
import java.time.Instant
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

/** Outcome of approving one review item. */
sealed interface ReviewApprovalResult {

    data class Approved(val transactionId: UUID) : ReviewApprovalResult

    /** The raw row already has a transaction (a racing or repeated tap). */
    data class AlreadyApproved(val transactionId: UUID) : ReviewApprovalResult

    /** The review row no longer exists (already approved, rejected, or purged). */
    data object ReviewItemMissing : ReviewApprovalResult

    /** The linked raw SMS row disappeared; approval cannot preserve provenance. */
    data object RawSmsMissing : ReviewApprovalResult
}

/** Outcome of rejecting one review item. */
sealed interface ReviewRejectionResult {

    data class Rejected(val messageHash: String) : ReviewRejectionResult

    data object ReviewItemMissing : ReviewRejectionResult
}

/**
 * The approve/reject seam used by the review detail screen. Keeping it an
 * interface lets Compose and ViewModel tests use a deterministic fake.
 */
interface ReviewApprovalGateway {

    suspend fun approve(
        reviewItemId: String,
        edit: TransactionEdit,
        now: Instant = Instant.now(),
    ): ReviewApprovalResult

    suspend fun reject(
        reviewItemId: String,
        now: Instant = Instant.now(),
    ): ReviewRejectionResult
}

/**
 * Durable review decisions.
 *
 * Approve creates exactly one transaction plus its PENDING outbox row, links it
 * to the original raw SMS, keeps the parser provenance from the stored
 * snapshot, and marks the row PARSED with confidence 1.0 / origin SMS. The
 * review row is deleted in the same database transaction, so a double tap can
 * never create a second transaction.
 *
 * Reject stores SHA-256(sender + "\n" + body), then deletes both the review row
 * and the raw SMS row. There is deliberately no read API for rejected rows.
 */
@Singleton
class ReviewApprovalService @Inject constructor(
    private val database: ExpensesDatabase,
    private val transactionRepository: TransactionRepository,
    private val reviewDao: ReviewDao,
    private val rejectedMessageDao: RejectedMessageDao,
    private val rawSmsDao: RawSmsDao,
    private val transactionDao: TransactionDao,
    private val profileRepository: ProfileRepository,
    private val categoryRepository: CategoryRepository,
    private val settingsRepository: SettingsRepository,
    private val syncScheduler: SyncScheduler,
    private val merchantLearningService: MerchantLearningService,
) : ReviewApprovalGateway {

    override suspend fun approve(
        reviewItemId: String,
        edit: TransactionEdit,
        now: Instant,
    ): ReviewApprovalResult {
        val autoCreateEnabled = settingsRepository.settings.first().autoCreateEnabled

        val outcome = database.withTransaction {
            val item = reviewDao.findById(reviewItemId)
                ?: return@withTransaction ReviewApprovalResult.ReviewItemMissing
            val raw = rawSmsDao.findById(item.rawSmsId)
                ?: return@withTransaction ReviewApprovalResult.RawSmsMissing

            transactionDao.findByRawSmsId(item.rawSmsId)?.let { existing ->
                reviewDao.deleteById(reviewItemId)
                return@withTransaction ReviewApprovalResult.AlreadyApproved(
                    UUID.fromString(existing.id),
                )
            }

            val snapshot = ReviewParsedDraft.decode(item.parsedJson)
            val categoryId = edit.categoryId ?: categoryRepository.resolve(edit.category)?.id
            val profile = resolveProfile(
                bankId = raw.bankId ?: snapshot?.bankId,
                instrumentType = edit.instrumentType,
                last4 = edit.instrumentLast4,
                autoCreateEnabled = autoCreateEnabled,
                now = now,
            )

            val draft = buildTransactionDraft(
                rawBankId = raw.bankId,
                rawReceivedAt = raw.receivedAt,
                parsed = snapshot,
                edit = edit,
                profileId = profile?.id,
                categoryId = categoryId,
                now = now,
            )

            when (val persisted = transactionRepository.persistTransactionForRaw(
                rawSmsId = item.rawSmsId,
                transaction = draft,
                now = now,
                categoryMode = MerchantCategoryMode.EXPLICIT,
            )) {
                is RawTransactionPersistResult.Inserted -> {
                    reviewDao.deleteById(reviewItemId)
                    // The human just confirmed a category: remember it against the
                    // merchant so the next SMS from the same merchant files itself.
                    merchantLearningService.rememberFromTransaction(
                        transactionId = persisted.transactionId.toString(),
                        now = now,
                    )
                    ReviewApprovalResult.Approved(persisted.transactionId)
                }

                is RawTransactionPersistResult.AlreadyExists -> {
                    reviewDao.deleteById(reviewItemId)
                    ReviewApprovalResult.AlreadyApproved(persisted.transactionId)
                }

                RawTransactionPersistResult.RawSmsMissing ->
                    ReviewApprovalResult.RawSmsMissing
            }
        }

        if (outcome is ReviewApprovalResult.Approved) {
            try {
                syncScheduler.scheduleNow()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // The outbox row is durable; the periodic worker retries it.
            }
        }
        return outcome
    }

    override suspend fun reject(
        reviewItemId: String,
        now: Instant,
    ): ReviewRejectionResult = database.withTransaction {
        val item = reviewDao.findById(reviewItemId)
            ?: return@withTransaction ReviewRejectionResult.ReviewItemMissing
        val raw = rawSmsDao.findById(item.rawSmsId)
            ?: return@withTransaction ReviewRejectionResult.ReviewItemMissing

        val hash = ReviewMessageHash.compute(raw.sender, raw.body)
        rejectedMessageDao.insert(
            RejectedMessageEntity(
                id = UUID.randomUUID().toString(),
                messageHash = hash,
                createdAt = now,
            ),
        )
        // Deleting the raw row cascades the review row; delete explicitly so
        // the invariant does not depend on foreign-key enforcement settings.
        reviewDao.deleteById(reviewItemId)
        rawSmsDao.deleteById(item.rawSmsId)
        ReviewRejectionResult.Rejected(hash)
    }

    private suspend fun resolveProfile(
        bankId: String?,
        instrumentType: InstrumentType,
        last4: String?,
        autoCreateEnabled: Boolean,
        now: Instant,
    ): com.expensetracker.domain.model.Profile? {
        val trimmedLast4 = last4?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (autoCreateEnabled) {
            profileRepository.findOrCreateForBank(
                bankId = bankId,
                inferredType = instrumentType.toProfileType(),
                last4 = trimmedLast4,
                now = now,
            )
        } else {
            profileRepository.findByBankAndLast4(bankId, trimmedLast4)
        }
    }

    private fun buildTransactionDraft(
        rawBankId: String?,
        rawReceivedAt: Instant,
        parsed: ReviewParsedDraft?,
        edit: TransactionEdit,
        profileId: String?,
        categoryId: String?,
        now: Instant,
    ): TransactionDraft {
        val merchant = edit.merchant
            ?.trim()
            ?.replace(WHITESPACE, " ")
            ?.takeIf { it.isNotEmpty() }
        val occurredTime = edit.occurredTime.withNano(0)
        return TransactionDraft(
            id = UUID.randomUUID(),
            bankId = rawBankId ?: parsed?.bankId,
            profileId = profileId,
            occurredAt = ZonedDateTime.of(
                edit.occurredOn,
                occurredTime,
                TransactionFilter.BANK_LOCAL_ZONE,
            ).toInstant(),
            occurredOn = edit.occurredOn,
            occurredTime = occurredTime,
            timePrecision = TimePrecision.EXACT,
            receivedAt = rawReceivedAt,
            amountMinor = edit.amountMinor,
            currency = edit.currency.trim().uppercase(Locale.ROOT),
            direction = edit.direction,
            merchant = merchant,
            merchantNormalized = merchant?.uppercase(Locale.ROOT),
            category = edit.category,
            categoryId = categoryId,
            channel = parsed?.let {
                runCatching { Channel.valueOf(it.channel) }.getOrNull()
            } ?: Channel.CARD,
            instrumentType = edit.instrumentType,
            instrumentLast4 = edit.instrumentLast4?.trim()?.takeIf { it.isNotEmpty() },
            reference = edit.reference?.trim()?.takeIf { it.isNotEmpty() },
            // A human supplied these values: the row is fully parsed even when
            // the original parse had failed.
            parseStatus = ParseStatus.PARSED,
            confidence = 1.0,
            parserMode = parsed?.parserMode?.let { runCatching { ParserMode.valueOf(it) }.getOrNull() }
                ?: ParserMode.RULES,
            parserVersion = parsed?.parserVersion ?: ParserVersions.RULES,
            llmProvider = parsed?.llmProvider,
            llmModel = parsed?.llmModel,
            promptVersion = parsed?.promptVersion,
            origin = TransactionOrigin.SMS,
            notes = null,
            createdAt = now,
            updatedAt = now,
        )
    }

    private fun InstrumentType.toProfileType(): ProfileType = when (this) {
        InstrumentType.CREDIT_CARD -> ProfileType.CREDIT
        InstrumentType.DEBIT_CARD -> ProfileType.DEBIT
        InstrumentType.ACCOUNT -> ProfileType.UNSPECIFIED
    }

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}
