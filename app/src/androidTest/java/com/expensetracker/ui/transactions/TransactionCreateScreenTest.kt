package com.expensetracker.ui.transactions

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.expensetracker.data.repository.TransactionEditorOptions
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import androidx.test.espresso.Espresso.closeSoftKeyboard
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose coverage for manual entry: Cash default, custom profile/category,
 * inline validation, save, and cancel/back. Hosted with fake options; no Hilt.
 */
class TransactionCreateScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 11, 26)

    @Test
    fun defaultsToCashAndSavesAManualTransaction() {
        var saved: ManualTransaction? = null
        setScreen(onSave = { saved = it })

        composeRule.onNodeWithTag("transaction_editor_dialog").assertIsDisplayed()
        composeRule.onAllNodesWithText("Add transaction").assertCountEquals(2)
        composeRule.onNodeWithTag("create_profile")
            .assertTextContains("Cash", substring = true)

        composeRule.onNodeWithTag("create_amount").performTextInput("450.75")
        composeRule.onNodeWithTag("create_merchant").performScrollTo().performTextInput("Corner Shop")
        composeRule.onNodeWithTag("create_reference").performScrollTo().performTextInput("Ref 8842")
        composeRule.onNodeWithTag("create_notes").performScrollTo().performTextInput("Weekly shop")
        hideKeyboard()

        composeRule.onNodeWithTag("create_category").performScrollTo().performClick()
        composeRule.onNodeWithTag("create_category_option_cat-groceries").performClick()

        composeRule.onNodeWithTag("create_direction_credit").performClick()
        composeRule.onNodeWithTag("create_save").performClick()

        val manual = requireNotNull(saved)
        assertEquals(45075, manual.amountMinor)
        assertEquals("EGP", manual.currency)
        assertEquals(Direction.CREDIT, manual.direction)
        assertEquals("Corner Shop", manual.merchant)
        assertEquals("Weekly shop", manual.notes)
        assertEquals("Ref 8842", manual.reference)
        assertEquals("cat-groceries", manual.categoryId)
        assertEquals(Category.GROCERIES, manual.category)
        assertEquals("cash", manual.profileId)
    }

    @Test
    fun defaultsToExpenseWithABlankReference() {
        var saved: ManualTransaction? = null
        setScreen(onSave = { saved = it })

        composeRule.onNodeWithText("Type").assertIsDisplayed()
        composeRule.onNodeWithText("Expense").assertIsDisplayed()
        composeRule.onNodeWithText("Income").assertIsDisplayed()
        composeRule.onNodeWithText("Wallet").assertIsDisplayed()

        composeRule.onNodeWithTag("create_amount").performTextInput("10")
        hideKeyboard()
        composeRule.onNodeWithTag("create_category").performScrollTo().performClick()
        composeRule.onNodeWithTag("create_category_option_cat-groceries").performClick()
        composeRule.onNodeWithTag("create_save").performClick()

        val manual = requireNotNull(saved)
        assertEquals(Direction.DEBIT, manual.direction)
        assertNull(manual.reference)
    }

    @Test
    fun customProfileAndCategoryArePersisted() {
        var saved: ManualTransaction? = null
        setScreen(onSave = { saved = it })

        composeRule.onNodeWithTag("create_amount").performTextInput("10")
        hideKeyboard()
        composeRule.onNodeWithTag("create_category").performScrollTo().performClick()
        composeRule.onNodeWithTag("create_category_option_cat-custom").performClick()
        composeRule.onNodeWithTag("create_profile").performScrollTo().performClick()
        composeRule.onNodeWithTag("create_profile_option_wallet").performClick()
        composeRule.onNodeWithTag("create_save").performClick()

        val manual = requireNotNull(saved)
        assertEquals("wallet", manual.profileId)
        assertEquals("cat-custom", manual.categoryId)
        assertEquals(Category.OTHER, manual.category)
    }

    @Test
    fun unassignedProfileIsSelectable() {
        var saved: ManualTransaction? = null
        setScreen(onSave = { saved = it })

        composeRule.onNodeWithTag("create_amount").performTextInput("10")
        hideKeyboard()
        composeRule.onNodeWithTag("create_category").performScrollTo().performClick()
        composeRule.onNodeWithTag("create_category_option_cat-groceries").performClick()
        composeRule.onNodeWithTag("create_profile").performScrollTo().performClick()
        composeRule.onNodeWithTag("create_profile_option_unassigned").performClick()
        composeRule.onNodeWithTag("create_save").performClick()

        assertNull(requireNotNull(saved).profileId)
    }

    @Test
    fun invalidAmountAndMissingCategoryKeepTheScreenOpen() {
        var saveCalls = 0
        setScreen(onSave = { saveCalls += 1 })

        composeRule.onNodeWithTag("create_save").performClick()

        composeRule.onNodeWithText("Enter a positive amount, for example 87.21.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Choose a category.").assertIsDisplayed()
        assertEquals(0, saveCalls)
    }

    @Test
    fun badCurrencyIsReportedInline() {
        var saveCalls = 0
        setScreen(onSave = { saveCalls += 1 })

        composeRule.onNodeWithTag("create_amount").performTextInput("10")
        composeRule.onNodeWithTag("create_currency").performTextClearance()
        composeRule.onNodeWithTag("create_currency").performTextInput("XYZQ")
        hideKeyboard()
        composeRule.onNodeWithTag("create_category").performScrollTo().performClick()
        composeRule.onNodeWithTag("create_category_option_cat-groceries").performClick()
        composeRule.onNodeWithTag("create_save").performClick()

        composeRule.onNodeWithText("Use a 3-letter ISO currency code such as EGP.")
            .assertIsDisplayed()
        assertEquals(0, saveCalls)
    }

    @Test
    fun cancelClosesWithoutSaving() {
        var dismissed = false
        var saveCalls = 0
        setScreen(onDismiss = { dismissed = true }, onSave = { saveCalls += 1 })

        composeRule.onNodeWithTag("create_cancel").performClick()

        assertTrue(dismissed)
        assertEquals(0, saveCalls)
    }

    @Test
    fun addActionOnTheFeedOpensTheEditor() {
        var added = false
        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionsContent(
                    state = TransactionsUiState(loading = false),
                    actions = TransactionsActions(),
                    snackbarHostState = remember { SnackbarHostState() },
                    onEdit = {},
                    onAdd = { added = true },
                )
            }
        }

        composeRule.onNodeWithTag("transactions_add").performClick()

        assertTrue(added)
    }

    private fun setScreen(
        onDismiss: () -> Unit = {},
        onSave: (ManualTransaction) -> Unit = {},
    ) {
        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionCreateScreen(
                    options = options(),
                    saving = false,
                    onDismiss = onDismiss,
                    onSave = onSave,
                    today = today,
                )
            }
        }
    }

    /** Picker taps must not be swallowed by an open IME. */
    private fun hideKeyboard() {
        closeSoftKeyboard()
        composeRule.waitForIdle()
    }

    private fun options(): TransactionEditorOptions = TransactionEditorOptions(
        profiles = listOf(
            profile("cash", ProfileType.CASH, "Cash"),
            profile("wallet", ProfileType.WALLET, "Wallet"),
        ),
        categories = listOf(
            category("cat-groceries", Category.GROCERIES, "Groceries"),
            category("cat-custom", null, "Garden"),
        ),
    )

    private fun profile(id: String, type: ProfileType, name: String): Profile = Profile(
        id = id,
        groupId = "profile-group-cash",
        type = type,
        name = name,
        bankId = null,
        last4 = null,
        billingStartDay = null,
        billingCycleDays = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = FIXED_INSTANT,
        updatedAt = FIXED_INSTANT,
    )

    private fun category(id: String, systemKey: Category?, name: String): CategoryRecord =
        CategoryRecord(
            id = id,
            systemKey = systemKey?.name,
            name = name,
            icon = "basket",
            color = "#4CAF50",
            createdAt = FIXED_INSTANT,
            updatedAt = FIXED_INSTANT,
        )

    private companion object {
        val FIXED_INSTANT: Instant = Instant.parse("2026-11-25T09:05:00Z")
    }
}
