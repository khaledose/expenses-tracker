package com.expensetracker.domain.model

import java.security.MessageDigest
import java.time.Instant
import java.util.Locale

/**
 * Stable SHA-256 fingerprint used to deduplicate SMS delivered more than once
 * (multipart reassembly, retries, app restarts).
 *
 * Sender is trimmed and lowercased for the fingerprint only; bank allowlisting
 * still uses the exact trimmed, case-insensitive sender comparison.
 */
object SmsFingerprint {

    fun compute(sender: String, receivedAt: Instant, body: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(sender.trim().lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(receivedAt.toEpochMilli().toString().toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(body.toByteArray(Charsets.UTF_8))
        return digest.digest().joinToString(separator = "") { byte ->
            "%02x".format(byte.toInt() and 0xFF)
        }
    }
}
