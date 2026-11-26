package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expensetracker.domain.model.ReviewReason
import java.time.Instant

/**
 * A raw SMS waiting for approval. `rawSmsId` is unique, so duplicate delivery
 * or a double-tap cannot create a second review item. Deleting the raw SMS
 * cascades.
 */
@Entity(
    tableName = "review_items",
    foreignKeys = [
        ForeignKey(
            entity = RawSmsEntity::class,
            parentColumns = ["id"],
            childColumns = ["rawSmsId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["rawSmsId"], unique = true),
        Index(value = ["createdAt"]),
    ],
)
data class ReviewItemEntity(
    @PrimaryKey
    val id: String,
    val rawSmsId: Long,
    val reason: ReviewReason,
    val confidence: Double,
    val parsedJson: String?,
    val createdAt: Instant,
)

/**
 * Rejected-message tombstone. Only the SHA-256(sender + body) hash is kept so
 * a rejected message is never parsed again; it can never be viewed/restored.
 */
@Entity(
    tableName = "rejected_messages",
    indices = [
        Index(value = ["messageHash"], unique = true),
    ],
)
data class RejectedMessageEntity(
    @PrimaryKey
    val id: String,
    val messageHash: String,
    val createdAt: Instant,
)
