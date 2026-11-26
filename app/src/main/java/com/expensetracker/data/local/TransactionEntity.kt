package com.expensetracker.data.local

import androidx.room.ColumnInfo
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
import com.expensetracker.domain.model.TransactionOrigin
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
        Index(value = ["profileId"]),
        Index(value = ["categoryId"]),
        Index(value = ["merchantId"]),
        Index(value = ["occurredAt"]),
        Index(value = ["parseStatus"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey
    val id: String,
    val rawSmsId: Long?,
    /** Nullable for manual/Cash rows without a bank. */
    val bankId: String?,
    /** Null while the row is Unassigned or before profile resolution. */
    val profileId: String? = null,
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
    /** Nullable until the merchant mapping is resolved or created. */
    val merchantId: String? = null,
    /** Parser/LLM vocabulary; [categoryId] links to the seeded category row. */
    val category: Category,
    val categoryId: String? = null,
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
    @ColumnInfo(defaultValue = "SMS")
    val origin: TransactionOrigin = TransactionOrigin.SMS,
    val notes: String? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
)
