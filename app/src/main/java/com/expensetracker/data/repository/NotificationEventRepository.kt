package com.expensetracker.data.repository

import com.expensetracker.data.local.NotificationEventDao
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.NotificationEvent
import java.time.Instant

/**
 * Notification dedupe. [record] returns true only when the key was absent, so
 * callers can guard a notification send with a single call.
 */
class NotificationEventRepository(
    private val notificationEventDao: NotificationEventDao,
) {

    suspend fun exists(key: String): Boolean = notificationEventDao.exists(key)

    suspend fun record(key: String, firedAt: Instant = Instant.now()): Boolean =
        notificationEventDao.insert(NotificationEvent(key = key, firedAt = firedAt).toEntity()) != -1L

    suspend fun find(key: String): NotificationEvent? = notificationEventDao.find(key)
        ?.let { NotificationEvent(key = it.key, firedAt = it.firedAt) }

    suspend fun count(): Int = notificationEventDao.count()
}
