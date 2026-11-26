package com.expensetracker.notifications

import java.time.LocalDate
import javax.inject.Inject

/**
 * One daily evaluation pass. T13 (budgets) and T14 (invoice reminders) add
 * implementations with `@Binds @IntoSet` modules; the worker runs every bound
 * evaluator once per daily tick.
 *
 * Evaluators must be idempotent: the coordinator dedupes, so repeating an
 * evaluation on the same day is safe. [today] is supplied from
 * [NotificationDateProvider] so date math is testable without changing the
 * device clock.
 */
fun interface DailyNotificationEvaluator {
    suspend fun evaluate(today: LocalDate)
}

/**
 * Default evaluator installed by T08. It does nothing; it exists so the Hilt
 * multibinding set is non-empty before T13/T14 bind their evaluators.
 */
class NoOpDailyNotificationEvaluator @Inject constructor() :
    DailyNotificationEvaluator {
    override suspend fun evaluate(today: LocalDate) = Unit
}
