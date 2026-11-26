package com.expensetracker.domain.billing

import java.time.LocalDate
import javax.inject.Inject

/**
 * Today in the bank-local calendar. A seam instead of a direct `LocalDate.now`
 * so the invoice filter's cycle math is testable without changing the device
 * clock (the same rule the T08 notification date provider follows).
 */
fun interface BillingClock {
    fun today(): LocalDate
}

class SystemBillingClock @Inject constructor() : BillingClock {
    override fun today(): LocalDate = LocalDate.now(BillingCycleCalculator.BANK_ZONE)
}
