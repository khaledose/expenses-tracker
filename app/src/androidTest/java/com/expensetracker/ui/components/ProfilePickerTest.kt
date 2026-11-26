package com.expensetracker.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Compose-level smoke test for the shared picker used by T11/T12/T17. */
@RunWith(AndroidJUnit4::class)
class ProfilePickerTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-11-25T10:00:00Z")

    private val cash = Profile(
        id = "cash",
        groupId = "profile-group-cash",
        type = ProfileType.CASH,
        name = "Cash",
        bankId = null,
        last4 = null,
        closingDate = null,
        dueDate = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val card = Profile(
        id = "card",
        groupId = "profile-group-bank-CIB",
        type = ProfileType.CREDIT,
        name = "CIB 4017",
        bankId = "CIB",
        last4 = "4017",
        closingDate = java.time.LocalDate.of(2026, 11, 20),
        dueDate = java.time.LocalDate.of(2026, 12, 15),
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    @Test
    fun selectingUnassignedCallsBackWithNull() {
        var selected: String? = "cash"
        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilePicker(
                    profiles = listOf(cash, card),
                    selectedProfileId = "cash",
                    onSelect = { selected = it },
                    testTag = "profile_picker",
                )
            }
        }

        composeRule.onNodeWithTag("profile_picker").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_picker").performClick()
        composeRule.onNodeWithTag("profile_picker_option_unassigned").performClick()

        assertNull(selected)
    }

    @Test
    fun cashAndUnassignedCanBeExcludedForMergeTargets() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilePicker(
                    profiles = listOf(cash, card),
                    selectedProfileId = "card",
                    onSelect = {},
                    includeCash = false,
                    includeUnassigned = false,
                    excludeProfileIds = setOf("card"),
                    testTag = "profile_picker",
                )
            }
        }

        composeRule.onNodeWithTag("profile_picker").performClick()
        composeRule.onNodeWithTag("profile_picker_option_cash").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_picker_option_card").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_picker_option_unassigned").assertDoesNotExist()
    }
}
