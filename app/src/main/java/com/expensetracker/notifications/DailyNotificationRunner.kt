package com.expensetracker.notifications

import com.expensetracker.data.settings.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Testable body of [DailyNotificationWorker]: checks `dailyCheckEnabled`, then
 * runs every bound [DailyNotificationEvaluator] with a single "today" value.
 *
 * The worker itself only maps exceptions to WorkManager results; this class has
 * no Android dependencies so the enable/disable and evaluator fan-out branches
 * are covered by fast JVM tests.
 */
@Singleton
class DailyNotificationRunner @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val evaluators: Set<@JvmSuppressWildcards DailyNotificationEvaluator>,
    private val dateProvider: NotificationDateProvider,
) {

    /**
     * Returns true when evaluation ran, false when the user disabled the daily
     * check. Evaluators are run in no guaranteed order because they are
     * independent domains (budgets vs invoices).
     */
    suspend fun run(): Boolean {
        val settings = settingsRepository.settings.first()
        if (!settings.dailyCheckEnabled) return false
        val today = dateProvider.today()
        evaluators.forEach { evaluator -> evaluator.evaluate(today) }
        return true
    }
}
