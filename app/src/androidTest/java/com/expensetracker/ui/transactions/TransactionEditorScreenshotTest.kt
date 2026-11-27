package com.expensetracker.ui.transactions

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.expensetracker.data.repository.TransactionEditorOptions
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * Captures the Add transaction editor in light, dark, and font scale 1.3.
 *
 * Light/dark are captured with a test-local density at normal scale. The large
 * font shot is a separate method because a Dialog window reads its density from
 * the hosting activity: run it after `adb shell settings put system font_scale
 * 1.3`, then restore the setting. PNGs land in the app's external files
 * directory for the validation script.
 */
class TransactionEditorScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val dark = mutableStateOf(false)

    @Test
    fun capturesLightAndDark() {
        composeRule.setContent {
            ExpensesTrackerTheme(darkTheme = dark.value) {
                TransactionCreateScreen(
                    options = options(),
                    saving = false,
                    onDismiss = {},
                    onSave = {},
                    today = LocalDate.of(2026, 11, 26),
                    now = LocalTime.of(9, 5),
                )
            }
        }

        composeRule.onNodeWithText("Type").assertIsDisplayed()
        composeRule.onNodeWithTag("create_reference").assertExists()

        capture("editor_light.png", dark = false)
        capture("editor_dark.png", dark = true)
    }

    @Test
    fun capturesLargeFont() {
        // The Dialog reads fontScale from the host activity's configuration, not
        // from the test's LocalDensity, so this shot needs the system font scale
        // at 1.3. Skip instead of writing a mislabelled 1.0 capture.
        assumeTrue(
            "Run with system font_scale 1.3 (see docs/validation/ui-pass/README.md)",
            systemFontScale() > 1.25f,
        )
        composeRule.setContent {
            ExpensesTrackerTheme(darkTheme = false) {
                TransactionCreateScreen(
                    options = options(),
                    saving = false,
                    onDismiss = {},
                    onSave = {},
                    today = LocalDate.of(2026, 11, 26),
                    now = LocalTime.of(9, 5),
                )
            }
        }

        capture("editor_font1.3.png", dark = false)
    }

    private fun capture(name: String, dark: Boolean) {
        this.dark.value = dark
        composeRule.waitForIdle()
        val bitmap: Bitmap = composeRule
            .onNodeWithTag("transaction_editor_dialog")
            .captureToImage()
            .asAndroidBitmap()
        val directory = File(
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getExternalFilesDir(null),
            "transaction-screens",
        ).apply { mkdirs() }
        val file = File(directory, name)
        file.outputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        assertTrue("Missing screenshot $name", file.length() > 0L)
    }

    private fun systemFontScale(): Float =
        InstrumentationRegistry.getInstrumentation().targetContext
            .resources.configuration.fontScale

    private fun options(): TransactionEditorOptions = TransactionEditorOptions(
        profiles = listOf(
            profile("cash", ProfileType.CASH, "Cash"),
            profile("wallet", ProfileType.WALLET, "Wallet"),
        ),
        categories = listOf(
            category("cat-groceries", Category.GROCERIES, "Groceries"),
            category("cat-dining", Category.DINING, "Dining"),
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
