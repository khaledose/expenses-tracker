package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface NotificationEventDao {

    /**
     * Records an event. Returns -1 when the key already exists, which callers
     * treat as "already notified" for dedupe.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: NotificationEventEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM notification_events WHERE key = :key)")
    suspend fun exists(key: String): Boolean

    @Query("SELECT * FROM notification_events WHERE key = :key")
    suspend fun find(key: String): NotificationEventEntity?

    @Query("SELECT COUNT(*) FROM notification_events")
    suspend fun count(): Int
}
