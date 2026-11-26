package com.expensetracker.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.domain.dashboard.DashboardBudgetSummary
import com.expensetracker.domain.dashboard.DashboardCategoryShare
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardRangePreset
import com.expensetracker.domain.dashboard.DashboardTrend
import com.expensetracker.domain.dashboard.DashboardTrendGranularity
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.ui.components.AmountText
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.CategoryVisuals
import com.expensetracker.ui.components.EmptyState
import com.expensetracker.ui.components.SectionHeader
import com.expensetracker.ui.components.buildProfilePickerOptions
import com.expensetracker.ui.theme.AmountLarge
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.min
import kotlinx.coroutines.launch

/** Every action the Dashboard needs from the ViewModel. */
internal data class DashboardActions(
    val onRangePreset: (DashboardRangePreset) -> Unit = {},
    val onCustomRange: (LocalDate?, LocalDate?) -> Unit = { _, _ -> },
    val onProfile: (ProfileFilter) -> Unit = {},
    val onCurrency: (String) -> Unit = {},
    val onClearFilters: () -> Unit = {},
    val onRetry: () -> Unit = {},
)

/**
 * Dashboard destination. The ViewModel owns filters, the D8 totals, buckets,
 * category shares, and budget standing; this surface owns layout, copy, the
 * Canvas chart, and the filter sheet.
 */
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenBudgets: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DashboardContent(
        state = state,
        actions = DashboardActions(
            onRangePreset = viewModel::setRangePreset,
            onCustomRange = viewModel::setCustomRange,
            onProfile = viewModel::setProfile,
            onCurrency = viewModel::setCurrency,
            onClearFilters = viewModel::clearFilters,
            onRetry = viewModel::retry,
        ),
        onOpenBudgets = onOpenBudgets,
        modifier = modifier,
    )
}

