package com.expensetracker.ui.budgets

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.ui.components.AmountText
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.EmptyState
import com.expensetracker.ui.components.SectionHeader
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DATE_ONLY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

/**
 * Actions the Budgets surface exposes. Grouping them keeps the stateful screen,
 * the stateless content used by UI tests, and the form dialog in sync.
 */
data class BudgetActions(
    val onAdd: () -> Unit,
    val onEdit: (String) -> Unit,
    val onDismissForm: () -> Unit,
    val onAmount: (String) -> Unit,
    val onCurrency: (String) -> Unit,
    val onCategory: (String?) -> Unit,
    val onPeriodType: (BudgetPeriodType) -> Unit,
    val onInterval: (String) -> Unit,
    val onStartDate: (LocalDate) -> Unit,
    val onEndDate: (LocalDate?) -> Unit,
    val onThreshold: (String) -> Unit,
    val onSave: () -> Unit,
    val onDelete: () -> Unit,
)

/**
 * Budgets destination: a flat list of per-category budgets plus a full-screen
 * add/edit form. Period math and spend come from the ViewModel; this file owns
 * layout, copy placement, and the Material date picker.
 */
@Composable
fun BudgetsScreen(
    viewModel: BudgetsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BudgetsContent(
        state = state,
        actions = BudgetActions(
            onAdd = viewModel::openCreate,
            onEdit = viewModel::openEdit,
            onDismissForm = viewModel::closeForm,
            onAmount = viewModel::setAmount,
            onCurrency = viewModel::setCurrency,
            onCategory = viewModel::setCategory,
            onPeriodType = viewModel::setPeriodType,
            onInterval = viewModel::setInterval,
            onStartDate = viewModel::setStartDate,
            onEndDate = viewModel::setEndDate,
            onThreshold = viewModel::setThreshold,
            onSave = viewModel::save,
            onDelete = viewModel::deleteCurrent,
        ),
        modifier = modifier,
    )
}

/** State-driven surface used by both the app and Compose UI tests. */
@Composable
internal fun BudgetsContent(
    state: BudgetsUiState,
    actions: BudgetActions,
    modifier: Modifier = Modifier,
) {
    val form = state.form

    BackHandler(enabled = form != null) { actions.onDismissForm() }

    BudgetsList(
        state = state,
        onAdd = actions.onAdd,
        onEdit = actions.onEdit,
        modifier = modifier,
    )

    if (form != null) {
        BudgetFormDialog(
            form = form,
            categories = state.categories,
            budgetedCategoryIds = state.budgetedCategoryIds,
            saving = state.saving,
            onDismiss = actions.onDismissForm,
            onAmount = actions.onAmount,
            onCurrency = actions.onCurrency,
            onCategory = actions.onCategory,
            onPeriodType = actions.onPeriodType,
            onInterval = actions.onInterval,
            onStartDate = actions.onStartDate,
            onEndDate = actions.onEndDate,
            onThreshold = actions.onThreshold,
            onSave = actions.onSave,
            onDelete = actions.onDelete,
        )
    }
}

@Composable
private fun BudgetsList(
    state: BudgetsUiState,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_budgets"),
    ) {
        AppTopAppBar(
            title = BudgetsText.TITLE,
            actions = {
                IconButton(
                    onClick = onAdd,
                    modifier = Modifier.testTag("budgets_add"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = BudgetsText.ADD,
                    )
                }
            },
        )

        // D8: the spend definition is stated on the surface, not buried in help.
        Text(
            text = "Spend excludes transfers and cash withdrawals.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )

        when {
            state.loading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("budgets_loading"),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
            }

            state.loadError != null -> EmptyState(
                title = "Budgets unavailable",
                message = state.loadError,
                showIcon = false,
                modifier = Modifier.testTag("budgets_error"),
            )

            state.isEmpty -> EmptyState(
                title = BudgetsText.EMPTY_TITLE,
                message = BudgetsText.EMPTY_MESSAGE,
                actionLabel = BudgetsText.EMPTY_ACTION,
                onAction = onAdd,
                iconRes = R.drawable.ic_budget,
                modifier = Modifier.testTag("budgets_empty"),
            )

            else -> LazyBudgetGroups(
                groups = state.groups,
                onEdit = onEdit,
            )
        }
    }
}

