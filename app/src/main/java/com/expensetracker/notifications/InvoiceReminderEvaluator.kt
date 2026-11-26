package com.expensetracker.notifications

import com.expensetracker.data.repository.InvoiceRepository
import com.expensetracker.domain.billing.InvoiceSchedule
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Emits the 3-day and 1-day credit-card invoice reminders.
 *
 * This class owns only the schedule decision: which card, which due date, and
 * which offset. [NotificationCoordinator] owns the invoice toggle, permission,
 * dedupe key (profile + due date + offset), and notification copy. Re-running
 * the pass on the same day therefore posts nothing new.
 *
 * A credit profile without both billing days is skipped; the Transactions
 * filter exposes a setup prompt instead. Non-credit profiles are never
 * evaluated.
 */
@Singleton
class InvoiceReminderEvaluator @Inject constructor(
    private val invoiceRepository: InvoiceRepository,
    private val coordinator: NotificationCoordinator,
) {

    /** Evaluates every stored profile; used by the daily notification worker. */
    suspend fun evaluateAll(today: LocalDate) {
        invoiceRepository.listProfiles().forEach { profile ->
            if (!profile.isCredit || !profile.hasBillingDays) return@forEach
            val reminder = InvoiceSchedule.reminderFor(
                closingDay = profile.closingDay,
                dueDay = profile.dueDay,
                today = today,
            ) ?: return@forEach
            coordinator.notifyInvoiceDue(
                profileId = profile.id,
                profileName = profile.name,
                dueDate = reminder.cycle.dueDate,
                daysUntil = reminder.daysUntil,
            )
        }
    }
}

/**
 * T08 [DailyNotificationEvaluator] binding for invoices. The worker passes one
 * "today" value to every bound evaluator; this one adds no timer or dedupe of
 * its own.
 */
class DailyInvoiceReminderEvaluator @Inject constructor(
    private val evaluator: InvoiceReminderEvaluator,
) : DailyNotificationEvaluator {

    override suspend fun evaluate(today: LocalDate) {
        evaluator.evaluateAll(today)
    }
}
