package com.expensetracker.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val DefaultTypography = Typography()

/**
 * Material 3 type scale with the ledger's weights. Sizes and line heights stay
 * on the default scale; only the heading, body, and label weights differ.
 */
internal val ExpensesTypography: Typography = DefaultTypography.copy(
    titleLarge = DefaultTypography.titleLarge.copy(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = DefaultTypography.titleMedium.copy(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = DefaultTypography.titleSmall.copy(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyMedium = DefaultTypography.bodyMedium.copy(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = DefaultTypography.bodySmall.copy(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelMedium = DefaultTypography.labelMedium.copy(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = DefaultTypography.labelSmall.copy(
        fontSize = 11.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
)

/**
 * Amounts: 16 sp semibold with tabular figures, so digits keep their column
 * while values scroll and update.
 */
val AmountTextStyle: TextStyle = ExpensesTypography.titleMedium.copy(
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

/** Large amount used by the transaction editor: 24 sp semibold tabular. */
val AmountLargeTextStyle: TextStyle = ExpensesTypography.headlineSmall.copy(
    fontSize = 24.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

/** Theme-friendly alias for [AmountTextStyle]. */
val Typography.Amount: TextStyle
    get() = AmountTextStyle

/** Theme-friendly alias for [AmountLargeTextStyle]. */
val Typography.AmountLarge: TextStyle
    get() = AmountLargeTextStyle
