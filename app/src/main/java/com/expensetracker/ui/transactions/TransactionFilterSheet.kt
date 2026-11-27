package com.expensetracker.ui.transactions

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ScrollState
import com.expensetracker.R
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.TransactionSort
import com.expensetracker.domain.parse.MoneyParser
import com.expensetracker.ui.components.CategorySwatch
import com.expensetracker.ui.components.SectionHeader
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.launch

/**
 * Filters as a scrolling modal sheet. Chips and pickers apply immediately;
 * Done only closes the sheet, so there is no staging state to discard.
 *
 * The sheet reads top-to-bottom as a decision list: Sort, Period (invoice
 * cycles live inside it), Wallet, Category, Merchant, Amount, Sync status. Each
 * section carries at most one short supporting line and one control; pickers
 * open a Material dialog rather than stacking a second bottom sheet.
 *
 * Options are rendered from [TransactionsUiState.filterOptions], which the
 * ViewModel collects from repositories, never from a hard-coded list.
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
 * modal window. Sorting lives at the top because it is the first decision; the
 * remaining sections only narrow the feed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TransactionFilterSheetContent(
    state: TransactionsUiState,
    actions: TransactionsActions,
    onDone: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
) {
    var showCustomRange by remember { mutableStateOf(false) }
    var openDialog by remember { mutableStateOf<FilterDialog?>(null) }
    var merchantQuery by rememberSaveable { mutableStateOf("") }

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

    when (openDialog) {
        FilterDialog.SORT -> SortDialog(
            selected = state.sort,
            onDismiss = { openDialog = null },
            onSelect = {
                openDialog = null
                actions.selectSort(it)
            },
        )

        FilterDialog.WALLET -> WalletDialog(
            state = state,
            onDismiss = { openDialog = null },
            onSelect = {
                openDialog = null
                actions.selectProfile(it)
            },
        )

        FilterDialog.CATEGORY -> CategoryDialog(
            state = state,
            onDismiss = { openDialog = null },
            onSelect = {
                openDialog = null
                actions.selectCategory(it)
            },
        )

        FilterDialog.MERCHANT -> MerchantDialog(
            state = state,
            query = merchantQuery,
            onQueryChange = { merchantQuery = it },
            onDismiss = {
                openDialog = null
                merchantQuery = ""
            },
            onSelect = {
                openDialog = null
                merchantQuery = ""
                actions.selectMerchant(it)
            },
        )

        null -> Unit
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
            .testTag("transaction_filter_sheet"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = TransactionsText.FILTERS_TITLE,
                style = MaterialTheme.typography.titleLarge,
            )
            TextButton(
                onClick = actions.clearFilters,
                enabled = state.isFiltered || state.sort != TransactionSort.NEWEST,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("filter_clear_all_header"),
            ) {
                Text(TransactionsText.CLEAR_ALL)
            }
        }

        // 1. Sort.
        SectionHeader(title = TransactionsText.SORT_SECTION)
        FilterPickerRow(
            value = TransactionsText.sortLabel(state.sort),
            tag = "filter_sort_row",
            onClick = { openDialog = FilterDialog.SORT },
        )

        // 2. Period, with the invoice cycle inside the section.
        PeriodSection(
            state = state,
            actions = actions,
            onOpenCustomRange = { showCustomRange = true },
        )

        // 3. Wallet.
        SectionHeader(title = TransactionsText.WALLET_SECTION)
        WalletPickerRow(
            state = state,
            onClick = { openDialog = FilterDialog.WALLET },
        )

        // 4. Category.
        SectionHeader(title = TransactionsText.CATEGORY_SECTION)
        CategoryPickerRow(
            state = state,
            onClick = { openDialog = FilterDialog.CATEGORY },
        )

        // 5. Merchant.
        SectionHeader(title = TransactionsText.MERCHANT_SECTION)
        FilterPickerRow(
            value = merchantValue(state),
            tag = "filter_merchant_row",
            onClick = { openDialog = FilterDialog.MERCHANT },
        )

        // 6. Amount.
        AmountSection(
            state = state,
            onApply = actions.applyAmountRange,
        )

        // 7. Sync status.
        SectionHeader(title = TransactionsText.SYNC_SECTION)
        SyncStateChips(
            selected = state.filter.syncState,
            onSelect = actions.selectSyncState,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(
                onClick = actions.clearFilters,
                enabled = state.isFiltered || state.sort != TransactionSort.NEWEST,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("filter_clear_all"),
            ) {
                Text(TransactionsText.CLEAR_ALL)
            }
            Button(
                onClick = onDone,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("filter_done"),
            ) {
                Text(TransactionsText.DONE)
            }
        }
    }
}

private enum class FilterDialog { SORT, WALLET, CATEGORY, MERCHANT }

/** Full-width picker row: current value, chevron, 48 dp tall. */
@Composable
private fun FilterPickerRow(
    value: String,
    tag: String,
    onClick: () -> Unit,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun WalletPickerRow(
    state: TransactionsUiState,
    onClick: () -> Unit,
) {
    val value = when (val profile = state.filter.profile) {
        ProfileFilter.All -> TransactionsText.ALL_WALLETS
        ProfileFilter.Unassigned -> TransactionsText.UNASSIGNED
        is ProfileFilter.Selected -> state.filterOptions.profiles
            .firstOrNull { it.id == profile.profileId }
            ?.label
            ?: TransactionsText.WALLET_SECTION
    }
    FilterPickerRow(
        value = value,
        tag = "filter_wallet_row",
        onClick = onClick,
    )
}

@Composable
private fun CategoryPickerRow(
    state: TransactionsUiState,
    onClick: () -> Unit,
) {
    val selected = state.filter.categoryId?.let { categoryId ->
        state.filterOptions.categories.firstOrNull { it.id == categoryId }
    }
    FilterPickerRow(
        value = selected?.label ?: TransactionsText.ALL_CATEGORIES,
        tag = "filter_category_row",
        onClick = onClick,
        leading = selected?.iconKey?.let { iconKey ->
            {
                CategorySwatch(
                    iconKey = iconKey,
                    colorHex = selected.colorHex.orEmpty(),
                    size = 28.dp,
                )
            }
        },
    )
}

private fun merchantValue(state: TransactionsUiState): String =
    state.filter.merchantId?.let { merchantId ->
        state.filterOptions.merchants.firstOrNull { it.id == merchantId }?.label
    } ?: TransactionsText.ALL_MERCHANTS

@Composable
private fun SortDialog(
    selected: TransactionSort,
    onDismiss: () -> Unit,
    onSelect: (TransactionSort) -> Unit,
) {
    FilterChoiceDialog(
        title = TransactionsText.SORT_SECTION,
        onDismiss = onDismiss,
    ) {
        items(TransactionSort.entries) { sort ->
            FilterRadioRow(
                label = TransactionsText.sortLabel(sort),
                selected = sort == selected,
                tag = "filter_sort_${sort.name.lowercase()}",
                onClick = { onSelect(sort) },
            )
        }
    }
}

@Composable
private fun WalletDialog(
    state: TransactionsUiState,
    onDismiss: () -> Unit,
    onSelect: (ProfileFilter) -> Unit,
) {
    FilterChoiceDialog(
        title = TransactionsText.WALLET_SECTION,
        onDismiss = onDismiss,
    ) {
        item(key = "all-wallets") {
            FilterRadioRow(
                label = TransactionsText.ALL_WALLETS,
                selected = state.filter.profile == ProfileFilter.All,
                tag = "filter_profile_all",
                onClick = { onSelect(ProfileFilter.All) },
            )
        }
        item(key = "unassigned") {
            FilterRadioRow(
                label = TransactionsText.UNASSIGNED,
                selected = state.filter.profile == ProfileFilter.Unassigned,
                tag = "filter_profile_unassigned",
                onClick = { onSelect(ProfileFilter.Unassigned) },
            )
        }
        items(state.filterOptions.profiles, key = { it.id }) { option ->
            FilterRadioRow(
                label = option.label,
                selected = state.filter.profile == ProfileFilter.Selected(option.id),
                tag = "filter_profile_${option.id}",
                onClick = { onSelect(ProfileFilter.Selected(option.id)) },
            )
        }
    }
}

@Composable
private fun CategoryDialog(
    state: TransactionsUiState,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    FilterChoiceDialog(
        title = TransactionsText.CATEGORY_SECTION,
        onDismiss = onDismiss,
    ) {
        item(key = "all-categories") {
            FilterRadioRow(
                label = TransactionsText.ALL_CATEGORIES,
                selected = state.filter.categoryId == null,
                tag = "filter_category_all",
                onClick = { onSelect(null) },
            )
        }
        items(state.filterOptions.categories, key = { it.id }) { option ->
            FilterRadioRow(
                label = option.label,
                selected = state.filter.categoryId == option.id,
                tag = "filter_category_${option.id}",
                onClick = { onSelect(option.id) },
                leading = option.iconKey?.let { iconKey ->
                    {
                        CategorySwatch(
                            iconKey = iconKey,
                            colorHex = option.colorHex.orEmpty(),
                            size = 28.dp,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun MerchantDialog(
    state: TransactionsUiState,
    query: String,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    val normalizedQuery = query.trim()
    val visible = state.filterOptions.merchants.filter { option ->
        normalizedQuery.isEmpty() || option.label.contains(normalizedQuery, ignoreCase = true)
    }

    FilterChoiceDialog(
        title = TransactionsText.MERCHANT_SECTION,
        onDismiss = onDismiss,
        header = {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                placeholder = { Text(TransactionsText.MERCHANT_SEARCH) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        contentDescription = null,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("filter_merchant_search"),
            )
        },
    ) {
        item(key = "all-merchants") {
            FilterRadioRow(
                label = TransactionsText.ALL_MERCHANTS,
                selected = state.filter.merchantId == null,
                tag = "filter_merchant_all",
                onClick = { onSelect(null) },
            )
        }
        if (visible.isEmpty()) {
            item(key = "no-merchants") {
                Text(
                    text = TransactionsText.NO_MERCHANT_MATCH,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(visible, key = { it.id }) { option ->
                FilterRadioRow(
                    label = option.label,
                    selected = state.filter.merchantId == option.id,
                    tag = "filter_merchant_${option.id}",
                    onClick = { onSelect(option.id) },
                )
            }
        }
    }
}

/**
 * Material dialog with scrollable radio rows. Rows are real lazy items, so a
 * long merchant list never composes all at once, and the dialog is never a
 * second bottom sheet on top of the filter sheet.
 */
@Composable
private fun FilterChoiceDialog(
    title: String,
    onDismiss: () -> Unit,
    header: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
            ) {
                if (header != null) {
                    item(key = "dialog-header") { header() }
                }
                content()
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("filter_picker_close"),
            ) {
                Text(TransactionsText.CLOSE)
            }
        },
    )
}

@Composable
private fun FilterRadioRow(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.RadioButton,
            )
            .padding(vertical = 4.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        leading?.invoke()
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Period chips, with the selected credit card's current and previous invoice
 * cycles inside the same section. Invoice hints stay silent for All wallets,
 * Unassigned, and non-credit wallets; only a real setup gap gets a line and an
 * action.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeriodSection(
    state: TransactionsUiState,
    actions: TransactionsActions,
    onOpenCustomRange: () -> Unit,
) {
    val periods = state.availableInvoicePeriods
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
                    selected = state.filter.invoicePeriod == null && state.preset == preset,
                    onClick = {
                        actions.selectDatePreset(preset, state.customRange)
                    },
                    label = { Text(presetLabel(preset)) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("filter_period_${preset.name.lowercase()}"),
                )
            }
        FilterChip(
            selected = state.filter.invoicePeriod == null &&
                state.preset == DateRangePreset.CUSTOM,
            onClick = onOpenCustomRange,
            label = { Text(TransactionsText.CUSTOM_RANGE) },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("filter_period_custom"),
        )
    }

    if (state.preset == DateRangePreset.CUSTOM && state.filter.invoicePeriod == null) {
        Text(
            text = TransactionsText.dateRangeLabel(
                from = state.filter.effectiveFrom,
                toInclusive = state.filter.effectiveToInclusive,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }

    if (periods.isNotEmpty()) {
        Text(
            text = TransactionsText.INVOICE_CYCLE_LABEL,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp),
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .testTag("invoice_filter_section"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            periods.forEach { period ->
                FilterChip(
                    selected = state.filter.invoicePeriod == period,
                    onClick = { actions.selectInvoicePeriod(period) },
                    label = { Text(period.label) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("filter_invoice_${period.profileId}_${period.from}"),
                )
            }
        }
        val dueDate = (
            state.filter.invoicePeriod ?: periods.firstOrNull()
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
        val hint = state.invoiceFilterHint
        if (hint is InvoiceFilterHint.SetupRequired) {
            Text(
                text = TransactionsText.invoiceSetupMessage(hint.profileName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .testTag("invoice_setup_prompt"),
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
    }
}

/** Min/max EGP range; blank on both sides clears it. */
@Composable
private fun AmountSection(
    state: TransactionsUiState,
    onApply: (Long?, Long?) -> Unit,
) {
    var minText by rememberSaveable(state.filter.minAmountMinor) {
        mutableStateOf(minorToText(state.filter.minAmountMinor))
    }
    var maxText by rememberSaveable(state.filter.maxAmountMinor) {
        mutableStateOf(minorToText(state.filter.maxAmountMinor))
    }
    var error by remember { mutableStateOf<String?>(null) }

    SectionHeader(
        title = TransactionsText.AMOUNT_SECTION,
        supporting = TransactionsText.AMOUNT_EGP_NOTE,
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = minText,
            onValueChange = {
                minText = it
                error = null
            },
            label = { Text("Minimum") },
            suffix = { Text("EGP") },
            singleLine = true,
            isError = error != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .weight(1f)
                .testTag("filter_amount_min"),
        )
        OutlinedTextField(
            value = maxText,
            onValueChange = {
                maxText = it
                error = null
            },
            label = { Text("Maximum") },
            suffix = { Text("EGP") },
            singleLine = true,
            isError = error != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .weight(1f)
                .testTag("filter_amount_max"),
        )
    }

    error?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier
                .padding(top = 4.dp)
                .testTag("filter_amount_error"),
        )
    }

    OutlinedButton(
        onClick = {
            val min = parseAmount(minText)
            val max = parseAmount(maxText)
            error = when {
                min.invalid || max.invalid -> TransactionsText.INVALID_AMOUNT
                min.minor != null && max.minor != null && max.minor < min.minor ->
                    TransactionsText.MAX_BELOW_MIN

                else -> null
            }
            if (error == null) {
                onApply(min.minor, max.minor)
            }
        },
        modifier = Modifier
            .padding(top = 8.dp)
            .heightIn(min = 48.dp)
            .testTag("filter_amount_apply"),
    ) {
        Text(TransactionsText.APPLY_RANGE)
    }
}

private data class ParsedAmount(val minor: Long?, val invalid: Boolean)

private fun parseAmount(raw: String): ParsedAmount {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ParsedAmount(minor = null, invalid = false)
    val decimal = runCatching { BigDecimal(trimmed) }.getOrNull()
        ?: return ParsedAmount(minor = null, invalid = true)
    val minor = MoneyParser.toMinor(decimal, "EGP")
        ?: return ParsedAmount(minor = null, invalid = true)
    return ParsedAmount(minor = minor, invalid = false)
}

private fun minorToText(minor: Long?): String = minor
    ?.let { BigDecimal.valueOf(it).movePointLeft(2).stripTrailingZeros().toPlainString() }
    ?: ""

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SyncStateChips(
    selected: OutboxState?,
    onSelect: (OutboxState?) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(TransactionsText.ALL) },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("filter_sync_all"),
        )
        listOf(OutboxState.PENDING, OutboxState.SYNCED, OutboxState.BLOCKED).forEach { state ->
            FilterChip(
                selected = selected == state,
                onClick = { onSelect(state) },
                label = { Text(TransactionsText.syncLabel(state)) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("filter_sync_${state.name.lowercase()}"),
            )
        }
    }
}

private fun presetLabel(preset: DateRangePreset): String = when (preset) {
    DateRangePreset.THIS_MONTH -> TransactionsText.THIS_MONTH
    DateRangePreset.LAST_30_DAYS -> TransactionsText.LAST_30_DAYS
    DateRangePreset.LAST_3_MONTHS -> TransactionsText.LAST_3_MONTHS
    DateRangePreset.THIS_YEAR -> TransactionsText.THIS_YEAR
    DateRangePreset.ALL_TIME -> TransactionsText.ALL_TIME
    DateRangePreset.CUSTOM -> TransactionsText.CUSTOM_RANGE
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
