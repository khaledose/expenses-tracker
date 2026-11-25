package com.expensetracker.ingest

import android.content.Intent
import android.provider.Telephony
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SmsIntentReaderTest {

    @Test
    fun ignoresNullIntent() {
        assertNull(SmsIntentReader.read(null))
    }

    @Test
    fun ignoresActionsOtherThanSmsReceived() {
        assertNull(SmsIntentReader.read(Intent(Intent.ACTION_VIEW)))
    }

    @Test
    fun ignoresSmsIntentWithoutPdus() {
        assertNull(
            SmsIntentReader.read(Intent(Telephony.Sms.Intents.SMS_RECEIVED_ACTION)),
        )
    }

    @Test
    fun subscriptionExtraIsOptionalAndAcceptsIntOrLong() {
        assertNull(SmsIntentReader.subscriptionId(Intent()))

        assertEquals(
            5L,
            SmsIntentReader.subscriptionId(Intent().putExtra("subscription", 5L)),
        )
        assertEquals(
            7L,
            SmsIntentReader.subscriptionId(Intent().putExtra("subscription", 7)),
        )
        assertEquals(
            9L,
            SmsIntentReader.subscriptionId(Intent().putExtra("subscription", "9")),
        )
        assertNull(
            SmsIntentReader.subscriptionId(Intent().putExtra("subscription", -1L)),
        )
        assertNull(
            SmsIntentReader.subscriptionId(Intent().putExtra("subscription", "bad")),
        )
    }
}
