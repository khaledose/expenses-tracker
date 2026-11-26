package com.expensetracker.notifications

import com.expensetracker.data.notifications.NotificationDedupeStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.model.ParserSettings
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Central notification gate. Every feature task goes through one of the typed
 * `notify*` methods; the coordinator:
 *
 * 1. reads [ParserSettings] and checks the matching per-type toggle;
 * 2. checks notification permission (denied -> no post, no dedupe key consumed);
 * 3. atomically reserves the event identity in [NotificationDedupeStore];
 * 4. builds copy from parsed fields and posts through [Notifier].
 *
 * Budget math, invoice dates, review routing, and auto-created card detection
 * are intentionally absent. T13/T14/T06/T05 own evaluation and call these
 * methods with already-evaluated values.
 */
@Singleton
class NotificationCoordinator @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val dedupeStore: NotificationDedupeStore,
    private val notifier: Notifier,
    private val permissionChecker: NotificationPermissionChecker,
    private val contentFactory: NotificationContentFactory,
) : NewCardNotifier {

    /**
     * Gate + post one event. Returns true only when a notification was handed to
     * the system. A disabled toggle, denied permission, or an already-fired
     * identity returns false without posting.
     */
    suspend fun post(event: NotificationEvent): Boolean {
        return try {
            val settings = settingsRepository.settings.first()
            when {
                !event.isEnabledBy(settings) -> false
                !permissionChecker.isGranted() -> false
                !dedupeStore.tryMarkFired(event.dedupeKey) -> false
                else -> notifier.post(contentFactory.create(event))
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Notification delivery is best-effort and must never break SMS
            // ingestion, review creation, or the daily worker. Storage or
            // platform failures are swallowed without logging any payload.
            false
        }
    }

    suspend fun notifyBudgetNearLimit(
        budgetId: String,
        periodKey: String,
        categoryName: String,
        spentMinor: Long,
        limitMinor: Long,
        currency: String,
    ): Boolean = post(
        NotificationEvent.BudgetNearLimit(
            budgetId = budgetId,
            periodKey = periodKey,
            categoryName = categoryName,
            spentMinor = spentMinor,
            limitMinor = limitMinor,
            currency = currency,
        ),
    )

    suspend fun notifyBudgetExceeded(
        budgetId: String,
        periodKey: String,
        categoryName: String,
        spentMinor: Long,
        limitMinor: Long,
        currency: String,
    ): Boolean = post(
        NotificationEvent.BudgetExceeded(
            budgetId = budgetId,
            periodKey = periodKey,
            categoryName = categoryName,
            spentMinor = spentMinor,
            limitMinor = limitMinor,
            currency = currency,
        ),
    )

    suspend fun notifyInvoiceDue(
        profileId: String,
        profileName: String,
        dueDate: LocalDate,
        daysUntil: Int,
        outstandingMinor: Long? = null,
        currency: String? = null,
    ): Boolean = post(
        NotificationEvent.InvoiceDue(
            profileId = profileId,
            profileName = profileName,
            dueDate = dueDate,
            daysUntil = daysUntil,
            outstandingMinor = outstandingMinor,
            currency = currency,
        ),
    )

    suspend fun notifyReviewAdded(
        reviewItemId: String,
        merchantLabel: String? = null,
        pendingCount: Int = 1,
    ): Boolean = post(
        NotificationEvent.ReviewAdded(
            reviewItemId = reviewItemId,
            merchantLabel = merchantLabel,
            pendingCount = pendingCount,
        ),
    )

    suspend fun notifyParserFailure(
        reviewItemId: String,
        pendingCount: Int = 1,
    ): Boolean = post(
        NotificationEvent.ParserFailure(
            reviewItemId = reviewItemId,
            pendingCount = pendingCount,
        ),
    )

    override suspend fun notifyNewCardDetected(
        profileId: String,
        profileName: String,
        bankName: String?,
    ): Boolean = post(
        NotificationEvent.NewCardDetected(
            profileId = profileId,
            profileName = profileName,
            bankName = bankName,
        ),
    )

    /** Wipes dedupe state; used by Data Management's "delete all data" (T16). */
    suspend fun resetDedupe() {
        dedupeStore.clear()
    }

    private fun NotificationEvent.isEnabledBy(settings: ParserSettings): Boolean = when (this) {
        is NotificationEvent.BudgetNearLimit -> settings.budgetNearLimitEnabled
        is NotificationEvent.BudgetExceeded -> settings.budgetExceededEnabled
        is NotificationEvent.InvoiceDue -> settings.invoiceDueEnabled
        is NotificationEvent.ReviewAdded -> settings.reviewAddedEnabled
        is NotificationEvent.ParserFailure -> settings.parserFailureEnabled
        is NotificationEvent.NewCardDetected -> settings.newCardEnabled
    }
}