@Composable
private fun LazyBudgetGroups(
    groups: List<BudgetGroupDisplay>,
    onEdit: (String) -> Unit,
) {
    androidx.compose.foundation.lazy.LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("budgets_list"),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        groups.forEach { group ->
            item(key = "section_${group.title}") {
                SectionHeader(
                    title = group.title,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            group.rows.forEachIndexed { index, row ->
                item(key = row.budgetId) {
                    BudgetRow(display = row, onEdit = onEdit)
                    if (index != group.rows.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BudgetRow(
    display: BudgetRowDisplay,
    onEdit: (String) -> Unit,
) {
    val ended = display.standing == BudgetStanding.ENDED
    val statusColor = when {
        ended -> MaterialTheme.colorScheme.onSurfaceVariant
        display.tone == BudgetTone.OVER -> MaterialTheme.colorScheme.error
        display.tone == BudgetTone.NEAR -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val progressColor = when {
        ended -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        display.tone == BudgetTone.OVER -> MaterialTheme.colorScheme.error
        display.tone == BudgetTone.NEAR -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(display.testTag)
            .clickable(
                onClickLabel = BudgetsText.EDIT_ACTION,
                role = Role.Button,
            ) { onEdit(display.budgetId) }
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = display.categoryName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = display.periodLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                AmountText(
                    amount = display.spentLabel,
                    color = if (display.tone == BudgetTone.OVER) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    text = "of ${display.limitLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        ThresholdProgressBar(
            progressFraction = display.progressFraction,
            thresholdFraction = display.thresholdPercent / 100f,
            progressColor = progressColor,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = display.statusLabel,
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
                modifier = Modifier.weight(1f),
            )
            display.thresholdLabel?.let { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        display.creditsLabel?.let { credits ->
            Text(
                text = credits,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A progress bar with a 2 dp marker at the alert threshold. The marker is
 * decorative; the "Alert at 80%" label carries the same information for TalkBack
 * and for anyone who cannot distinguish the track colors.
 */
@Composable
private fun ThresholdProgressBar(
    progressFraction: Float,
    thresholdFraction: Float,
    progressColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier.height(8.dp),
    ) {
        LinearProgressIndicator(
            progress = { progressFraction.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(4.dp)),
            color = progressColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        val markerX = (maxWidth * thresholdFraction.coerceIn(0f, 1f))
            .coerceIn(0.dp, (maxWidth - 2.dp).coerceAtLeast(0.dp))
        Box(
            modifier = Modifier
                .offset(x = markerX)
                .width(2.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)),
        )
    }
}

@Composable
private fun BudgetFormDialog(
    form: BudgetFormState,
    categories: List<com.expensetracker.domain.model.CategoryRecord>,
    budgetedCategoryIds: Set<String>,
    saving: Boolean,
    onDismiss: () -> Unit,
    onAmount: (String) -> Unit,
    onCurrency: (String) -> Unit,
    onCategory: (String?) -> Unit,
    onPeriodType: (BudgetPeriodType) -> Unit,
    onInterval: (String) -> Unit,
    onStartDate: (LocalDate) -> Unit,
    onEndDate: (LocalDate?) -> Unit,
    onThreshold: (String) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("budget_form"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Scaffold(
                topBar = {
                    AppTopAppBar(
                        title = form.title,
                        navigationIcon = {
                            IconButton(
                                onClick = { if (!saving) onDismiss() },
                                enabled = !saving,
                                modifier = Modifier.testTag("budget_form_close"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_close),
                                    contentDescription = BudgetsText.CANCEL,
                                )
                            }
                        },
                    )
                },
                bottomBar = { BudgetSaveBar(saving = saving, onSave = onSave) },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    form.generalError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("budget_form_error"),
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        OutlinedTextField(
                            value = form.amountInput,
                            onValueChange = { value ->
                                onAmount(
                                    value.filter {
                                        it.isDigit() || it == '.' || it == ','
                                    }.take(15),
                                )
                            },
                            label = { Text(BudgetsText.AMOUNT_LABEL) },
                            singleLine = true,
                            isError = form.amountError != null,
                            supportingText = form.amountError?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                            ),
                            modifier = Modifier
                                .weight(2f)
                                .testTag("budget_form_amount"),
                        )
                        OutlinedTextField(
                            value = form.currency,
                            onValueChange = { value ->
                                onCurrency(
                                    value.filter { it.isLetter() }.take(3),
                                )
                            },
                            label = { Text(BudgetsText.CURRENCY_LABEL) },
                            singleLine = true,
                            isError = form.currencyError != null,
                            supportingText = form.currencyError?.let { { Text(it) } },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("budget_form_currency"),
                        )
                    }

                    LabeledPicker(
                        label = BudgetsText.CATEGORY_LABEL,
                        value = categories.firstOrNull { it.id == form.categoryId }?.name
                            ?: BudgetsText.PICK_CATEGORY,
                        error = form.categoryError,
                        testTag = "budget_form_category",
                        options = categories.map { category ->
                            PickerOption(
                                key = category.id,
                                label = category.name,
                                supporting = if (
                                    category.id in budgetedCategoryIds &&
                                    category.id != form.categoryId
                                ) {
                                    BudgetsText.ALREADY_BUDGETED
                                } else {
                                    null
                                },
                                enabled = category.id == form.categoryId ||
                                    category.id !in budgetedCategoryIds,
                            )
                        },
                        selectedKey = form.categoryId,
                        onSelect = onCategory,
                    )

                    LabeledPicker(
                        label = BudgetsText.PERIOD_LABEL,
                        value = BudgetsText.periodTypeLabel(form.periodType),
                        error = null,
                        testTag = "budget_form_period",
                        options = BudgetPeriodType.entries.map { type ->
                            PickerOption(
                                key = type.name,
                                label = BudgetsText.periodTypeLabel(type),
                            )
                        },
                        selectedKey = form.periodType.name,
                        onSelect = { key ->
                            key?.let { name ->
                                BudgetPeriodType.entries
                                    .firstOrNull { it.name == name }
                                    ?.let(onPeriodType)
                            }
                        },
                    )

                    Text(
                        text = BudgetsText.periodSupport(form.periodType),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (form.periodType == BudgetPeriodType.EVERY_N_DAYS) {
                        OutlinedTextField(
                            value = form.intervalInput,
                            onValueChange = { value ->
                                onInterval(value.filter { it.isDigit() }.take(4))
                            },
                            label = { Text(BudgetsText.INTERVAL_LABEL) },
                            singleLine = true,
                            isError = form.intervalError != null,
                            supportingText = form.intervalError?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("budget_form_interval"),
                        )
                    }

                    if (form.periodType == BudgetPeriodType.EVERY_N_DAYS ||
                        form.periodType == BudgetPeriodType.FIXED
                    ) {
                        BudgetDateField(
                            label = BudgetsText.START_LABEL,
                            date = form.startDate,
                            error = null,
                            testTag = "budget_form_start",
                            onClick = { showStartPicker = true },
                        )
                    }

                    if (form.periodType == BudgetPeriodType.FIXED) {
                        BudgetDateField(
                            label = BudgetsText.END_LABEL,
                            date = form.endDate,
                            error = form.dateError,
                            testTag = "budget_form_end",
                            onClick = { showEndPicker = true },
                        )
                    }

                    OutlinedTextField(
                        value = form.thresholdInput,
                        onValueChange = { value ->
                            onThreshold(value.filter { it.isDigit() }.take(3))
                        },
                        label = { Text(BudgetsText.THRESHOLD_LABEL) },
                        singleLine = true,
                        isError = form.thresholdError != null,
                        supportingText = {
                            Text(
                                form.thresholdError ?: BudgetsText.THRESHOLD_SUPPORT,
                            )
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("budget_form_threshold"),
                    )

                    if (form.isEditing) {
                        TextButton(
                            onClick = { confirmDelete = true },
                            enabled = !saving,
                            modifier = Modifier.testTag("budget_form_delete"),
                        ) {
                            Text(
                                text = BudgetsText.DELETE,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            if (showStartPicker) {
                BudgetDatePickerDialog(
                    initialDate = form.startDate,
                    onDismiss = { showStartPicker = false },
                    onPick = { date ->
                        onStartDate(date)
                        showStartPicker = false
                    },
                )
            }

            if (showEndPicker) {
                BudgetDatePickerDialog(
                    initialDate = form.endDate ?: form.startDate,
                    onDismiss = { showEndPicker = false },
                    onPick = { date ->
                        onEndDate(date)
                        showEndPicker = false
                    },
                )
            }

            if (confirmDelete) {
                AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text(BudgetsText.DELETE_TITLE) },
                    text = { Text(BudgetsText.DELETE_MESSAGE) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                confirmDelete = false
                                onDelete()
                            },
                            modifier = Modifier.testTag("budget_delete_confirm"),
                        ) {
                            Text(
                                text = BudgetsText.DELETE_CONFIRM,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmDelete = false }) {
                            Text(BudgetsText.CANCEL)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun BudgetSaveBar(saving: Boolean, onSave: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Button(
                onClick = onSave,
                enabled = !saving,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("budget_form_save"),
            ) {
                Text(if (saving) BudgetsText.SAVING else BudgetsText.SAVE)
            }
        }
    }
}

private data class PickerOption(
    val key: String,
    val label: String,
    val supporting: String? = null,
    val enabled: Boolean = true,
)

/**
 * Read-only OutlinedButton that opens a Material dropdown. A simple dropdown is
 * deliberate for T13; T10 owns the richer shared category picker.
 */
@Composable
private fun LabeledPicker(
    label: String,
    value: String,
    error: String?,
    testTag: String,
    options: List<PickerOption>,
    selectedKey: String?,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(testTag)
                    .semantics { contentDescription = "$label: $value" },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_expand_more),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(option.label)
                                option.supporting?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        enabled = option.enabled,
                        onClick = {
                            onSelect(option.key)
                            expanded = false
                        },
                        modifier = Modifier.testTag("${testTag}_option_${option.key}"),
                    )
                }
            }
        }
        error?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun BudgetDateField(
    label: String,
    date: LocalDate?,
    error: String?,
    testTag: String,
    onClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
            onClick = onClick,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .testTag(testTag),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = date?.format(DATE_ONLY) ?: "Choose a date",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_calendar),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
        error?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun BudgetDatePickerDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialDate
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        onPick(
                            Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate(),
                        )
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("budget_date_confirm"),
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(BudgetsText.CANCEL) }
        },
    ) {
        DatePicker(state = state)
    }
}
