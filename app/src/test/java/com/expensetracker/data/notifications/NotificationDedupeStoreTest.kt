package com.expensetracker.data.notifications

import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NotificationDedupeStoreTest {

    private lateinit var store: DataStoreNotificationDedupeStore
    private var now: Instant = Instant.parse("2026-11-26T10:00:00Z")

    @Before
    fun setUp() {
        store = DataStoreNotificationDedupeStore(InMemoryPreferencesDataStore())
        installClock(now)
    }

    @Test
    fun firesOncePerIdentity() = runBlocking {
        assertTrue(store.tryMarkFired("review-added:review-1"))
        assertFalse(store.tryMarkFired("review-added:review-1"))
        assertTrue(store.isFired("review-added:review-1"))
        assertFalse(store.isFired("review-added:review-2"))
    }

    @Test
    fun budgetResetsForANewPeriodAndKeepsTheKind() = runBlocking {
        assertTrue(store.tryMarkFired("budget-near:budget-1:2026-11"))
        assertFalse(store.tryMarkFired("budget-near:budget-1:2026-11"))
        assertTrue(store.tryMarkFired("budget-near:budget-1:2026-12"))
        assertTrue(store.tryMarkFired("budget-exceeded:budget-1:2026-11"))
    }

    @Test
    fun invoiceOffsetIsPartOfTheIdentity() = runBlocking {
        assertTrue(store.tryMarkFired("invoice-due:profile-1:2026-12-15:3"))
        assertTrue(store.tryMarkFired("invoice-due:profile-1:2026-12-15:1"))
        assertFalse(store.tryMarkFired("invoice-due:profile-1:2026-12-15:3"))
    }

    @Test
    fun clearRemovesEveryIdentity() = runBlocking {
        store.tryMarkFired("a")
        store.tryMarkFired("b")

        store.clear()

        assertFalse(store.isFired("a"))
        assertFalse(store.isFired("b"))
        assertTrue(store.tryMarkFired("a"))
    }

    @Test
    fun entriesOlderThanRetentionArePrunedOnWrite() = runBlocking {
        store.tryMarkFired("old")

        now = now.plusSeconds(RETENTION_DAYS * 24L * 60L * 60L + 1)
        installClock(now)
        store.tryMarkFired("new")

        assertFalse(store.isFired("old"))
        assertTrue(store.isFired("new"))
    }

    private fun installClock(instant: Instant) {
        store.clock = Clock.fixed(instant, ZoneOffset.UTC)
    }

    private companion object {
        const val RETENTION_DAYS = 90L
    }
}
