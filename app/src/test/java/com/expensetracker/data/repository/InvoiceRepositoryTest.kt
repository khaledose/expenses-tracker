package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileEntity
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.domain.model.ProfileType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InvoiceRepositoryTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: RoomInvoiceRepository

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        repository = RoomInvoiceRepository(database.profileDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun mapsActiveProfilesAndBillingDaysWithoutTheSmsIdentifiers() = runBlocking {
        database.profileDao().insert(
            ProfileEntity(
                id = "credit-1",
                groupId = "profile-group-bank-CIB",
                type = ProfileType.CREDIT,
                name = "CIB Credit",
                bankId = "CIB",
                last4 = "4017",
                closingDay = 20,
                dueDay = 15,
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )
        database.profileDao().insert(
            ProfileEntity(
                id = "deleted-credit",
                groupId = "profile-group-bank-CIB",
                type = ProfileType.CREDIT,
                name = "Old card",
                bankId = "CIB",
                last4 = "9999",
                closingDay = 5,
                dueDay = 25,
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
                deletedAt = TEST_NOW,
            ),
        )

        val profiles = repository.listProfiles()
        val credit = profiles.single { it.id == "credit-1" }

        assertEquals(20, credit.closingDay)
        assertEquals(15, credit.dueDay)
        assertTrue(credit.isCredit)
        assertTrue(credit.hasBillingDays)
        assertFalse(profiles.any { it.id == "deleted-credit" })
        // The Cash seed is active and has no billing days.
        assertTrue(profiles.any { it.name == "Cash" && !it.hasBillingDays })
    }

    @Test
    fun observeProfilesReflectsACreditProfileThatStillNeedsDays() = runBlocking {
        database.profileDao().insert(
            ProfileEntity(
                id = "credit-2",
                groupId = "profile-group-bank-HSBC",
                type = ProfileType.CREDIT,
                name = "HSBC Credit",
                bankId = "HSBC",
                last4 = "8801",
                closingDay = 20,
                dueDay = null,
                autoCreated = false,
                needsSetup = true,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )

        val credit = repository.observeProfiles().first().single { it.id == "credit-2" }

        assertEquals("HSBC Credit", credit.name)
        assertTrue(credit.isCredit)
        assertFalse(credit.hasBillingDays)
        assertNull(credit.dueDay)
    }
}
