package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testCashProfile
import com.expensetracker.data.local.testTransaction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Per-wallet transaction counts through the narrow [ProfileUsageStore] seam.
 * Uses the real Room projection so grouping and the Unassigned exclusion are
 * verified against SQL, not a hand-built map.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfileUsageStoreTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var store: ProfileUsageStore

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        store = RoomProfileUsageStore(database.transactionDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun countsTransactionsPerWalletAndOmitsZeroAndUnassignedRows() = runBlocking {
        val first = testCashProfile(id = "profile-cash-first")
        val second = testCashProfile(id = "profile-cash-second")
        val unused = testCashProfile(id = "profile-cash-unused")
        database.profileDao().insert(first)
        database.profileDao().insert(second)
        database.profileDao().insert(unused)

        database.transactionDao().insert(testTransaction(profileId = first.id))
        database.transactionDao().insert(testTransaction(profileId = first.id))
        database.transactionDao().insert(testTransaction(profileId = second.id))
        database.transactionDao().insert(testTransaction(profileId = null))
        database.transactionDao().insert(testTransaction(profileId = null))

        val usage = store.observeUsage().first()

        // The exact map proves both that Unassigned rows are excluded and that
        // a wallet with no rows is absent (callers treat it as zero).
        assertEquals(mapOf(first.id to 2, second.id to 1), usage)
        assertNull("a wallet with no rows is absent, not zero", usage[unused.id])
    }

    @Test
    fun usageUpdatesLiveWhenATransactionIsAdded() = runBlocking {
        val wallet = testCashProfile(id = "profile-cash-live")
        database.profileDao().insert(wallet)
        database.transactionDao().insert(testTransaction(profileId = wallet.id))

        assertEquals(mapOf(wallet.id to 1), store.observeUsage().first())

        database.transactionDao().insert(testTransaction(profileId = wallet.id))

        val updated = withTimeout(5_000) {
            store.observeUsage().first { it[wallet.id] == 2 }
        }
        assertEquals(mapOf(wallet.id to 2), updated)
    }

    @Test
    fun emptyDatabaseHasNoUsageRows() = runBlocking {
        val usage = store.observeUsage().first()
        assertTrue(usage.isEmpty())
    }
}
