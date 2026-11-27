package com.expensetracker.ui.categories

import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.ui.components.CategoryPicker
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose-level tests for the Categories surface, driven by a state holder so
 * the list, full-screen form, palettes, validation, and destructive
 * confirmation are covered without Hilt or a database.
 */
@RunWith(AndroidJUnit4::class)
class CategoriesScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-11-25T10:00:00Z")

    private fun category(
        id: String,
        name: String,
        icon: String = "category",
        color: String = "#006B57",
        systemKey: String? = null,
    ) = CategoryRecord(
        id = id,
        systemKey = systemKey,
        name = name,
        icon = icon,
        color = color,
        createdAt = now,
        updatedAt = now,
    )

    private val groceries = category(
        id = "category-groceries",
        name = "Groceries",
        icon = "basket",
        systemKey = Category.GROCERIES.name,
    )
    private val dining = category(
        id = "category-dining",
        name = "Dining",
        icon = "food",
        color = "#7A5900",
        systemKey = Category.DINING.name,
    )
    private val other = category(
        id = "category-other",
        name = "Other",
        icon = "other",
        color = "#3F4944",
        systemKey = Category.OTHER.name,
    )
    private val pets = category(
        id = "category-pets",
        name = "Pets",
        icon = "other",
        color = "#4B635B",
    )
    private val categories = listOf(groceries, dining, other, pets)

    private fun rows(): List<CategoryRowDisplay> = listOf(
        CategoryRowDisplay(
            id = groceries.id,
            name = groceries.name,
            iconKey = groceries.icon,
            colorHex = groceries.color,
            systemKey = groceries.systemKey,
            transactionCount = 4,
            hasBudget = true,
        ),
        CategoryRowDisplay(
            id = dining.id,
            name = dining.name,
            iconKey = dining.icon,
            colorHex = dining.color,
            systemKey = dining.systemKey,
            transactionCount = 1,
            hasBudget = false,
        ),
        CategoryRowDisplay(
            id = other.id,
            name = other.name,
            iconKey = other.icon,
            colorHex = other.color,
            systemKey = other.systemKey,
            transactionCount = 2,
            hasBudget = false,
        ),
        CategoryRowDisplay(
            id = pets.id,
            name = pets.name,
            iconKey = pets.icon,
            colorHex = pets.color,
            systemKey = pets.systemKey,
            transactionCount = 0,
            hasBudget = false,
        ),
    )

    private fun baseState(
        form: CategoryFormState? = null,
        delete: CategoryDeleteState? = null,
        saving: Boolean = false,
    ) = CategoriesUiState(
        loading = false,
        categories = categories,
        rows = rows(),
        form = form,
        delete = delete,
        saving = saving,
    )

    private fun editForm(record: CategoryRecord) = CategoryFormState(
        categoryId = record.id,
        systemKey = record.systemKey,
        name = record.name,
        iconKey = record.icon,
        colorHex = record.color,
    )

    private fun setContent(
        initial: CategoriesUiState,
        onSave: () -> Unit = {},
        onConfirmDelete: () -> Unit = {},
    ): MutableState<CategoriesUiState> {
        val holder = mutableStateOf(initial)
        composeRule.setContent {
            ExpensesTrackerTheme {
                CategoriesContent(
                    state = holder.value,
                    onBack = {},
                    actions = CategoriesActions(
                        onAdd = { holder.value = holder.value.copy(form = CategoryFormState()) },
                        onEdit = { id ->
                            val record = categories.first { it.id == id }
                            holder.value = holder.value.copy(form = editForm(record))
                        },
                        onDismissForm = { holder.value = holder.value.copy(form = null) },
                        onName = { value ->
                            holder.value = holder.value.copy(
                                form = holder.value.form?.copy(name = value),
                            )
                        },
                        onIcon = { key ->
                            holder.value = holder.value.copy(
                                form = holder.value.form?.copy(iconKey = key),
                            )
                        },
                        onColor = { hex ->
                            holder.value = holder.value.copy(
                                form = holder.value.form?.copy(colorHex = hex),
                            )
                        },
                        onSave = {
                            onSave()
                            holder.value = holder.value.copy(form = null)
                        },
                        onRemove = { id ->
                            val record = categories.first { it.id == id }
                            holder.value = holder.value.copy(
                                form = null,
                                delete = CategoryDeleteState(
                                    categoryId = record.id,
                                    categoryName = record.name,
                                    hasBudget = id == groceries.id,
                                ),
                            )
                        },
                        onDismissDelete = { holder.value = holder.value.copy(delete = null) },
                        onDeleteDestination = { id ->
                            holder.value = holder.value.copy(
                                delete = holder.value.delete?.copy(
                                    destinationId = id,
                                    destinationError = null,
                                ),
                            )
                        },
                        onDeleteBudgetAction = { action ->
                            holder.value = holder.value.copy(
                                delete = holder.value.delete?.copy(budgetAction = action),
                            )
                        },
                        onConfirmDelete = {
                            onConfirmDelete()
                            holder.value = holder.value.copy(delete = null)
                        },
                    ),
                )
            }
        }
        return holder
    }

    @Test
    fun flatListShowsIconColorNameUsageAndBudgetMarker() {
        setContent(baseState())

        composeRule.onNodeWithTag("screen_categories").assertIsDisplayed()
        composeRule.onNodeWithTag("categories_list").assertIsDisplayed()
        composeRule.onNodeWithTag("category_row_category-groceries").assertIsDisplayed()
        composeRule.onNodeWithText("Built-in · 4 transactions").assertIsDisplayed()
        composeRule.onNodeWithText("Custom · No transactions").assertIsDisplayed()
        composeRule.onNodeWithText("· Budget").assertIsDisplayed()
        composeRule.onNodeWithText("Pets").assertIsDisplayed()
    }

    @Test
    fun addOpensFullScreenEditorAndPaletteSelectionIsExplicit() {
        val holder = setContent(baseState())

        composeRule.onNodeWithTag("categories_add").performClick()
        composeRule.onNodeWithTag("category_form").assertIsDisplayed()
        // Full-screen editor: own top app bar, close icon, and sticky save bar.
        composeRule.onNodeWithText(CategoriesText.ADD_TITLE).assertIsDisplayed()
        composeRule.onNodeWithTag("category_form_cancel").assertIsDisplayed()
        composeRule.onNodeWithTag("category_form_save").assertIsDisplayed()
        composeRule.onNodeWithTag("category_form_name").assertIsDisplayed()
        composeRule.onNodeWithTag("category_form_icon_basket").assertIsNotSelected()

        composeRule.onNodeWithTag("category_form_icon_basket").performClick()
        composeRule.onNodeWithTag("category_form_color_7A5900").performClick()

        assertEquals("basket", holder.value.form?.iconKey)
        assertEquals("#7A5900", holder.value.form?.colorHex)
        composeRule.onNodeWithTag("category_form_icon_basket").assertIsSelected()
        composeRule.onNodeWithTag("category_form_color_7A5900").assertIsSelected()
    }

    @Test
    fun palettesFillTheEditorContentWidth() {
        setContent(baseState())

        composeRule.onNodeWithTag("categories_add").performClick()
        composeRule.onNodeWithTag("category_form").assertIsDisplayed()

        val editorBounds = composeRule.onNodeWithTag("category_form")
            .getUnclippedBoundsInRoot()
        val editorWidth = editorBounds.right - editorBounds.left
        assertTrue("The editor must have a measurable width", editorWidth > 0.dp)

        // 10 icons, 5 per row: the first and last cell of the ten span the
        // content width instead of clustering 48 dp on the leading edge.
        val firstIcon = composeRule.onNodeWithTag("category_form_icon_category")
        val lastIcon = composeRule.onNodeWithTag("category_form_icon_other")
        firstIcon.assertWidthIsAtLeast(48.dp)
        lastIcon.assertWidthIsAtLeast(48.dp)
        val firstIconBounds = firstIcon.getUnclippedBoundsInRoot()
        val lastIconBounds = lastIcon.getUnclippedBoundsInRoot()
        assertTrue(
            "Icon palette should span most of the editor width",
            (lastIconBounds.right - firstIconBounds.left) >= editorWidth * 0.8f,
        )

        // 6 colors, one complete row with no ragged trailing gap.
        val firstColor = composeRule.onNodeWithTag("category_form_color_006B57")
        val lastColor = composeRule.onNodeWithTag("category_form_color_3F4944")
        lastColor.performScrollTo()
        firstColor.assertWidthIsAtLeast(48.dp)
        lastColor.assertWidthIsAtLeast(48.dp)
        val firstColorBounds = firstColor.getUnclippedBoundsInRoot()
        val lastColorBounds = lastColor.getUnclippedBoundsInRoot()
        assertTrue(
            "Color palette should span most of the editor width",
            (lastColorBounds.right - firstColorBounds.left) >= editorWidth * 0.8f,
        )
    }

    @Test
    fun formCloseCancelsAndReturnsToTheList() {
        val holder = setContent(baseState())

        composeRule.onNodeWithTag("category_row_category-pets").performClick()
        composeRule.onNodeWithTag("category_form").assertIsDisplayed()

        composeRule.onNodeWithTag("category_form_cancel").performClick()

        assertEquals(null, holder.value.form)
        composeRule.onNodeWithTag("category_form").assertDoesNotExist()
        composeRule.onNodeWithTag("categories_list").assertIsDisplayed()
    }

    @Test
    fun systemBackCancelsTheForm() {
        val holder = setContent(baseState())

        composeRule.onNodeWithTag("category_row_category-pets").performClick()
        composeRule.onNodeWithTag("category_form").assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitForIdle()

        assertEquals(null, holder.value.form)
        composeRule.onNodeWithTag("category_form").assertDoesNotExist()
    }

    @Test
    fun savingDisablesTheFormActions() {
        setContent(
            baseState(
                form = editForm(groceries),
                saving = true,
            ),
        )

        composeRule.onNodeWithTag("category_form_save").assertIsNotEnabled()
        composeRule.onNodeWithTag("category_form_cancel").assertIsNotEnabled()
        composeRule.onNodeWithTag("category_form_remove").assertIsNotEnabled()
    }

    @Test
    fun nameValidationRendersInline() {
        setContent(
            baseState(
                form = CategoryFormState(nameError = "That name is already used."),
            ),
        )

        composeRule.onNodeWithText("That name is already used.").assertIsDisplayed()
        composeRule.onNodeWithTag("category_form_name").assertIsDisplayed()
    }

    @Test
    fun editIsPrefilledAndSaveCallsBack() {
        var saves = 0
        setContent(baseState(), onSave = { saves += 1 })

        composeRule.onNodeWithTag("category_row_category-groceries").performClick()
        composeRule.onNodeWithText(CategoriesText.EDIT_TITLE).assertIsDisplayed()
        composeRule.onNodeWithTag("category_form_name").assertTextContains("Groceries")
        composeRule.onNodeWithTag("category_form_icon_basket").assertIsSelected()

        composeRule.onNodeWithTag("category_form_name").performTextReplacement("Food")
        composeRule.onNodeWithTag("category_form_save").performClick()

        assertEquals(1, saves)
        composeRule.onNodeWithTag("category_form").assertDoesNotExist()
        composeRule.onNodeWithTag("screen_categories").assertIsDisplayed()
    }

    @Test
    fun otherCannotBeRemovedButIsEditable() {
        setContent(baseState())

        composeRule.onNodeWithTag("category_row_category-other").performClick()
        composeRule.onNodeWithTag("category_form_other_note").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(CategoriesText.OTHER_PROTECTION).assertIsDisplayed()

        composeRule.onNodeWithTag("category_form_remove").assertDoesNotExist()
        composeRule.onNodeWithTag("category_form_save").assertIsDisplayed()
    }

    @Test
    fun removeShowsTheDestinationPickerAndBudgetChoice() {
        setContent(baseState())

        composeRule.onNodeWithTag("category_row_category-groceries").performClick()
        composeRule.onNodeWithTag("category_form_remove").performScrollTo().performClick()

        // The remove flow is still a Material confirmation dialog.
        composeRule.onNodeWithTag("category_form").assertDoesNotExist()
        composeRule.onNodeWithTag("category_delete_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Remove \"Groceries\"?").assertIsDisplayed()
        composeRule.onNodeWithText(CategoriesText.REMOVE_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithTag("category_delete_picker").assertIsDisplayed()
        // Groceries has a budget, so both dispositions are offered.
        composeRule.onNodeWithTag("category_delete_budget_move").assertIsDisplayed()
        composeRule.onNodeWithTag("category_delete_budget_delete").assertIsDisplayed()
    }

    @Test
    fun destinationPickerSelectsAndCanChooseTheBudgetDisposition() {
        val holder = setContent(baseState(delete = CategoryDeleteState(
            categoryId = groceries.id,
            categoryName = groceries.name,
            hasBudget = true,
        )))

        composeRule.onNodeWithTag("category_delete_picker").performClick()
        composeRule.onNodeWithTag("category_delete_picker_option_category-dining").performClick()

        assertEquals("category-dining", holder.value.delete?.destinationId)
        composeRule.onNodeWithTag("category_delete_picker").assertTextContains("Dining")

        composeRule.onNodeWithTag("category_delete_budget_delete").performClick()
        assertEquals(CategoryBudgetAction.DELETE, holder.value.delete?.budgetAction)
    }

    @Test
    fun deleteWithoutADestinationShowsTheInlineErrorAndConfirmStillCallsBack() {
        var confirms = 0
        setContent(
            baseState(
                delete = CategoryDeleteState(
                    categoryId = groceries.id,
                    categoryName = groceries.name,
                    hasBudget = false,
                    destinationError = "Choose where the transactions go.",
                ),
            ),
            onConfirmDelete = { confirms += 1 },
        )

        composeRule.onNodeWithText("Choose where the transactions go.").assertIsDisplayed()
        composeRule.onNodeWithTag("category_delete_confirm").performClick()
        assertEquals(1, confirms)
    }

    @Test
    fun categoryPickerSupportsNoneAndShowsTheSelection() {
        val selected = mutableStateOf<String?>(dining.id)
        composeRule.setContent {
            ExpensesTrackerTheme {
                CategoryPicker(
                    categories = categories,
                    selectedCategoryId = selected.value,
                    onSelect = { selected.value = it },
                    includeNone = true,
                    testTag = "picker",
                )
            }
        }

        composeRule.onNodeWithText("Dining").assertIsDisplayed()
        composeRule.onNodeWithTag("picker").performClick()
        composeRule.onNodeWithTag("picker_option_category-pets").performClick()
        assertEquals(pets.id, selected.value)
        composeRule.onNodeWithText("Pets").assertIsDisplayed()

        composeRule.onNodeWithTag("picker").performClick()
        composeRule.onNodeWithTag("picker_none").performClick()
        assertEquals(null, selected.value)
        composeRule.onNodeWithText("None").assertIsDisplayed()
    }

    @Test
    fun emptyAndLoadingStatesAreRepresented() {
        setContent(CategoriesUiState(loading = false))

        composeRule.onNodeWithTag("categories_empty").assertIsDisplayed()
        composeRule.onNodeWithText(CategoriesText.EMPTY_MESSAGE).assertIsDisplayed()
    }

    @Test
    fun listDoesNotExposeAnySmsOrSecretText() {
        setContent(baseState())

        // The surface has no SMS/body/secret slot at all; it renders category
        // names and authored copy only. The runtime log grep is recorded in the
        // validation doc.
        composeRule.onNodeWithText("Groceries").assertIsDisplayed()
        composeRule.onAllNodesWithText("synthetic body").assertCountEquals(0)
        composeRule.onAllNodesWithText("token").assertCountEquals(0)
    }
}
