package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

/** Dedupe key for notifications that must fire once per logical event. */
@Entity(tableName = "notification_events")
data class NotificationEventEntity(
    @PrimaryKey
    val key: String,
    val firedAt: Instant,
)
