package com.expensetracker.ui.budgets

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.expensetracker.ui.components.PlaceholderScreen

/**
 * Budgets destination placeholder. Budget periods, limits, and progress are
 * implemented by a later v5 task; the shell only owns the destination.
 */
@Composable
fun BudgetsScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = "Budgets",
        explanation = "Category budgets with periods, limits, and progress against spending.",
        testTag = "screen_budgets",
        modifier = modifier,
    )
}
