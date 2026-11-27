package com.expensetracker.ui.transactions

import com.expensetracker.data.repository.InvoiceProfile
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.ProfileType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoiceFilterResolverTest {

    private val today = LocalDate.of(2026, 11, 26)

    private val credit = InvoiceProfile(
        id = "credit",
        name = "CIB Credit",
        type = ProfileType.CREDIT,
        billingStartDay = 21,
        billingCycleDays = 31,
    )

    @Test
    fun allProfilesAsksForExactlyOneCreditCard() {
        val availability = InvoiceFilterResolver.resolve(ProfileFilter.All, listOf(credit), today)

        assertTrue(availability.periods.isEmpty())
        assertEquals(InvoiceFilterHint.SelectCreditProfile, availability.hint)
    }

    @Test
    fun unassignedHasNoInvoiceCycle() {
        val availability = InvoiceFilterResolver.resolve(
            ProfileFilter.Unassigned,
            listOf(credit),
            today,
        )

        assertTrue(availability.periods.isEmpty())
        assertEquals(InvoiceFilterHint.Unassigned, availability.hint)
    }

    @Test
    fun nonCreditProfileIsExplainedByName() {
        val debit = InvoiceProfile(
            id = "debit",
            name = "HSBC Debit",
            type = ProfileType.DEBIT,
            billingStartDay = null,
            billingCycleDays = null,
        )

        val availability = InvoiceFilterResolver.resolve(
            ProfileFilter.Selected("debit"),
            listOf(debit),
            today,
        )

        assertTrue(availability.periods.isEmpty())
        assertEquals(InvoiceFilterHint.NotCredit("HSBC Debit"), availability.hint)
    }

    @Test
    fun cashAndUnspecifiedProfilesAreExplainedByName() {
        val cash = InvoiceProfile(
            id = "cash",
            name = "Cash",
            type = ProfileType.CASH,
            billingStartDay = null,
            billingCycleDays = null,
        )
        val unspecified = InvoiceProfile(
            id = "account",
            name = "InstaPay account",
            type = ProfileType.UNSPECIFIED,
            billingStartDay = null,
            billingCycleDays = null,
        )

        assertEquals(
            InvoiceFilterHint.NotCredit("Cash"),
            InvoiceFilterResolver.resolve(ProfileFilter.Selected("cash"), listOf(cash), today).hint,
        )
        assertEquals(
            InvoiceFilterHint.NotCredit("InstaPay account"),
            InvoiceFilterResolver.resolve(
                ProfileFilter.Selected("account"),
                listOf(unspecified),
                today,
            ).hint,
        )
    }

    @Test
    fun creditProfileMissingAnInputPromptsSetup() {
        val incomplete = credit.copy(billingCycleDays = null)

        val availability = InvoiceFilterResolver.resolve(
            ProfileFilter.Selected("credit"),
            listOf(incomplete),
            today,
        )

        assertTrue(availability.periods.isEmpty())
        assertEquals(
            InvoiceFilterHint.SetupRequired(profileId = "credit", profileName = "CIB Credit"),
            availability.hint,
        )
    }

    @Test
    fun completeCreditProfileGetsCurrentAndPreviousWindows() {
        val availability = InvoiceFilterResolver.resolve(
            ProfileFilter.Selected("credit"),
            listOf(credit),
            today,
        )

        assertNull(availability.hint)
        assertEquals(2, availability.periods.size)
        assertEquals(LocalDate.of(2026, 11, 21), availability.periods[0].from)
        assertEquals(LocalDate.of(2026, 12, 21), availability.periods[0].toInclusive)
        assertEquals(LocalDate.of(2026, 12, 21), availability.periods[0].dueDate)
        assertEquals(LocalDate.of(2026, 10, 21), availability.periods[1].from)
        assertEquals(LocalDate.of(2026, 11, 20), availability.periods[1].toInclusive)
        assertEquals(LocalDate.of(2026, 11, 20), availability.periods[1].dueDate)
    }

    @Test
    fun unknownSelectedProfileShowsNothingRatherThanGuessing() {
        val availability = InvoiceFilterResolver.resolve(
            ProfileFilter.Selected("deleted"),
            listOf(credit),
            today,
        )

        assertTrue(availability.periods.isEmpty())
        assertNull(availability.hint)
    }
}
