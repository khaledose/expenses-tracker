package com.expensetracker.ui.merchants

import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Merchant
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose-level tests for the Merchants surface, driven by a state holder so
 * the list, search, full-screen editor, validation, and load/empty states are
 * covered without Hilt or a database.
 */
@RunWith(AndroidJUnit4::class)
class MerchantsScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-11-26T10:00:00Z")

    private fun category(
        id: String,
        name: String,
        systemKey: String? = null,
        icon: String = "category",
        color: String = "#006B57",
    ) = CategoryRecord(
        id = id,
        systemKey = systemKey,
        name = name,
        icon = icon,
        color = color,
        createdAt = now,
        updatedAt = now,
    )

    private val shopping = category("category-shopping", "Shopping", Category.SHOPPING.name)
    private val groceries = category("category-groceries", "Groceries", Category.GROCERIES.name)
    private val categories = listOf(groceries, shopping)

    private val flash = Merchant(
        id = "merchant-flash",
        name = "Flash Technolog",
        normalizedName = "FLASH TECHNOLOG",
        alias = "Flash",
        categoryId = shopping.id,
        createdAt = now,
        updatedAt = now,
    )
    private val metro = Merchant(
        id = "merchant-metro",
        name = "Metro Market",
        normalizedName = "METRO MARKET",
        alias = null,
        categoryId = groceries.id,
        createdAt = now,
        updatedAt = now,
    )
    private val merchants = listOf(flash, metro)
    private val counts = mapOf(flash.id to 2, metro.id to 1)

    private fun rows(query: String = "") =
        buildMerchantRows(merchants, categories, counts, query)

    private fun baseState(
        edit: MerchantEditState? = null,
        message: String? = null,
        saving: Boolean = false,
    ) = MerchantsUiState(
        loading = false,
        merchants = merchants,
        categories = categories,
        rows = rows(),
        edit = edit,
        saving = saving,
        message = message,
    )

    private fun setContent(
        initial: MerchantsUiState,
        onSave: () -> Unit = {},
    ): MutableState<MerchantsUiState> {
        val holder = mutableStateOf(initial)
        composeRule.setContent {
            ExpensesTrackerTheme {
                MerchantsContent(
                    state = holder.value,
                    onBack = {},
                    actions = MerchantsActions(
                        onQuery = { value ->
                            holder.value = holder.value.copy(
                                query = value,
                                rows = rows(value),
                            )
                        },
                        onEdit = { id ->
                            val merchant = merchants.first { it.id == id }
                            holder.value = holder.value.copy(
                                edit = MerchantEditState(
                                    merchantId = merchant.id,
                                    name = merchant.name,
                                    alias = merchant.alias.orEmpty(),
                                    categoryId = merchant.categoryId,
                                ),
                            )
                        },
                        onDismissEdit = { holder.value = holder.value.copy(edit = null) },
                        onAlias = { value ->
                            holder.value = holder.value.copy(
                                edit = holder.value.edit
                                    ?.copy(alias = value)
                                    ?.withErrorsCleared(),
                            )
                        },
                        onCategory = { id ->
                            holder.value = holder.value.copy(
                                edit = holder.value.edit
                                    ?.copy(categoryId = id)
                                    ?.withErrorsCleared(),
                            )
                        },
                        onSave = {
                            onSave()
                            holder.value = holder.value.copy(edit = null)
                        },
                        onMessageShown = { holder.value = holder.value.copy(message = null) },
                    ),
                )
            }
        }
        return holder
    }

    @Test
    fun listShowsAliasRawNameCategoryAndTransactionCount() {
        setContent(baseState())

        composeRule.onNodeWithTag("screen_merchants").assertIsDisplayed()
        composeRule.onNodeWithTag("merchants_list").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_row_merchant-flash").assertIsDisplayed()
        composeRule.onNodeWithText("Flash").assertIsDisplayed()
        composeRule.onNodeWithText("Shopping · 2 transactions").assertIsDisplayed()
        composeRule.onNodeWithText("Raw: Flash Technolog").assertIsDisplayed()
        composeRule.onNodeWithText("Metro Market").assertIsDisplayed()
        composeRule.onNodeWithText("Groceries · 1 transaction").assertIsDisplayed()
    }

    @Test
    fun searchFiltersByAliasAndRawNameAndCanBeCleared() {
        setContent(baseState())

        composeRule.onNodeWithTag("merchant_search").performTextReplacement("technolog")
        composeRule.onNodeWithTag("merchant_row_merchant-flash").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_row_merchant-metro").assertDoesNotExist()

        composeRule.onNodeWithTag("merchant_search").performTextReplacement("zzz")
        composeRule.onNodeWithTag("merchants_no_results").assertIsDisplayed()
        composeRule.onNodeWithText(MerchantsText.NO_RESULTS_MESSAGE).assertIsDisplayed()

        composeRule.onNodeWithTag("merchant_search_clear").performClick()
        composeRule.onNodeWithTag("merchants_list").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_row_merchant-metro").assertIsDisplayed()
    }

    @Test
    fun editOpensFullScreenEditorPrefilledReadOnlyNameAndSaves() {
        var saves = 0
        setContent(baseState(), onSave = { saves += 1 })

        composeRule.onNodeWithTag("merchant_row_merchant-flash").performClick()
        composeRule.onNodeWithTag("merchant_edit_dialog").assertIsDisplayed()
        // The editor owns a top app bar and a sticky save bar, not a dialog card.
        composeRule.onNodeWithText(MerchantsText.EDIT_TITLE).assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_edit_name").assertTextContains("Flash Technolog")
        composeRule.onNodeWithTag("merchant_edit_alias").assertTextContains("Flash")
        composeRule.onNodeWithTag("merchant_edit_category").assertTextContains("Shopping")
        composeRule.onNodeWithText(MerchantsText.NAME_SUPPORT).assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_save").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_cancel").assertIsDisplayed()

        composeRule.onNodeWithTag("merchant_edit_alias").performTextReplacement("Flash Pay")
        composeRule.onNodeWithTag("merchant_save").performClick()

        assertEquals(1, saves)
        composeRule.onNodeWithTag("merchant_edit_dialog").assertDoesNotExist()
        composeRule.onNodeWithTag("screen_merchants").assertIsDisplayed()
    }

    @Test
    fun editorCloseCancelsAndReturnsToTheList() {
        val holder = setContent(baseState())

        composeRule.onNodeWithTag("merchant_row_merchant-flash").performClick()
        composeRule.onNodeWithTag("merchant_edit_dialog").assertIsDisplayed()

        composeRule.onNodeWithTag("merchant_cancel").performClick()

        assertEquals(null, holder.value.edit)
        composeRule.onNodeWithTag("merchant_edit_dialog").assertDoesNotExist()
        composeRule.onNodeWithTag("merchants_list").assertIsDisplayed()
    }

    @Test
    fun systemBackCancelsTheEditor() {
        val holder = setContent(baseState())

        composeRule.onNodeWithTag("merchant_row_merchant-flash").performClick()
        composeRule.onNodeWithTag("merchant_edit_dialog").assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitForIdle()

        assertEquals(null, holder.value.edit)
        composeRule.onNodeWithTag("merchant_edit_dialog").assertDoesNotExist()
    }

    @Test
    fun savingDisablesTheCloseAndSaveActions() {
        setContent(
            baseState(
                edit = MerchantEditState(
                    merchantId = flash.id,
                    name = flash.name,
                    alias = flash.alias.orEmpty(),
                    categoryId = shopping.id,
                ),
                saving = true,
            ),
        )

        composeRule.onNodeWithTag("merchant_save").assertIsNotEnabled()
        composeRule.onNodeWithTag("merchant_cancel").assertIsNotEnabled()
    }

    @Test
    fun editorShowsInlineFieldErrors() {
        setContent(
            baseState(
                edit = MerchantEditState(
                    merchantId = flash.id,
                    name = flash.name,
                    alias = "Flash",
                    categoryId = shopping.id,
                    aliasError = "Use 120 characters or fewer.",
                    categoryError = "That category no longer exists.",
                    generalError = MerchantsText.SAVE_ERROR,
                ),
            ),
        )

        composeRule.onNodeWithText("Use 120 characters or fewer.").assertIsDisplayed()
        composeRule.onNodeWithText("That category no longer exists.").assertIsDisplayed()
        composeRule.onNodeWithText(MerchantsText.SAVE_ERROR).assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_save").assertIsDisplayed()
    }

    @Test
    fun loadingEmptyAndErrorStatesAreRepresented() {
        val holder = setContent(MerchantsUiState())
        composeRule.onNodeWithTag("merchants_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("merchants_empty").assertDoesNotExist()

        holder.value = MerchantsUiState(loading = false)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merchants_empty").assertIsDisplayed()
        composeRule.onNodeWithText(MerchantsText.EMPTY_MESSAGE).assertIsDisplayed()

        holder.value = MerchantsUiState(
            loading = false,
            loadError = MerchantsText.LOAD_ERROR,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merchants_error").assertIsDisplayed()
        composeRule.onNodeWithText(MerchantsText.LOAD_ERROR).assertIsDisplayed()
    }

    @Test
    fun savedMessageIsShownAndDismissed() {
        val holder = setContent(baseState(message = MerchantsText.SAVED_MESSAGE))

        composeRule.onNodeWithTag("merchants_message").assertIsDisplayed()
        composeRule.onNodeWithText(MerchantsText.SAVED_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss").performClick()

        assertEquals(null, holder.value.message)
    }

    @Test
    fun listDoesNotExposeAnySmsOrSecretText() {
        setContent(baseState())

        composeRule.onNodeWithText("Flash").assertIsDisplayed()
        composeRule.onAllNodesWithText("synthetic body").assertCountEquals(0)
        composeRule.onAllNodesWithText("token").assertCountEquals(0)
    }
}
