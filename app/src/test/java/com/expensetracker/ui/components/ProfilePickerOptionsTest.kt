package com.expensetracker.ui.components

import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure ordering/exclusion tests for the shared [ProfilePicker] option builder. */
class ProfilePickerOptionsTest {

    private val now = Instant.parse("2026-11-25T10:00:00Z")

    private fun profile(
        id: String,
        name: String,
        type: ProfileType,
        last4: String? = null,
    ) = Profile(
        id = id,
        groupId = if (type == ProfileType.CASH) {
            "profile-group-cash"
        } else {
            "profile-group-bank-CIB"
        },
        type = type,
        name = name,
        bankId = if (type == ProfileType.CASH) null else "CIB",
        last4 = last4,
        billingStartDay = null,
        billingCycleDays = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    @Test
    fun cashComesFirstThenLiveProfilesAlphabeticallyThenUnassigned() {
        val options = buildProfilePickerOptions(
            profiles = listOf(
                profile("wallet", "Wallet", ProfileType.WALLET),
                profile("cash", "Cash", ProfileType.CASH),
                profile("card", "Card", ProfileType.CREDIT, "4017"),
            ),
        )

        assertEquals(listOf("cash", "card", "wallet", null), options.map { it.id })
        assertEquals("Built-in profile", options.first().supporting)
        assertEquals("Credit card · •••• 4017", options[1].supporting)
        assertEquals("Unassigned", options.last().label)
    }

    @Test
    fun unassignedAndCashCanBeExcludedForMergeTargets() {
        val options = buildProfilePickerOptions(
            profiles = listOf(
                profile("cash", "Cash", ProfileType.CASH),
                profile("card", "Card", ProfileType.CREDIT, "4017"),
            ),
            includeCash = false,
            includeUnassigned = false,
        )

        assertEquals(listOf("card"), options.map { it.id })
        assertNull(options.firstOrNull { it.id == null })
    }

    @Test
    fun excludedProfileIsNotOffered() {
        val options = buildProfilePickerOptions(
            profiles = listOf(
                profile("cash", "Cash", ProfileType.CASH),
                profile("card", "Card", ProfileType.CREDIT, "4017"),
                profile("old", "Old card", ProfileType.DEBIT, "1111"),
            ),
            excludeProfileIds = setOf("card"),
        )

        assertEquals(listOf("cash", "old", null), options.map { it.id })
        assertTrue(options.none { it.id == "card" })
    }

    @Test
    fun parentGroupNameLeadsTheSupportingLine() {
        val group = ProfileGroup(
            id = "profile-group-bank-CIB",
            type = ProfileGroupType.BANK,
            name = "Commercial International Bank (CIB)",
            bankId = "CIB",
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val cashGroup = ProfileGroup(
            id = "profile-group-cash",
            type = ProfileGroupType.CASH,
            name = "Cash",
            bankId = null,
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val options = buildProfilePickerOptions(
            profiles = listOf(
                profile("cash", "Cash", ProfileType.CASH),
                profile("card", "CIB 4017", ProfileType.CREDIT, "4017"),
            ),
            groups = listOf(cashGroup, group),
        )

        assertEquals("CIB 4017", options[1].label)
        assertEquals(
            "Commercial International Bank (CIB) · Credit card · •••• 4017",
            options[1].supporting,
        )
        assertEquals("Cash · Built-in", options[0].supporting)
    }
}
