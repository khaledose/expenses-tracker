package com.expensetracker.ui.merchants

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
import com.expensetracker.domain.model.Merchant
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.io.File
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Captures light/dark/font-scale-1.3 evidence for the Merchants surface. The
 * screen is hosted directly so the searchable list and the full-screen editor
 * render exactly as they will in the app. PNGs land in the app's external files
 * directory and are pulled by the validation step.
 */
@RunWith(AndroidJUnit4::class)
class MerchantsScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private enum class Mode { LIST, EDIT }

    private data class Shot(
        val mode: Mode,
        val dark: Boolean = false,
        val fontScale: Float = 1f,
    )

    private val shot = mutableStateOf(Shot(Mode.LIST))

    private val now = Instant.parse("2026-11-26T10:00:00Z")

    private fun category(
        id: String,
        name: String,
        systemKey: String?,
        icon: String,
        color: String,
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
        category("category-shopping", "Shopping", Category.SHOPPING.name, "basket", "#006B57"),
        category("category-groceries", "Groceries", Category.GROCERIES.name, "basket", "#006B57"),
        category("category-transport", "Transport", Category.TRANSPORT.name, "transport", "#4B635B"),
        category("category-dining", "Dining", Category.DINING.name, "food", "#7A5900"),
        category("category-other", "Other", Category.OTHER.name, "other", "#3F4944"),
    )

    private fun merchant(
        id: String,
        name: String,
        alias: String?,
        categoryId: String,
    ) = Merchant(
        id = id,
        name = name,
        normalizedName = name.uppercase(),
        alias = alias,
        categoryId = categoryId,
        createdAt = now,
        updatedAt = now,
    )

    private val merchants = listOf(
        merchant("merchant-flash", "Flash Technolog", "Flash", "category-shopping"),
        merchant("merchant-metro", "Metro Market", null, "category-groceries"),
        merchant("merchant-uber", "Uber", "Ride", "category-transport"),
        merchant("merchant-koshary", "Koshary El Tahrir", null, "category-dining"),
        merchant("merchant-vodafone", "Vodafone Egypt", "Vodafone", "category-other"),
    )

    private val counts = mapOf(
        "merchant-flash" to 12,
        "merchant-metro" to 8,
        "merchant-uber" to 4,
        "merchant-koshary" to 2,
        "merchant-vodafone" to 1,
    )

    private fun state(mode: Mode): MerchantsUiState = MerchantsUiState(
        loading = false,
        merchants = merchants,
        categories = categories,
        rows = buildMerchantRows(merchants, categories, counts, ""),
        edit = if (mode == Mode.EDIT) {
            MerchantEditState(
                merchantId = "merchant-flash",
                name = "Flash Technolog",
                alias = "Flash",
                categoryId = "category-shopping",
            )
        } else {
            null
        },
    )

    @Test
    fun capturesMerchantsInLightDarkAndLargeFont() {
        setContent()

        capture("merchants_list_light.png", Shot(Mode.LIST))
        capture("merchants_list_dark.png", Shot(Mode.LIST, dark = true))
        capture("merchants_list_font1.3.png", Shot(Mode.LIST, fontScale = 1.3f))
        capture("merchant_edit_light.png", Shot(Mode.EDIT))
        capture("merchant_edit_dark.png", Shot(Mode.EDIT, dark = true))
    }

    @Test
    fun capturesMerchantEditorAtLargeFont() {
        // The editor is a Dialog, so it reads fontScale from the host activity's
        // configuration instead of the test LocalDensity. Skip rather than write
        // a mislabelled 1.0 capture.
        assumeTrue(
            "Run with system font_scale 1.3 (see docs/validation/ui-pass/README.md)",
            systemFontScale() > 1.25f,
        )
        setContent()
        capture("merchant_edit_font1.3.png", Shot(Mode.EDIT, fontScale = 1.3f))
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
                    MerchantsContent(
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

    private fun noOpActions() = MerchantsActions(
        onQuery = {},
        onEdit = {},
        onDismissEdit = {},
        onAlias = {},
        onCategory = {},
        onSave = {},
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
            "merchant-screens",
        ).apply { mkdirs() }
        val file = File(directory, name)
        file.outputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        assertTrue("Missing screenshot $name", file.length() > 0L)
    }
}
