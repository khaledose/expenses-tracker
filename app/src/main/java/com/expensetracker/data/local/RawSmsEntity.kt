package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * Raw inbound SMS. Body is encrypted at rest by SQLCipher. The fingerprint is
 * SHA-256(sender + received timestamp + body) and is unique, so duplicate
 * deliveries collide instead of creating duplicate transactions.
 */
@Entity(
    tableName = "raw_sms",
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["receivedAt"]),
        Index(value = ["bankId"]),
    ],
)
data class RawSmsEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val fingerprint: String,
    val sender: String,
    val body: String,
    val receivedAt: Instant,
    val subscriptionId: Long?,
    val bankId: String?,
)