/** State-driven surface shared by the app, Compose tests, and screenshots. */
@Composable
internal fun DashboardContent(
    state: DashboardUiState,
    actions: DashboardActions,
    onOpenBudgets: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showFilters by remember { mutableStateOf(false) }
    val hasContent = state.categories.isNotEmpty() ||
        state.trend.buckets.isNotEmpty() ||
        state.totals.debitCount > 0 ||
        state.totals.creditMinor > 0L

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_dashboard"),
        containerColor = MaterialTheme.colorScheme.surface,
        // The shell already pads for the dock; this page owns only its own app
        // bar. Zero content insets avoid double status/navigation padding.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            DashboardTopBar(
                hasActiveFilters = state.hasActiveFilters,
                onOpenFilters = { showFilters = true },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("dashboard_list"),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                ActiveFilterRow(
                    state = state,
                    actions = actions,
                )
            }

            if (state.loading && !hasContent) {
                item { DashboardLoading() }
            } else {
                if (state.loading) {
                    item {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .testTag("dashboard_refreshing"),
                        )
                    }
                }

                state.error?.let { message ->
                    item {
                        DashboardErrorBand(
                            message = message,
                            onRetry = actions.onRetry,
                        )
                    }
                }

                if (state.error == null || hasContent) {
                    item { SummaryBand(state = state) }
                    item {
                        BudgetStatusBand(
                            summary = state.budgetSummary,
                            onOpenBudgets = onOpenBudgets,
                        )
                    }

                    if (state.isEmpty) {
                        item {
                            DashboardEmptyState(
                                state = state,
                                onShowAllTime = {
                                    actions.onRangePreset(DashboardRangePreset.ALL_TIME)
                                },
                            )
                        }
                    } else {
                        item {
                            TrendSection(
                                trend = state.trend,
                                currency = state.filter.currency,
                            )
                        }
                        if (state.categories.isNotEmpty()) {
                            item {
                                CategoryBreakdownSection(
                                    categories = state.categories,
                                    currency = state.filter.currency,
                                )
                            }
                            item {
                                TopCategoriesSection(
                                    categories = state.topCategories,
                                    currency = state.filter.currency,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilters) {
        DashboardFilterSheet(
            state = state,
            actions = actions,
            onDismiss = { showFilters = false },
        )
    }
}

@Composable
private fun DashboardTopBar(
    hasActiveFilters: Boolean,
    onOpenFilters: () -> Unit,
) {
    AppTopAppBar(
        title = DashboardText.TITLE,
        actions = {
            IconButton(
                onClick = onOpenFilters,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("dashboard_filter"),
            ) {
                BadgedBox(
                    badge = {
                        if (hasActiveFilters) {
                            Badge(modifier = Modifier.testTag("dashboard_filter_badge"))
                        }
                    },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_filter_list),
                        contentDescription = if (hasActiveFilters) {
                            DashboardText.FILTER_ACTION_ACTIVE
                        } else {
                            DashboardText.FILTER_ACTION
                        },
                    )
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveFilterRow(
    state: DashboardUiState,
    actions: DashboardActions,
) {
    val profileLabel = DashboardText.profileChipLabel(
        filter = state.filter.profile,
        profiles = state.profiles,
    )
    val showCurrency = !state.filter.currency.equals(
        state.defaultCurrency,
        ignoreCase = true,
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
            .testTag("dashboard_active_filters"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InputChip(
            selected = true,
            onClick = { actions.onRangePreset(DashboardRangePreset.THIS_MONTH) },
            label = {
                Text(
                    text = DashboardText.periodChipLabel(
                        preset = state.filter.rangePreset,
                        range = state.range,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingIcon = {
                // The default This month chip is context, not a removable
                // filter; the close affordance appears only when it differs.
                if (state.filter.rangePreset != DashboardRangePreset.THIS_MONTH) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            },
            modifier = Modifier
                .testTag("dashboard_filter_active_period")
                .semantics {
                    contentDescription = if (
                        state.filter.rangePreset == DashboardRangePreset.THIS_MONTH
                    ) {
                        "Period. This month"
                    } else {
                        "Remove period filter. " +
                            DashboardText.periodChipLabel(
                                state.filter.rangePreset,
                                state.range,
                            )
                    }
                },
        )
        // Removing the period always returns to the default This month window;
        // profile and currency removal always returns to their defaults too.

        if (profileLabel != null) {
            InputChip(
                selected = true,
                onClick = { actions.onProfile(ProfileFilter.All) },
                label = { Text(profileLabel, maxLines = 1) },
                trailingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier
                    .testTag("dashboard_filter_active_profile")
                    .semantics {
                        contentDescription = "Remove profile filter. $profileLabel"
                    },
            )
        }

        if (showCurrency) {
            InputChip(
                selected = true,
                onClick = { actions.onCurrency(state.defaultCurrency) },
                label = { Text(state.filter.currency) },
                trailingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier
                    .testTag("dashboard_filter_active_currency")
                    .semantics {
                        contentDescription =
                            "Remove currency filter. ${state.filter.currency}"
                    },
            )
        }

        if (state.hasActiveFilters) {
            TextButton(
                onClick = actions.onClearFilters,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dashboard_clear_filters"),
            ) {
                Text(DashboardText.CLEAR_FILTERS)
            }
        }
    }
}

@Composable
private fun DashboardLoading() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp)
            .testTag("dashboard_loading"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(32.dp))
        Text(
            text = DashboardText.LOADING,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DashboardErrorBand(
    message: String,
    onRetry: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("dashboard_error"),
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = DashboardText.LOAD_ERROR_TITLE,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            TextButton(
                onClick = onRetry,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dashboard_retry"),
            ) {
                Text(DashboardText.RETRY)
            }
        }
    }
}

@Composable
private fun SummaryBand(state: DashboardUiState) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("dashboard_summary"),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = DashboardText.TOTAL_SPEND,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AmountText(
                amount = DashboardText.formatMoney(
                    state.totals.debitMinor,
                    state.filter.currency,
                ),
                style = MaterialTheme.typography.AmountLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_total_spend"),
            )
            Text(
                text = DashboardText.rangeLabel(state.range),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("dashboard_period"),
            )
            Text(
                text = DashboardText.debitCountLabel(state.totals.debitCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("dashboard_debit_count"),
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = DashboardText.INCOME,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = DashboardText.INCOME_SUPPORT,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AmountText(
                    amount = DashboardText.formatMoney(
                        state.totals.creditMinor,
                        state.filter.currency,
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    modifier = Modifier.testTag("dashboard_income"),
                )
            }

            Text(
                text = DashboardText.D8_NOTE,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .testTag("dashboard_d8_note"),
            )
        }
    }
}

@Composable
private fun BudgetStatusBand(
    summary: DashboardBudgetSummary,
    onOpenBudgets: () -> Unit,
) {
    Surface(
        onClick = onOpenBudgets,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .testTag("dashboard_budget_band")
            .semantics {
                role = Role.Button
                contentDescription = DashboardText.BUDGETS + ". " +
                    DashboardText.budgetCountsLabel(summary) + ". " +
                    DashboardText.BUDGETS_OPEN
            },
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = DashboardText.BUDGETS,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = DashboardText.BUDGETS_OPEN,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            when {
                summary.isEmpty -> Text(
                    text = DashboardText.BUDGET_EMPTY,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("dashboard_budget_empty"),
                )

                summary.activeCount == 0 -> Text(
                    text = DashboardText.BUDGET_NO_ACTIVE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("dashboard_budget_empty"),
                )

                else -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_budget_counts"),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        BudgetCount(
                            count = summary.onTrackCount,
                            label = DashboardText.BUDGET_ON_TRACK,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_budget_on_track"),
                        )
                        BudgetCount(
                            count = summary.nearLimitCount,
                            label = DashboardText.BUDGET_NEAR,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_budget_near"),
                        )
                        BudgetCount(
                            count = summary.exceededCount,
                            label = DashboardText.BUDGET_OVER,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_budget_over"),
                        )
                    }

                    if (summary.totalLimitMinor > 0L) {
                        val fraction = (
                            summary.totalSpentMinor.toFloat() /
                                summary.totalLimitMinor.toFloat()
                            ).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .testTag("dashboard_budget_progress"),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            strokeCap = StrokeCap.Round,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }

                    Text(
                        text = DashboardText.budgetTotalsLabel(summary),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        modifier = Modifier.testTag("dashboard_budget_totals"),
                    )
                }
            }
        }
    }
}

@Composable
private fun BudgetCount(
    count: Int,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.semantics(mergeDescendants = true) {}) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleMedium,
            color = color,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TrendSection(
    trend: DashboardTrend,
    currency: String,
) {
    SectionHeader(
        title = DashboardText.trendTitle(trend.granularity),
        supporting = if (trend.isEmpty) {
            null
        } else {
            val peak = trend.buckets.maxByOrNull { it.spendMinor }
            peak?.let {
                "Peak ${DashboardText.dateLabel(it.start)} · " +
                    DashboardText.formatMoney(it.spendMinor, currency)
            }
        },
    )

    if (trend.isEmpty) {
        Text(
            text = DashboardText.TREND_EMPTY,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .testTag("dashboard_trend_empty"),
        )
        return
    }

    val summary = DashboardText.trendSummary(trend, currency)
    val labels = DashboardText.axisLabels(trend.buckets)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(60.dp)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = DashboardText.axisAmount(trend.maxSpendMinor, currency),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "0",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            TrendCanvas(
                trend = trend,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("dashboard_trend_chart")
                    .semantics { contentDescription = summary },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 68.dp, top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            labels.forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 8.dp)
                .testTag("dashboard_trend_summary"),
        )
    }
}

/**
 * Bars for daily/weekly buckets and a line for monthly buckets. The chart is
 * Canvas-only, has explicit axis labels outside the canvas, and exposes a text
 * summary so it is readable without color or sight.
 */
@Composable
private fun TrendCanvas(
    trend: DashboardTrend,
    modifier: Modifier = Modifier,
) {
    val barColor = MaterialTheme.colorScheme.primary
    val zeroColor = MaterialTheme.colorScheme.outline
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    Canvas(modifier = modifier) {
        val buckets = trend.buckets
        if (buckets.isEmpty() || trend.maxSpendMinor <= 0L) return@Canvas

        val plotBottom = size.height
        val gridLevels = listOf(0f, 0.5f, 1f)
        gridLevels.forEach { level ->
            val y = plotBottom - (plotBottom * level)
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val slot = size.width / buckets.size
        if (trend.granularity == DashboardTrendGranularity.MONTHLY) {
            val points = buckets.mapIndexed { index, bucket ->
                val ratio = bucket.spendMinor.toFloat() / trend.maxSpendMinor.toFloat()
                Offset(
                    x = (index * slot) + (slot / 2f),
                    y = plotBottom - (plotBottom * ratio.coerceIn(0f, 1f)),
                )
            }
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { point -> lineTo(point.x, point.y) }
            }
            drawPath(
                path = path,
                color = barColor,
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
            if (points.size <= 24) {
                points.forEach { point ->
                    drawCircle(
                        color = barColor,
                        radius = 2.5.dp.toPx(),
                        center = point,
                    )
                }
            }
            return@Canvas
        }

        val gap = if (buckets.size > 30) 1.dp.toPx() else 2.dp.toPx()
        val barWidth = (slot - gap).coerceAtLeast(1.dp.toPx())
        buckets.forEachIndexed { index, bucket ->
            val ratio = bucket.spendMinor.toFloat() / trend.maxSpendMinor.toFloat()
            val height = if (bucket.spendMinor > 0L) {
                (plotBottom * ratio.coerceIn(0f, 1f))
                    .coerceAtLeast(2.dp.toPx())
            } else {
                1.dp.toPx()
            }
            val left = (index * slot) + ((slot - barWidth) / 2f)
            drawRoundRect(
                color = if (bucket.spendMinor > 0L) barColor else zeroColor,
                topLeft = Offset(left, plotBottom - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(
                    x = min(2.dp.toPx(), barWidth / 2f),
                    y = min(2.dp.toPx(), barWidth / 2f),
                ),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryBreakdownSection(
    categories: List<DashboardCategoryShare>,
    currency: String,
) {
    val segments = remember(categories) {
        DashboardText.bandSegments(categories).filter { it.spendMinor > 0L }
    }

    SectionHeader(
        title = DashboardText.CATEGORY_BREAKDOWN,
        supporting = DashboardText.CATEGORY_LEGEND_SUPPORT,
    )

    if (segments.isEmpty()) {
        Text(
            text = DashboardText.TREND_EMPTY,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        return
    }

    val fallback = MaterialTheme.colorScheme.primary
    val otherFallback = MaterialTheme.colorScheme.surfaceVariant
    val bandDescription = segments.joinToString(separator = ", ") { segment ->
        "${segment.name} ${DashboardText.shareLabel(segment.share, segment.spendMinor)}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .testTag("dashboard_category_band")
                .semantics { contentDescription = "Category breakdown: $bandDescription" },
        ) {
            segments.forEach { segment ->
                val weight = segment.share.coerceAtLeast(0.001f)
                Box(
                    modifier = Modifier
                        .weight(weight)
                        .fillMaxHeight()
                        .padding(horizontal = 1.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            CategoryVisuals.color(
                                hex = segment.colorHex,
                                fallback = if (segment.isOther) otherFallback else fallback,
                            ),
                        ),
                )
            }
        }

        segments.forEach { segment ->
            CategoryLegendRow(
                segment = segment,
                currency = currency,
                fallback = if (segment.isOther) otherFallback else fallback,
            )
        }
    }
}

@Composable
private fun CategoryLegendRow(
    segment: DashboardText.BandSegment,
    currency: String,
    fallback: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_category_legend_${segment.key}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(CategoryVisuals.color(segment.colorHex, fallback)),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = segment.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("dashboard_category_legend_name_${segment.key}"),
            )
            Text(
                text = "${DashboardText.shareLabel(segment.share, segment.spendMinor)} · " +
                    DashboardText.transactionCountLabel(segment.count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AmountText(
            amount = DashboardText.formatMoney(segment.spendMinor, currency),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFeatureSettings = "tnum",
            ),
            modifier = Modifier.testTag("dashboard_category_legend_amount_${segment.key}"),
        )
    }
}

@Composable
private fun TopCategoriesSection(
    categories: List<DashboardCategoryShare>,
    currency: String,
) {
    if (categories.isEmpty()) return

    SectionHeader(title = DashboardText.TOP_CATEGORIES)

    val fallback = MaterialTheme.colorScheme.primary
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        categories.forEachIndexed { index, category ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp)
                    .testTag("dashboard_top_category_${category.key}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = (index + 1).toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(16.dp),
                )
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(CategoryVisuals.color(category.color, fallback)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = category.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(
                            "dashboard_top_category_name_${category.key}",
                        ),
                    )
                    Text(
                        text = DashboardText.shareLabel(
                            category.share,
                            category.spendMinor,
                        ) + " · " + DashboardText.transactionCountLabel(category.count),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(
                            "dashboard_top_category_meta_${category.key}",
                        ),
                    )
                }
                AmountText(
                    amount = DashboardText.formatMoney(category.spendMinor, currency),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    modifier = Modifier.testTag(
                        "dashboard_top_category_amount_${category.key}",
                    ),
                )
            }
            if (index != categories.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun DashboardEmptyState(
    state: DashboardUiState,
    onShowAllTime: () -> Unit,
) {
    val hasDataOutside = state.hasAnyData
    EmptyState(
        title = if (hasDataOutside) {
            DashboardText.EMPTY_TITLE
        } else {
            DashboardText.EMPTY_NO_DATA_TITLE
        },
        message = if (hasDataOutside) {
            DashboardText.EMPTY_WITH_DATA_MESSAGE
        } else {
            DashboardText.EMPTY_NO_DATA_MESSAGE
        },
        actionLabel = if (hasDataOutside) DashboardText.SHOW_ALL_TIME else null,
        onAction = if (hasDataOutside) onShowAllTime else null,
        iconRes = R.drawable.ic_dashboard,
        modifier = Modifier.testTag("dashboard_empty"),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardFilterSheet(
    state: DashboardUiState,
    actions: DashboardActions,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = {
        scope.launch { sheetState.hide() }
            .invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        DashboardFilterSheetContent(
            state = state,
            actions = actions,
            onDone = close,
        )
    }
}

/** Split out so tests and screenshots can render the sheet body directly. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun DashboardFilterSheetContent(
    state: DashboardUiState,
    actions: DashboardActions,
    onDone: () -> Unit,
) {
    var showCustomRange by remember { mutableStateOf(false) }

    if (showCustomRange) {
        DashboardCustomRangeDialog(
            initial = state.filter.customRange,
            onDismiss = { showCustomRange = false },
            onApply = { from, to ->
                showCustomRange = false
                actions.onCustomRange(from, to)
            },
        )
    }

    val profileOptions = remember(state.profiles) {
        buildProfilePickerOptions(profiles = state.profiles)
    }
    val wallets = profileOptions.filter { it.id != null }
    val currencies = state.availableCurrencies
        .ifEmpty { listOf(state.filter.currency) }
        .distinct()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
            .testTag("dashboard_filter_sheet"),
    ) {
        Text(
            text = DashboardText.FILTER_TITLE,
            style = MaterialTheme.typography.titleLarge,
        )

        SectionHeader(title = DashboardText.PERIOD_SECTION)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DashboardRangePreset.entries
                .filter { it != DashboardRangePreset.CUSTOM }
                .forEach { preset ->
                    FilterChip(
                        selected = state.filter.rangePreset == preset,
                        onClick = { actions.onRangePreset(preset) },
                        label = { Text(DashboardText.periodPresetLabel(preset)) },
                        modifier = Modifier.testTag(
                            "dashboard_filter_range_${preset.name.lowercase()}",
                        ),
                    )
                }
        }

        FilterChip(
            selected = state.filter.rangePreset == DashboardRangePreset.CUSTOM,
            onClick = { showCustomRange = true },
            label = {
                Text(
                    text = if (state.filter.rangePreset == DashboardRangePreset.CUSTOM) {
                        DashboardText.rangeLabel(state.range)
                    } else {
                        DashboardText.CUSTOM_RANGE
                    },
                    maxLines = 1,
                )
            },
            modifier = Modifier
                .padding(top = 8.dp)
                .testTag("dashboard_filter_custom"),
        )

        SectionHeader(title = DashboardText.PROFILE_SECTION)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.filter.profile == ProfileFilter.All,
                onClick = { actions.onProfile(ProfileFilter.All) },
                label = { Text(DashboardText.ALL_PROFILES) },
                modifier = Modifier.testTag("dashboard_filter_profile_all"),
            )
            FilterChip(
                selected = state.filter.profile == ProfileFilter.Unassigned,
                onClick = { actions.onProfile(ProfileFilter.Unassigned) },
                label = { Text(DashboardText.UNASSIGNED) },
                modifier = Modifier.testTag("dashboard_filter_profile_unassigned"),
            )
            wallets.forEach { option ->
                val id = option.id ?: return@forEach
                FilterChip(
                    selected = state.filter.profile == ProfileFilter.Selected(id),
                    onClick = { actions.onProfile(ProfileFilter.Selected(id)) },
                    label = { Text(option.label) },
                    modifier = Modifier.testTag("dashboard_filter_profile_$id"),
                )
            }
        }

        SectionHeader(title = DashboardText.CURRENCY_SECTION)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            currencies.forEach { currency ->
                FilterChip(
                    selected = state.filter.currency.equals(currency, ignoreCase = true),
                    onClick = { actions.onCurrency(currency) },
                    label = { Text(currency) },
                    modifier = Modifier.testTag("dashboard_filter_currency_${currency.lowercase()}"),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = actions.onClearFilters,
                enabled = state.hasActiveFilters,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dashboard_filter_clear"),
            ) {
                Text(DashboardText.CLEAR_FILTERS)
            }
            Button(
                onClick = onDone,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dashboard_filter_done"),
            ) {
                Text(DashboardText.DONE)
            }
        }
    }
}

/** Material date-range dialog; picker values are UTC midnights by contract. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardCustomRangeDialog(
    initial: DashboardDateRange,
    onDismiss: () -> Unit,
    onApply: (LocalDate?, LocalDate?) -> Unit,
) {
    val pickerState = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initial.from?.toPickerMillis(),
        initialSelectedEndDateMillis = initial.toInclusive?.toPickerMillis(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    onApply(
                        pickerState.selectedStartDateMillis?.toLocalDate(),
                        pickerState.selectedEndDateMillis?.toLocalDate(),
                    )
                },
                modifier = Modifier.testTag("dashboard_custom_apply"),
            ) {
                Text(DashboardText.APPLY)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(DashboardText.CANCEL)
            }
        },
    ) {
        DateRangePicker(
            state = pickerState,
            modifier = Modifier.height(460.dp),
            title = {
                Text(
                    text = "Select a date range",
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            showModeToggle = false,
        )
    }
}

private fun LocalDate.toPickerMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
