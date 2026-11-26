package com.expensetracker.notifications

import java.time.LocalDate
import java.time.ZoneId

/**
 * Supplies "today" for daily notification evaluation. The app is bank-local to
 * Africa/Cairo, and using a seam keeps date-sensitive tests independent of the
 * device clock (the validation protocol forbids changing the emulator clock).
 */
fun interface NotificationDateProvider {
    fun today(): LocalDate
}

object SystemNotificationDateProvider : NotificationDateProvider {
    val BANK_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    override fun today(): LocalDate = LocalDate.now(BANK_ZONE)
}
