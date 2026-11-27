package com.expensetracker.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.expensetracker.R
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.ui.components.SectionHeader
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.launch

/**
 * Filters as a partial-height modal sheet. Chips apply immediately; Done only
 * closes the sheet, so there is no staging state to discard.
 *
 * Options are rendered from [TransactionsUiState.filterOptions], which the
 * ViewModel collects from repositories, never from a hard-coded list. The
 * invoice-period section is a T14 hook: it stays hidden until the billing
 * module supplies windows in [TransactionsUiState.availableInvoicePeriods].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TransactionFilterSheet(
    state: TransactionsUiState,
    actions: TransactionsActions,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        TransactionFilterSheetContent(
            state = state,
            actions = actions,
            onDone = {
                scope.launch { sheetState.hide() }
                    .invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
            },
        )
    }
}

/**
 * The sheet body, split out so it can be rendered (and captured) outside the
 * modal window. Chips apply immediately; Done only closes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TransactionFilterSheetContent(
    state: TransactionsUiState,
    actions: TransactionsActions,
    onDone: () -> Unit,
) {
    var showCustomRange by remember { mutableStateOf(false) }

    if (showCustomRange) {
        CustomDateRangeDialog(
            initial = state.customRange,
            onDismiss = { showCustomRange = false },
            onApply = { range ->
                showCustomRange = false
                actions.selectDatePreset(DateRangePreset.CUSTOM, range)
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
            .testTag("transaction_filter_sheet"),
    ) {
            Text(
                text = TransactionsText.FILTERS_TITLE,
                style = MaterialTheme.typography.titleLarge,
            )

            SectionHeader(title = TransactionsText.PROFILE_SECTION)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.filter.profile == ProfileFilter.All,
                    onClick = { actions.selectProfile(ProfileFilter.All) },
                    label = { Text(TransactionsText.ALL_PROFILES) },
                    modifier = Modifier.testTag("filter_profile_all"),
                )
                FilterChip(
                    selected = state.filter.profile == ProfileFilter.Unassigned,
                    onClick = { actions.selectProfile(ProfileFilter.Unassigned) },
                    label = { Text(TransactionsText.UNASSIGNED) },
                    modifier = Modifier.testTag("filter_profile_unassigned"),
                )
                state.filterOptions.profiles.forEach { option ->
                    FilterChip(
                        selected = state.filter.profile == ProfileFilter.Selected(option.id),
                        onClick = { actions.selectProfile(ProfileFilter.Selected(option.id)) },
                        label = { Text(option.label) },
                        modifier = Modifier.testTag("filter_profile_${option.id}"),
                    )
                }
            }

            if (state.filterOptions.categories.isNotEmpty()) {
                SectionHeader(title = TransactionsText.CATEGORY_SECTION)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.filter.categoryId == null,
                        onClick = { actions.selectCategory(null) },
                        label = { Text(TransactionsText.ALL_CATEGORIES) },
                        modifier = Modifier.testTag("filter_category_all"),
                    )
                    state.filterOptions.categories.forEach { option ->
                        FilterChip(
                            selected = state.filter.categoryId == option.id,
                            onClick = { actions.selectCategory(option.id) },
                            label = { Text(option.label) },
                            modifier = Modifier.testTag("filter_category_${option.id}"),
                        )
                    }
                }
            }

            if (state.filterOptions.banks.isNotEmpty()) {
                SectionHeader(title = TransactionsText.BANK_SECTION)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.filter.bankId == null,
                        onClick = { actions.selectBank(null) },
                        label = { Text(TransactionsText.ALL_BANKS) },
                        modifier = Modifier.testTag("filter_bank_all"),
                    )
                    state.filterOptions.banks.forEach { option ->
                        FilterChip(
                            selected = state.filter.bankId == option.id,
                            onClick = { actions.selectBank(option.id) },
                            label = { Text(option.label) },
                            modifier = Modifier.testTag("filter_bank_${option.id.lowercase()}"),
                        )
                    }
                }
            }

            SectionHeader(title = TransactionsText.PERIOD_SECTION)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DateRangePreset.entries
                    .filter { it != DateRangePreset.CUSTOM }
                    .forEach { preset ->
                        FilterChip(
                            selected = state.preset == preset,
                            onClick = {
                                actions.selectDatePreset(preset, state.customRange)
                            },
                            label = { Text(presetLabel(preset)) },
                            modifier = Modifier.testTag("filter_period_${preset.name.lowercase()}"),
                        )
                    }
            }

            OutlinedButton(
                onClick = { showCustomRange = true },
                modifier = Modifier
                    .padding(top = 8.dp)
                    .testTag("filter_period_custom"),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_calendar),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = customRangeLabel(state),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }

            // T14: invoice windows are concrete dates supplied by the billing
            // module. With no window, the section explains why in one line
            // instead of disappearing silently.
            InvoicePeriodSection(state = state, actions = actions)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = actions.clearFilters,
                    enabled = state.isFiltered,
                    modifier = Modifier.testTag("filter_clear_all"),
                ) {
                    Text(TransactionsText.CLEAR_ALL)
                }
                Button(
                    onClick = onDone,
                    modifier = Modifier.testTag("filter_done"),
                ) {
                    Text(TransactionsText.DONE)
                }
            }
        }
}

/**
 * T14 invoice section: two chips at most (current and previous cycle), or one
 * short explanation when the selected profile cannot have an invoice window.
 * The setup row is the only path that adds an action, and it goes to the
 * profile editor rather than asking the user to find it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InvoicePeriodSection(
    state: TransactionsUiState,
    actions: TransactionsActions,
) {
    val hint = state.invoiceFilterHint
    if (state.availableInvoicePeriods.isEmpty() && hint == null) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("invoice_filter_section"),
    ) {
        SectionHeader(
            title = TransactionsText.INVOICE_SECTION,
            supporting = if (state.availableInvoicePeriods.isNotEmpty()) {
                TransactionsText.INVOICE_SECTION_SUPPORTING
            } else {
                null
            },
        )

        if (state.availableInvoicePeriods.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.availableInvoicePeriods.forEach { period ->
                    FilterChip(
                        selected = state.filter.invoicePeriod == period,
                        onClick = { actions.selectInvoicePeriod(period) },
                        label = { Text(period.label) },
                        modifier = Modifier.testTag(
                            "filter_invoice_${period.profileId}_${period.from}",
                        ),
                    )
                }
            }
            val dueDate = (
                state.filter.invoicePeriod ?: state.availableInvoicePeriods.firstOrNull()
                )?.dueDate
            if (dueDate != null) {
                Text(
                    text = TransactionsText.invoiceDueLabel(dueDate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .testTag("invoice_filter_due"),
                )
            }
        } else {
            when (hint) {
                InvoiceFilterHint.SelectCreditProfile -> InvoiceHintText(
                    text = TransactionsText.INVOICE_SELECT_PROFILE,
                    tag = "invoice_hint_all_profiles",
                )

                InvoiceFilterHint.Unassigned -> InvoiceHintText(
                    text = TransactionsText.INVOICE_UNASSIGNED,
                    tag = "invoice_hint_unassigned",
                )

                is InvoiceFilterHint.NotCredit -> InvoiceHintText(
                    text = TransactionsText.invoiceNotCredit(hint.profileName),
                    tag = "invoice_hint_not_credit",
                )

                is InvoiceFilterHint.SetupRequired -> {
                    Text(
                        text = TransactionsText.invoiceSetupMessage(hint.profileName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.testTag("invoice_setup_prompt"),
                    )
                    TextButton(
                        onClick = { actions.openBillingSetup(hint.profileId) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("invoice_setup_action"),
                    ) {
                        Text(TransactionsText.SET_BILLING_CYCLE)
                    }
                }

                null -> Unit
            }
        }
    }
}

@Composable
private fun InvoiceHintText(text: String, tag: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag(tag),
    )
}

private fun presetLabel(preset: DateRangePreset): String = when (preset) {
    DateRangePreset.ALL_TIME -> TransactionsText.ALL_TIME
    DateRangePreset.THIS_MONTH -> TransactionsText.THIS_MONTH
    DateRangePreset.LAST_30_DAYS -> TransactionsText.LAST_30_DAYS
    DateRangePreset.THIS_YEAR -> TransactionsText.THIS_YEAR
    DateRangePreset.CUSTOM -> TransactionsText.CUSTOM_RANGE
}

private fun customRangeLabel(state: TransactionsUiState): String =
    if (state.preset == DateRangePreset.CUSTOM) {
        TransactionsText.dateRangeLabel(
            from = state.filter.effectiveFrom,
            toInclusive = state.filter.effectiveToInclusive,
        )
    } else {
        TransactionsText.CUSTOM_RANGE
    }

/** Material date-range dialog; picker values are UTC midnights by contract. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomDateRangeDialog(
    initial: DateRange,
    onDismiss: () -> Unit,
    onApply: (DateRange) -> Unit,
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
                        DateRange(
                            from = pickerState.selectedStartDateMillis?.toLocalDate(),
                            toInclusive = pickerState.selectedEndDateMillis?.toLocalDate(),
                        ),
                    )
                },
                modifier = Modifier.testTag("filter_date_apply"),
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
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
