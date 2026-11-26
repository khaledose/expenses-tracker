package com.expensetracker.data.notifications

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Dedupe storage for posted notifications, keyed by [NotificationEvent.dedupeKey]
 * (for example budget + period + kind, or profile + due date + offset).
 *
 * [tryMarkFired] is the atomic primitive the coordinator uses: it returns
 * `false` when the identity was already fired, and only then does the coordinator
 * post. A new period produces a new key and is therefore allowed through.
 *
 * This deliberately uses DataStore instead of a Room table so the notification
 * infrastructure does not depend on the v2 schema landing first.
 */
interface NotificationDedupeStore {

    /** True if [identity] already fired and should not be posted again. */
    suspend fun isFired(identity: String): Boolean

    /** Atomically marks [identity], returning false if it was already fired. */
    suspend fun tryMarkFired(identity: String): Boolean

    /** Clears all fired identities (used by "delete all data", T16). */
    suspend fun clear()
}

@Singleton
class DataStoreNotificationDedupeStore @Inject constructor(
    @NotificationDedupeDataStore private val dataStore: DataStore<Preferences>,
) : NotificationDedupeStore {

    /**
     * Test seam, following [com.expensetracker.data.sync.ConnectivityMonitor]'s
     * pattern. Production uses the system UTC clock; tests install a fixed clock
     * to exercise retention.
     */
    internal var clock: Clock = Clock.systemUTC()

    override suspend fun isFired(identity: String): Boolean =
        readEntries().any { it.identity == identity }

    override suspend fun tryMarkFired(identity: String): Boolean {
        var marked = false
        dataStore.edit { preferences ->
            val entries = decodeAll(preferences)
            if (entries.none { it.identity == identity }) {
                val now = clock.millis()
                val cutoff = now - RETENTION_MILLIS
                val kept = (entries + Entry(timestampMillis = now, identity = identity))
                    .filter { it.timestampMillis >= cutoff }
                    .sortedByDescending { it.timestampMillis }
                    .take(MAX_ENTRIES)
                preferences[KEY_ENTRIES] = kept.map(::encode).toSet()
                marked = true
            }
        }
        return marked
    }

    override suspend fun clear() {
        dataStore.edit { preferences -> preferences.remove(KEY_ENTRIES) }
    }

    private suspend fun readEntries(): List<Entry> = try {
        decodeAll(dataStore.data.first())
    } catch (_: IOException) {
        emptyList()
    }

    private fun decodeAll(preferences: Preferences): List<Entry> =
        preferences[KEY_ENTRIES].orEmpty().mapNotNull(::decode)

    private fun decode(raw: String): Entry? {
        val separator = raw.indexOf(SEPARATOR)
        if (separator <= 0) return null
        val timestamp = raw.substring(0, separator).toLongOrNull() ?: return null
        val identity = raw.substring(separator + 1)
        if (identity.isBlank()) return null
        return Entry(timestampMillis = timestamp, identity = identity)
    }

    private fun encode(entry: Entry): String =
        "${entry.timestampMillis}$SEPARATOR${entry.identity}"

    private data class Entry(val timestampMillis: Long, val identity: String)

    private companion object {
        val KEY_ENTRIES = stringSetPreferencesKey("fired_notification_identities")
        const val SEPARATOR = ':'
        const val MAX_ENTRIES = 512
        const val RETENTION_DAYS = 90L
        const val RETENTION_MILLIS = RETENTION_DAYS * 24L * 60L * 60L * 1000L
    }
}

/**
 * Qualifier for the dedicated dedupe preferences file, kept separate from the
 * general settings DataStore so clearing settings cannot accidentally resurrect
 * old notifications (and vice versa).
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class NotificationDedupeDataStore

@Module
@InstallIn(SingletonComponent::class)
object NotificationDataModule {

    internal const val FILE_NAME = "notification_dedupe"

    @Provides
    @Singleton
    @NotificationDedupeDataStore
    fun provideNotificationDedupeDataStore(
        @ApplicationContext context: android.content.Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler {
            emptyPreferences()
        },
        produceFile = { context.preferencesDataStoreFile(FILE_NAME) },
    )
}
