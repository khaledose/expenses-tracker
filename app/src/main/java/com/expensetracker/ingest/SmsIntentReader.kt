package com.expensetracker.ingest

import android.content.Intent
import android.provider.Telephony

/**
 * Reads the broadcast payload without touching the body beyond reassembly.
 *
 * `Telephony.Sms.Intents.getMessagesFromIntent` throws or returns null for
 * malformed intents (and for non-SMS actions), so every step is guarded. The
 * receiver action is checked again here; this object is pure apart from the
 * platform call and has no logging.
 */
object SmsIntentReader {

    /** Android's de-facto extra key for the subscription id; optional. */
    private const val EXTRA_SUBSCRIPTION = "subscription"

    fun read(intent: Intent?): SmsPayload? {
        if (intent == null) return null
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return null
        if (!intent.hasExtra(EXTRA_PDUS)) return null

        val messages = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (_: Exception) {
            return null
        } ?: return null
        if (messages.isEmpty()) return null

        val parts = messages.map { message ->
            SmsMessagePart(
                sender = message.displayOriginatingAddress ?: message.originatingAddress,
                body = message.messageBody,
                timestampMillis = message.timestampMillis,
            )
        }
        return SmsPayloadAssembler.assemble(parts, subscriptionId(intent))
    }

    @Suppress("DEPRECATION")
    internal fun subscriptionId(intent: Intent): Long? {
        // The telephony stack has used int, long, and occasionally string for
        // this extra. Read the raw value so the wrong getter does not emit a
        // Bundle type warning (or throw on a future release).
        return when (val value = intent.extras?.get(EXTRA_SUBSCRIPTION)) {
            is Int -> value.toLong().takeIf { it >= 0L }
            is Long -> value.takeIf { it >= 0L }
            is String -> value.toLongOrNull()?.takeIf { it >= 0L }
            else -> null
        }
    }

    private const val EXTRA_PDUS = "pdus"
}
