package com.expensetracker.domain.billing

import com.expensetracker.domain.model.InvoicePeriod

/**
 * Maps a statement cycle into the concrete window T11's feed hook accepts.
 * The label is built here so every caller (filter chips, tests, future
 * dashboard) sees the same wording.
 */
fun BillingCycle.toInvoicePeriod(profileId: String): InvoicePeriod = InvoicePeriod(
    profileId = profileId,
    label = BillingCycleText.periodLabel(this),
    from = periodStart,
    toInclusive = periodEndInclusive,
    dueDate = dueDate,
)
