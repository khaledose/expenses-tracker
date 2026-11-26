package com.expensetracker.domain.model

import java.time.Instant
import java.time.LocalDate

/**
 * A per-category spending budget. Period math, progress, and UI live in T13;
 * this record is the persisted shape only.
 *
 * [intervalDays] is only set for [BudgetPeriodType.EVERY_N_DAYS]; [endDate] is
 * only meaningful for [BudgetPeriodType.FIXED]. Amounts are minor units.
 */
data class Budget(
    val id: String,
    val categoryId: String,
    val amountMinor: Long,
    val currency: String,
    val periodType: BudgetPeriodType,
    val intervalDays: Int?,
    val startDate: LocalDate,
    val endDate: LocalDate?,
    val thresholdPercent: Int,
    val createdAt: Instant,
    val updatedAt: Instant,
)
