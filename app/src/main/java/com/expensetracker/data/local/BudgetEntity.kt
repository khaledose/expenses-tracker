package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expensetracker.domain.model.BudgetPeriodType
import java.time.Instant
import java.time.LocalDate

/**
 * Per-category budget. Period math/progress/UI belong to T13; this table and
 * its minimal DAO are created now so later tasks share one schema.
 */
@Entity(
    tableName = "budgets",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["categoryId"]),
    ],
)
data class BudgetEntity(
    @PrimaryKey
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
