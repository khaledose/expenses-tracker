package com.expensetracker.ingest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives bank SMS broadcasts.
 *
 * Only `SMS_RECEIVED` is handled (the manifest filter is exact). The receiver
 * asks for a short `goAsync()` window, performs one raw insert plus work
 * enqueue, and always finishes the pending result. The SMS body is never
 * logged and never placed in WorkManager input data.
 */
@AndroidEntryPoint
class SmsReceiver : BroadcastReceiver() {

    @Inject
    lateinit var ingestor: SmsIngestor

    @Inject
    lateinit var workScheduler: SmsWorkScheduler

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handle(intent)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // A broadcast cannot be redelivered on demand. Nothing useful
                // can be logged without risking message contents, so the
                // failure is swallowed after the raw-first attempt.
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handle(intent: Intent) {
        val payload = SmsIntentReader.read(intent) ?: return
        ingestor.ingest(payload).rawSmsIdToSchedule?.let(workScheduler::enqueue)
    }
}
