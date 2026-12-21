package com.expensetracker.data.repository

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.room.withTransaction
import com.expensetracker.data.local.DatabaseSeeder
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.notifications.NotificationDedupeStore
import com.expensetracker.data.secret.SecretStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.notifications.DailyNotificationScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject

/** Result of a successful "delete all data" reset. */
data class DataResetResult(
    val completedAt: Instant,
    /** Number of lookup rows re-seeded after the wipe (categories, senders, cash). */
    val seeded: Boolean,
)

/**
 * "Delete all data" behind a seam so the ViewModel can be tested with a fake
 * while the real implementation owns the destructive sequence.
 */
interface DataReset {
    suspend fun resetAllData(now: Instant): DataResetResult
}

/**
 * Wipes local user data and restores the same safe defaults a fresh install has.
 *
 * What is removed:
 * - every Room row (raw SMS, transactions, review items, rejected hashes,
 *   outbox, budgets, notification dedupe events, profiles, profile groups,
 *   profile sender overrides, merchants, categories, banks);
 * - every non-secret preference (parser, sync URL, toggles, thresholds);
 * - the API key and sync token. The database passphrase is deliberately kept:
 *   deleting it would make the encrypted file unreadable instead of empty;
 * - the notification dedupe identities;
 * - pending one-time sync work and the daily "run now" job.
 *
 * What is kept:
 * - the downloaded local model. It lives in shared Downloads storage, is not
 *   user data, and deleting it would only force a multi-gigabyte re-download.
 *   The Parser page owns its own "Delete model" action.
 *
 * What is restored:
 * - the installed bank list, every seeded category, the Cash group (with no
 *   wallet), and one BANK group per installed bank, with the same stable ids
 *   the seeder uses on first launch;
 * - the periodic sync safety net and the daily notification check, because
 *   their settings return to the enabled defaults.
 */
class DefaultDataReset @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: ExpensesDatabase,
    private val settingsRepository: SettingsRepository,
    private val secretStore: SecretStore,
    private val dedupeStore: NotificationDedupeStore,
    private val syncScheduler: SyncScheduler,
    private val dailyNotificationScheduler: DailyNotificationScheduler,
) : DataReset {

    override suspend fun resetAllData(now: Instant): DataResetResult {
        // Cancelling first means an in-flight sync cannot enqueue new work from
        // rows this wipe is about to delete.
        syncScheduler.cancelAll()
        dailyNotificationScheduler.cancel()

        // clearAllTables removes every row - including profile_groups,
        // profile_sender_overrides, and merchants - but keeps the schema and
        // the SQLCipher key, so the app still opens normally after the reset.
        database.clearAllTables()
        database.withTransaction {
            DatabaseSeeder.seed(database.openHelper.writableDatabase, now.toEpochMilli())
        }

        settingsRepository.clearAllSettings()
        secretStore.setRemoteLlmApiKey(null)
        secretStore.setSyncToken(null)
        // The downloaded model is intentionally kept: it is not user data and
        // lives outside the wiped database/settings.
        dedupeStore.clear()

        // Re-arm the durable defaults: the periodic sync safety net and the
        // daily notification check both default to enabled.
        syncScheduler.ensurePeriodic()
        dailyNotificationScheduler.ensureScheduled(enabled = true)

        // Remove any notification already in the shade so it cannot deep-link
        // to a row that no longer exists.
        runCatching { NotificationManagerCompat.from(context).cancelAll() }

        return DataResetResult(completedAt = now, seeded = true)
    }
}
