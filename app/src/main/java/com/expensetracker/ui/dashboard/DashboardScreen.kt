package com.expensetracker.ui.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.expensetracker.ui.components.PlaceholderScreen

/**
 * Dashboard destination placeholder. Summary content, charts, and filters are
 * implemented by a later v5 task; the shell only owns the destination.
 */
@Composable
fun DashboardScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = "Dashboard",
        explanation = "Spending totals, category trends, and budget status for the selected period.",
        testTag = "screen_dashboard",
        modifier = modifier,
    )
}
