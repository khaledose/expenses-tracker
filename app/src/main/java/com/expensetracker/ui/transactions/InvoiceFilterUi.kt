package com.expensetracker.ui.transactions

import com.expensetracker.data.repository.InvoiceProfile
import com.expensetracker.domain.billing.InvoiceSchedule
import com.expensetracker.domain.billing.toInvoicePeriod
import com.expensetracker.domain.model.InvoicePeriod
import com.expensetracker.domain.model.ProfileFilter
import java.time.LocalDate

/**
 * Why the invoice section has no chips. The sheet renders one short line (and,
 * for setup, one action), so no profile type can silently hide the reason.
 */
sealed interface InvoiceFilterHint {

    /** "All profiles" is selected; an invoice window belongs to one card. */
    data object SelectCreditProfile : InvoiceFilterHint

    /** Unassigned rows have no card, so no statement cycle. */
    data object Unassigned : InvoiceFilterHint

    data class NotCredit(val profileName: String) : InvoiceFilterHint

    data class SetupRequired(val profileId: String, val profileName: String) : InvoiceFilterHint
}

/** Chips plus the reason they are absent; exactly one side is non-empty. */
data class InvoiceFilterAvailability(
    val periods: List<InvoicePeriod> = emptyList(),
    val hint: InvoiceFilterHint? = null,
)

/**
 * Pure mapping from the selected profile to the invoice section. T11 owns the
 * feed hook; T14 owns this decision, and both the ViewModel and tests use the
 * same resolver.
 */
object InvoiceFilterResolver {

    fun resolve(
        profileFilter: ProfileFilter,
        profiles: List<InvoiceProfile>,
        today: LocalDate,
    ): InvoiceFilterAvailability = when (profileFilter) {
        ProfileFilter.All -> InvoiceFilterAvailability(
            hint = InvoiceFilterHint.SelectCreditProfile,
        )

        ProfileFilter.Unassigned -> InvoiceFilterAvailability(
            hint = InvoiceFilterHint.Unassigned,
        )

        is ProfileFilter.Selected -> {
            val profile = profiles.firstOrNull { it.id == profileFilter.profileId }
            when {
                // A deleted/renamed profile can still be the selected filter for
                // a moment; hiding the section is truthful and the active chip
                // still explains the feed.
                profile == null -> InvoiceFilterAvailability()

                !profile.isCredit -> InvoiceFilterAvailability(
                    hint = InvoiceFilterHint.NotCredit(profile.name),
                )

                !profile.hasBillingDays -> InvoiceFilterAvailability(
                    hint = InvoiceFilterHint.SetupRequired(
                        profileId = profile.id,
                        profileName = profile.name,
                    ),
                )

                else -> InvoiceFilterAvailability(
                    periods = InvoiceSchedule.availableCycles(
                        closingDay = profile.closingDay,
                        dueDay = profile.dueDay,
                        today = today,
                    ).map { cycle -> cycle.toInvoicePeriod(profile.id) },
                )
            }
        }
    }
}
