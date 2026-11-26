package com.expensetracker.ingest

import android.content.Context
import android.database.Cursor
import android.provider.Telephony
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.config.BankDirectory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** One already-delivered inbox message, mapped to process-local values only. */
data class SmsInboxMessage(
    val providerId: Long,
    val sender: String,
    val body: String,
    val receivedAt: Instant,
    val subscriptionId: Long?,
)

/**
 * Result of one inbox scan. [truncated] means more allowlisted rows existed
 * beyond [DEFAULT_LIMIT]; a later import can still pick up duplicates safely.
 */
data class SmsInboxReadResult(
    val messages: List<SmsInboxMessage>,
    val truncated: Boolean,
)

/** Reads the device inbox behind an interface so the importer is testable. */
interface SmsInboxReader {
    suspend fun read(
        senders: Collection<String>,
        limit: Int = DEFAULT_LIMIT,
    ): SmsInboxReadResult

    companion object {
        const val DEFAULT_LIMIT: Int = 2_000
    }
}

/**
 * Reads only inbox rows whose trimmed sender exactly matches an allowlisted
 * bank sender. Non-bank bodies are skipped while scanning and never stored,
 * logged, or handed to the parser.
 *
 * The query deliberately contains no provider-specific selection: some OEM
 * telephony providers reject SQL functions in the selection, so filtering is
 * done on the cursor instead. Newest messages come first so a truncated scan
 * still covers the most relevant history.
 */
@Singleton
class AndroidSmsInboxReader @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : SmsInboxReader {

    override suspend fun read(
        senders: Collection<String>,
        limit: Int,
    ): SmsInboxReadResult = withContext(ioDispatcher) {
        if (limit <= 0 || senders.isEmpty()) {
            return@withContext SmsInboxReadResult(emptyList(), truncated = false)
        }

        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.SUBSCRIPTION_ID,
        )
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            null,
            null,
            "${Telephony.Sms.DATE} DESC, ${Telephony.Sms._ID} DESC",
        ) ?: return@withContext SmsInboxReadResult(emptyList(), truncated = false)

        cursor.use { readInboxCursor(it, senders, limit) }
    }
}

internal fun readInboxCursor(
    cursor: Cursor,
    senders: Collection<String>,
    limit: Int,
): SmsInboxReadResult {
    if (limit <= 0) return SmsInboxReadResult(emptyList(), truncated = false)

    val allowed = senders
        .map(BankDirectory::normalizeSender)
        .filter { it.isNotEmpty() }
        .toSet()
    if (allowed.isEmpty()) return SmsInboxReadResult(emptyList(), truncated = false)

    val idIndex = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
    val addressIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
    val bodyIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
    val dateIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
    val subscriptionIndex = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

    val messages = ArrayList<SmsInboxMessage>(minOf(limit, cursor.count))
    var truncated = false

    while (cursor.moveToNext()) {
        val sender = cursor.getString(addressIndex)?.trim().orEmpty()
        if (BankDirectory.normalizeSender(sender) !in allowed) continue

        val body = cursor.getString(bodyIndex)
        if (body.isNullOrBlank()) continue

        if (messages.size >= limit) {
            truncated = true
            break
        }

        val subscriptionId = if (subscriptionIndex >= 0 && !cursor.isNull(subscriptionIndex)) {
            cursor.getLong(subscriptionIndex)
        } else {
            null
        }

        messages += SmsInboxMessage(
            providerId = cursor.getLong(idIndex),
            sender = sender,
            body = body,
            receivedAt = Instant.ofEpochMilli(cursor.getLong(dateIndex)),
            subscriptionId = subscriptionId,
        )
    }

    return SmsInboxReadResult(messages = messages, truncated = truncated)
}
