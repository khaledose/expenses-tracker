package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileEntity
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.domain.model.InvoicePeriod
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TransactionFilter
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * SQL bounds for the invoice window and the read-only guarantee: filtering a
 * stored row must never change its date, amount, profile, or sync fields.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InvoiceFilterSqlTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository

    private val creditProfileId = "profile-credit"

    @Before
    fun setUp() = runBlocking {
        database = seededInMemoryDatabase()
        database.profileDao().insert(
            ProfileEntity(
                id = creditProfileId,
                groupId = "profile-group-bank-CIB",
                type = ProfileType.CREDIT,
                name = "CIB Credit",
                bankId = "CIB",
                last4 = "4017",
                closingDate = java.time.LocalDate.of(2026, 11, 20),
                dueDate = java.time.LocalDate.of(2026, 12, 15),
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )
        repository = TransactionRepository(
            database = database,
            rawSmsDao = database.rawSmsDao(),
            transactionDao = database.transactionDao(),
            outboxDao = database.outboxDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun invoiceBoundsAreInclusiveAndIgnoreAdjacentDays() = runBlocking {
        val beforeStart = insert(LocalDate.of(2026, 10, 20))
        val start = insert(LocalDate.of(2026, 10, 21))
        val middle = insert(LocalDate.of(2026, 11, 10))
        val end = insert(LocalDate.of(2026, 11, 20))
        val afterEnd = insert(LocalDate.of(2026, 11, 21))

        val filter = TransactionFilter(
            profile = ProfileFilter.Selected(creditProfileId),
            invoicePeriod = InvoicePeriod(
                profileId = creditProfileId,
                label = "21 Oct - 20 Nov",
                from = LocalDate.of(2026, 10, 21),
                toInclusive = LocalDate.of(2026, 11, 20),
                dueDate = LocalDate.of(2026, 12, 15),
            ),
        )

        val rows = repository.observeTransactions(filter, limit = 10).first()
        val returned = rows.map { it.transaction.id }.toSet()

        assertEquals(setOf(start, middle, end), returned)
        assertTrue(beforeStart !in returned)
        assertTrue(afterEnd !in returned)
        assertEquals(3, repository.observeTransactionCount(filter).first())
    }

    @Test
    fun filteringAnInvoiceWindowDoesNotMutateStoredRows() = runBlocking {
        val id = insert(LocalDate.of(2026, 11, 10))
        val before = requireNotNull(database.transactionDao().findById(id.toString()))

        repository.observeTransactions(
            TransactionFilter(
                profile = ProfileFilter.Selected(creditProfileId),
                invoicePeriod = InvoicePeriod(
                    profileId = creditProfileId,
                    label = "21 Oct - 20 Nov",
                    from = LocalDate.of(2026, 10, 21),
                    toInclusive = LocalDate.of(2026, 11, 20),
                ),
            ),
            limit = 10,
        ).first()
        repository.observeTransactionCount(
            TransactionFilter(
                profile = ProfileFilter.Selected(creditProfileId),
                invoicePeriod = InvoicePeriod(
                    profileId = creditProfileId,
                    label = "21 Oct - 20 Nov",
                    from = LocalDate.of(2026, 10, 21),
                    toInclusive = LocalDate.of(2026, 11, 20),
                ),
            ),
        ).first()

        val after = requireNotNull(database.transactionDao().findById(id.toString()))
        assertEquals(before, after)
        assertEquals(LocalDate.of(2026, 11, 10), after.occurredOn)
        assertEquals(LocalTime.of(11, 2), after.occurredTime)
        assertEquals(8721L, after.amountMinor)
    }

    private suspend fun insert(date: LocalDate): UUID {
        val id = UUID.randomUUID()
        val at = date.atTime(11, 2).atZone(TransactionFilter.BANK_LOCAL_ZONE).toInstant()
        database.transactionDao().insert(
            testTransaction(id = id, profileId = creditProfileId).copy(
                occurredAt = at,
                occurredOn = date,
                occurredTime = LocalTime.of(11, 2),
                receivedAt = TEST_NOW,
            ),
        )
        return id
    }
}
