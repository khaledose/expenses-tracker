package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * Canonical transaction. `id` is a client-generated UUID and doubles as the
 * idempotency key for sync. Amounts are minor units (for example piastres).
 */
@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = RawSmsEntity::class,
            parentColumns = ["id"],
            childColumns = ["rawSmsId"],
            // Raw bodies may be purged by retention policy; parsed financial
            // records must survive that purge.
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["rawSmsId"]),
        Index(value = ["bankId"]),
        Index(value = ["occurredAt"]),
        Index(value = ["parseStatus"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey
    val id: String,
    val rawSmsId: Long?,
    val bankId: String,
    val occurredAt: Instant,
    val occurredOn: LocalDate,
    val occurredTime: LocalTime,
    val timePrecision: TimePrecision,
    val receivedAt: Instant,
    val amountMinor: Long,
    val currency: String,
    val direction: Direction,
    val merchant: String?,
    val merchantNormalized: String?,
    val category: Category,
    val channel: Channel,
    val instrumentType: InstrumentType,
    val instrumentLast4: String?,
    val reference: String?,
    val parseStatus: ParseStatus,
    val confidence: Double,
    val parserMode: ParserMode,
    val parserVersion: String,
    val llmProvider: String?,
    val llmModel: String?,
    val promptVersion: String?,
    val serverId: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)
