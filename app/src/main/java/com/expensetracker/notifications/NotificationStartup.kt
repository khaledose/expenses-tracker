package com.expensetracker.notifications

import android.content.Context
import com.expensetracker.data.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Process-start notification setup:
 *
 * - creates the channels immediately (idempotent, no permission needed);
 * - observes `dailyCheckEnabled` and schedules or cancels the unique daily
 *   worker. Observing rather than reading once means the T16 toggle takes
 *   effect without a restart.
 *
 * This keeps [com.expensetracker.ExpensesTrackerApp] to one call. The scope is
 * application-lifetime and intentionally never cancelled.
 */
@Singleton
class NotificationStartup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val scheduler: DailyNotificationScheduler,
    private val settingsRepository: SettingsRepository,
) {

    /** Test seam: replace with a deterministic dispatcher in tests. */
    internal var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        NotificationChannels.createAll(context)
        scope.launch {
            settingsRepository.settings
                .map { settings -> settings.dailyCheckEnabled }
                .distinctUntilChanged()
                .collect { enabled -> scheduler.ensureScheduled(enabled) }
        }
    }
}
