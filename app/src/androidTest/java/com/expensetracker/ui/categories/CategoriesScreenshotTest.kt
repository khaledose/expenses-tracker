package com.expensetracker.ui.categories

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.io.File
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Captures light/dark/font-scale-1.3 evidence for the Categories surface. The
 * screen is hosted directly, so the list, the full-screen add/edit editor, and
 * the remove/reassign confirmation dialog all render exactly as they will in
 * the app. PNGs land in the app's external files directory and are pulled by
 * the validation step.
 */
@RunWith(AndroidJUnit4::class)
class CategoriesScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private enum class Mode { LIST, FORM, DELETE }

    private data class Shot(
        val mode: Mode,
        val dark: Boolean = false,
        val fontScale: Float = 1f,
    )

    private val shot = mutableStateOf(Shot(Mode.LIST))

    private val now = Instant.parse("2026-11-25T10:00:00Z")

    private fun record(
        id: String,
        name: String,
        icon: String,
        color: String,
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

    private val categories = listOf(
        record("category-groceries", "Groceries", "basket", "#006B57", Category.GROCERIES.name),
        record("category-dining", "Dining", "food", "#7A5900", Category.DINING.name),
        record("category-transport", "Transport", "transport", "#4B635B", Category.TRANSPORT.name),
        record("category-health", "Health", "health", "#B3261E", Category.HEALTH.name),
        record("category-travel", "Travel", "travel", "#005142", Category.TRAVEL.name),
        record("category-pets", "Pets", "other", "#3F4944"),
        record("category-other", "Other", "other", "#3F4944", Category.OTHER.name),
    )

    private fun rows(): List<CategoryRowDisplay> = listOf(
        row(categories[0], transactions = 12, hasBudget = true),
        row(categories[1], transactions = 5, hasBudget = true),
        row(categories[2], transactions = 8, hasBudget = false),
        row(categories[3], transactions = 3, hasBudget = false),
        row(categories[4], transactions = 1, hasBudget = false),
        row(categories[5], transactions = 0, hasBudget = false),
        row(categories[6], transactions = 2, hasBudget = false),
    )

    private fun row(
        record: CategoryRecord,
        transactions: Int,
        hasBudget: Boolean,
    ) = CategoryRowDisplay(
        id = record.id,
        name = record.name,
        iconKey = record.icon,
        colorHex = record.color,
        systemKey = record.systemKey,
        transactionCount = transactions,
        hasBudget = hasBudget,
    )

    private fun state(mode: Mode): CategoriesUiState = CategoriesUiState(
        loading = false,
        categories = categories,
        rows = rows(),
        form = if (mode == Mode.FORM) {
            CategoryFormState(
                categoryId = "category-pets",
                name = "Pets",
                iconKey = "other",
                colorHex = "#4B635B",
            )
        } else {
            null
        },
        delete = if (mode == Mode.DELETE) {
            CategoryDeleteState(
                categoryId = categories[0].id,
                categoryName = categories[0].name,
                hasBudget = true,
                destinationId = categories[1].id,
            )
        } else {
            null
        },
    )

    @Test
    fun capturesCategoriesInLightDarkAndLargeFont() {
        setContent()

        capture("categories_list_light.png", Shot(Mode.LIST))
        capture("categories_list_dark.png", Shot(Mode.LIST, dark = true))
        capture("categories_list_font1.3.png", Shot(Mode.LIST, fontScale = 1.3f))
        capture("category_form_light.png", Shot(Mode.FORM))
        capture("category_form_dark.png", Shot(Mode.FORM, dark = true))
        capture("category_delete_light.png", Shot(Mode.DELETE))
    }

    @Test
    fun capturesCategoryDialogsAtLargeFont() {
        // The form and confirmation are Dialog windows, so they read fontScale
        // from the host activity's configuration, not from the test LocalDensity.
        // Skip rather than overwrite the real 1.3 evidence with 1.0 captures.
        assumeTrue(
            "Run with system font_scale 1.3 (see docs/validation/ui-pass/README.md)",
            systemFontScale() > 1.25f,
        )
        setContent()
        capture("category_form_font1.3.png", Shot(Mode.FORM, fontScale = 1.3f))
        capture("category_delete_font1.3.png", Shot(Mode.DELETE, fontScale = 1.3f))
    }

    private fun setContent() {
        composeRule.setContent {
            val current = shot.value
            ExpensesTrackerTheme(darkTheme = current.dark) {
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = LocalDensity.current.density,
                        fontScale = current.fontScale,
                    ),
                ) {
                    CategoriesContent(
                        state = state(current.mode),
                        onBack = {},
                        actions = noOpActions(),
                    )
                }
            }
        }
    }

    private fun systemFontScale(): Float =
        InstrumentationRegistry.getInstrumentation().targetContext
            .resources.configuration.fontScale

    private fun noOpActions() = CategoriesActions(
        onAdd = {},
        onEdit = {},
        onDismissForm = {},
        onName = {},
        onIcon = {},
        onColor = {},
        onSave = {},
        onRemove = {},
        onDismissDelete = {},
        onDeleteDestination = {},
        onDeleteBudgetAction = {},
        onConfirmDelete = {},
    )

    private fun capture(name: String, target: Shot) {
        shot.value = target
        composeRule.waitForIdle()
        // Let the dialog window and its enter animation settle before capture.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        Thread.sleep(250)
        val bitmap: Bitmap = InstrumentationRegistry.getInstrumentation()
            .uiAutomation
            .takeScreenshot()
        val directory = File(
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getExternalFilesDir(null),
            "category-screens",
        ).apply { mkdirs() }
        val file = File(directory, name)
        file.outputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        assertTrue("Missing screenshot $name", file.length() > 0L)
    }
}
