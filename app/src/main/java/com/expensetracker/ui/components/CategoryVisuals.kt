package com.expensetracker.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.expensetracker.R
import com.expensetracker.data.local.SeedData

/** One icon key that can be stored on a category row. */
data class CategoryIconOption(
    val key: String,
    @DrawableRes val iconRes: Int,
    val label: String,
)

/** One authored color; [hex] is exactly what is stored in the database. */
data class CategoryColorOption(
    val hex: String,
    val label: String,
)

/**
 * The authored category appearance palette.
 *
 * The keys and hex values are persisted data, not theme roles, so they cannot
 * be read from `MaterialTheme` inside a composable. Every color is taken from
 * the DESIGN.md palette (ink-green primary/secondary, amber tertiary, error
 * clay, deep teal, slate); the old Material purple `#6750A4` is deliberately
 * absent so it can never be chosen for a new category.
 *
 * Icons are the single authored 24 dp filled family already used by the app.
 */
object CategoryVisuals {

    const val DEFAULT_ICON_KEY: String = SeedData.DEFAULT_CATEGORY_ICON
    const val DEFAULT_COLOR_HEX: String = SeedData.DEFAULT_CATEGORY_COLOR

    val icons: List<CategoryIconOption> = listOf(
        CategoryIconOption(DEFAULT_ICON_KEY, R.drawable.ic_receipt_long, "General"),
        CategoryIconOption("basket", R.drawable.ic_cat_basket, "Groceries"),
        CategoryIconOption("food", R.drawable.ic_cat_food, "Dining"),
        CategoryIconOption("transport", R.drawable.ic_cat_transport, "Transport"),
        CategoryIconOption("home", R.drawable.ic_cat_home, "Home"),
        CategoryIconOption("health", R.drawable.ic_cat_health, "Health"),
        CategoryIconOption("travel", R.drawable.ic_cat_travel, "Travel"),
        CategoryIconOption("finance", R.drawable.ic_cat_finance, "Fees & income"),
        CategoryIconOption("subscriptions", R.drawable.ic_cat_subscriptions, "Subscriptions"),
        CategoryIconOption("other", R.drawable.ic_cat_other, "Other"),
    )

    /**
     * Six swatches. All are dark enough for a white glyph on top, in both
     * themes, so the icon never loses contrast.
     */
    val colors: List<CategoryColorOption> = listOf(
        CategoryColorOption(DEFAULT_COLOR_HEX, "Ink green"),
        CategoryColorOption("#4B635B", "Sage"),
        CategoryColorOption("#7A5900", "Amber"),
        CategoryColorOption("#B3261E", "Clay"),
        CategoryColorOption("#005142", "Deep teal"),
        CategoryColorOption("#3F4944", "Slate"),
    )

    fun iconRes(key: String?): Int =
        icons.firstOrNull { it.key == key }?.iconRes ?: R.drawable.ic_receipt_long

    fun iconLabel(key: String?): String =
        icons.firstOrNull { it.key == key }?.label ?: "General"

    fun isKnownIcon(key: String?): Boolean = icons.any { it.key == key }

    fun isKnownColor(hex: String?): Boolean =
        colors.any { it.hex.equals(hex, ignoreCase = true) }

    /** Parses a stored/legacy hex; data outside the palette still renders. */
    fun color(hex: String?, fallback: Color): Color {
        val value = hex?.trim().orEmpty()
        if (!HEX_PATTERN.matches(value)) return fallback
        return try {
            Color(android.graphics.Color.parseColor(value))
        } catch (_: IllegalArgumentException) {
            fallback
        }
    }

    /**
     * Text that always accompanies the swatch, so color is never the only
     * signal for TalkBack or for anyone who cannot distinguish hues.
     */
    fun colorLabel(hex: String?): String =
        colors.firstOrNull { it.hex.equals(hex, ignoreCase = true) }?.label ?: "Custom"

    private val HEX_PATTERN = Regex("^#[0-9A-Fa-f]{6}$")
}
