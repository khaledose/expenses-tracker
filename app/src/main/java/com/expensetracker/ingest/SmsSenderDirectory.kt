package com.expensetracker.ingest

import android.content.Context
import android.database.Cursor
import android.provider.Telephony
import com.expensetracker.data.local.SeedData
import com.expensetracker.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * One sender that has delivered messages to the device inbox.
 *
 * [address] is the raw sender ID exactly as the inbox stores it; the normalized
 * form is kept alongside so the bank editor can compare it with
 * `bank_senders.normalized_sender` without re-normalizing in the UI.
 */
data class SmsInboxChannel(
    val address: String,
    val normalizedAddress: String,
    val messageCount: Int,
    val lastReceivedAt: Instant,
)

/** Result of one sender-only inbox scan. */
data class SmsChannelScan(
    val channels: List<SmsInboxChannel>,
    val scanned: Int,
    val truncated: Boolean,
)

/** Typed outcome so the picker can separate permission from provider failures. */
sealed interface SmsChannelResult {
    data class Loaded(val scan: SmsChannelScan) : SmsChannelResult

    data object PermissionDenied : SmsChannelResult

    data object Failed : SmsChannelResult
}

/** Lists inbox senders behind an interface so the editor is testable. */
interface SmsSenderDirectory {
    /**
     * Reads only [Telephony.Sms.ADDRESS] and [Telephony.Sms.DATE] — message
     * bodies are deliberately not projected. Newest messages are scanned first
     * and collection stops at [limit].
     */
    suspend fun listChannels(
        limit: Int = DEFAULT_LIMIT,
        since: Instant? = null,
    ): SmsChannelResult

    companion object {
        /**
         * Sender IDs are cheap to read, but the scan is still bounded so a
         * very large inbox cannot stall the editor.
         */
        const val DEFAULT_LIMIT: Int = 20_000
    }
}

/**
 * Body-free inbox directory used by the bank editor's sender picker.
 *
 * The projection contains no `BODY` column: this flow never reads, stores,
 * displays, logs, or transmits message text. Do not add `Telephony.Sms.BODY`
 * here. The scan also avoids SQL functions so OEM telephony providers that
 * reject them still work.
 */
@Singleton
class AndroidSmsSenderDirectory @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : SmsSenderDirectory {

    override suspend fun listChannels(
        limit: Int,
        since: Instant?,
    ): SmsChannelResult = withContext(ioDispatcher) {
        if (limit <= 0) {
            return@withContext SmsChannelResult.Loaded(
                SmsChannelScan(emptyList(), scanned = 0, truncated = false),
            )
        }

        val cursor = try {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE),
                null,
                null,
                "${Telephony.Sms.DATE} DESC",
            )
        } catch (_: SecurityException) {
            return@withContext SmsChannelResult.PermissionDenied
        } catch (_: Exception) {
            return@withContext SmsChannelResult.Failed
        } ?: return@withContext SmsChannelResult.Failed

        try {
            cursor.use { SmsChannelResult.Loaded(readChannelCursor(it, limit, since)) }
        } catch (_: SecurityException) {
            SmsChannelResult.PermissionDenied
        } catch (_: Exception) {
            SmsChannelResult.Failed
        }
    }
}

/**
 * Pure cursor aggregation for tests. Groups by normalized sender, keeps the
 * newest raw spelling, counts messages, and sorts by the latest message.
 */
internal fun readChannelCursor(
    cursor: Cursor,
    limit: Int,
    since: Instant? = null,
): SmsChannelScan {
    if (limit <= 0) {
        return SmsChannelScan(emptyList(), scanned = 0, truncated = false)
    }

    val addressIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
    val dateIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
    val sinceMillis = since?.toEpochMilli()
    val bySender = LinkedHashMap<String, ChannelAccumulator>()
    var scanned = 0
    var truncated = false

    while (cursor.moveToNext()) {
        val receivedMillis = cursor.getLong(dateIndex)
        if (sinceMillis != null && receivedMillis < sinceMillis) continue

        val address = cursor.getString(addressIndex)?.trim().orEmpty()
        if (address.isEmpty()) continue

        if (scanned >= limit) {
            truncated = true
            break
        }
        scanned += 1

        val normalized = SeedData.normalizeSender(address)
        if (normalized.isEmpty()) continue

        val existing = bySender[normalized]
        if (existing == null) {
            bySender[normalized] = ChannelAccumulator(
                address = address,
                count = 1,
                lastAtMillis = receivedMillis,
            )
        } else {
            existing.count += 1
            if (receivedMillis > existing.lastAtMillis) {
                existing.lastAtMillis = receivedMillis
                existing.address = address
            }
        }
    }

    val channels = bySender.values
        .map { channel ->
            SmsInboxChannel(
                address = channel.address,
                normalizedAddress = SeedData.normalizeSender(channel.address),
                messageCount = channel.count,
                lastReceivedAt = Instant.ofEpochMilli(channel.lastAtMillis),
            )
        }
        .sortedByDescending { it.lastReceivedAt }

    return SmsChannelScan(
        channels = channels,
        scanned = scanned,
        truncated = truncated,
    )
}

private class ChannelAccumulator(
    var address: String,
    var count: Int,
    var lastAtMillis: Long,
)
