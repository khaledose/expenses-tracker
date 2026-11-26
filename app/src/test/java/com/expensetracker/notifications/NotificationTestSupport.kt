package com.expensetracker.notifications

/** Records posts so coordinator tests can assert exact calls. */
class RecordingNotifier : Notifier {
    val posted = mutableListOf<NotificationContent>()
    var result: Boolean = true

    override fun post(content: NotificationContent): Boolean {
        posted += content
        return result
    }
}

/** Simple permission double; flip [granted] to simulate the Android 13 flow. */
class FakeNotificationPermissionChecker(var granted: Boolean = true) :
    NotificationPermissionChecker {
    override fun isGranted(): Boolean = granted
}

/** Dedupe double that fails every write, for coordinator resilience tests. */
class ThrowingNotificationDedupeStore : com.expensetracker.data.notifications.NotificationDedupeStore {
    override suspend fun isFired(identity: String): Boolean =
        throw java.io.IOException("dedupe unavailable")

    override suspend fun tryMarkFired(identity: String): Boolean =
        throw java.io.IOException("dedupe unavailable")

    override suspend fun clear() = Unit
}
