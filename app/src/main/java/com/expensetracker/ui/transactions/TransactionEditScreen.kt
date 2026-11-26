package com.expensetracker.ui.transactions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.expensetracker.R
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.theme.AmountLargeTextStyle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val EDIT_TIME_DISPLAY: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/**
 * Full-screen correction form for a parsed row. The dialog window owns the
 * system bar insets so the app bar and sticky save bar sit inside the safe
 * areas. Values are prefilled from [item] and validated by
 * [TransactionEditParser] before [onSave] is called; invalid input keeps the
 * screen open and marks the offending field.
 */
@Composable
internal fun TransactionEditScreen(
    item: TransactionListItem,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (TransactionEdit) -> Unit,
) {
    var draft by remember(item.transaction.id) {
        mutableStateOf(TransactionEditDraft.from(item.transaction))
    }
    var errors by remember(item.transaction.id) { mutableStateOf(TransactionEditErrors()) }
    var showDatePicker by remember(item.transaction.id) { mutableStateOf(false) }
    var showTimePicker by remember(item.transaction.id) { mutableStateOf(false) }
    var categoryExpanded by remember { mutableStateOf(false) }

    fun submit() {
        when (val result = TransactionEditParser.parse(draft)) {
            is TransactionEditParseResult.Valid -> onSave(result.edit)
            is TransactionEditParseResult.Invalid -> errors = result.errors
        }
    }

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
                .testTag("transaction_edit_dialog"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Scaffold(
                topBar = {
                    AppTopAppBar(
                        title = "Edit transaction",
                        navigationIcon = {
                            IconButton(
                                onClick = { if (!saving) onDismiss() },
                                enabled = !saving,
                                modifier = Modifier.testTag("edit_cancel"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_close),
                                    contentDescription = "Cancel",
                                )
                            }
                        },
                    )
                },
                bottomBar = { SaveBar(saving = saving, onSave = ::submit) },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = "${item.transaction.bankId} · ${TransactionsText.instrument(item)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        OutlinedTextField(
                            value = draft.amount,
                            onValueChange = { draft = draft.copy(amount = it) },
                            label = { Text("Amount") },
                            singleLine = true,
                            textStyle = AmountLargeTextStyle,
                            isError = errors.amount != null,
                            supportingText = errors.amount?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(2f)
                                .testTag("edit_amount"),
                        )
                        OutlinedTextField(
                            value = draft.currency,
                            onValueChange = { draft = draft.copy(currency = it.uppercase(Locale.ROOT)) },
                            label = { Text("Currency") },
                            singleLine = true,
                            isError = errors.currency != null,
                            supportingText = errors.currency?.let { { Text(it) } },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("edit_currency"),
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Direction", style = MaterialTheme.typography.titleSmall)
                        SegmentedChoice(
                            options = Direction.entries,
                            selected = draft.direction,
                            label = TransactionsText::directionLabel,
                            tag = { "edit_direction_${it.name.lowercase(Locale.ROOT)}" },
                            onSelect = { draft = draft.copy(direction = it) },
                        )
                    }

                    ReadOnlyValueField(
                        label = "Date",
                        value = draft.date,
                        iconRes = R.drawable.ic_calendar,
                        error = errors.date,
                        testTag = "edit_date",
                        onClick = { showDatePicker = true },
                    )
                    ReadOnlyValueField(
                        label = "Time",
                        value = draft.timeDisplay(),
                        iconRes = R.drawable.ic_pending,
                        error = errors.time,
                        testTag = "edit_time",
                        onClick = { showTimePicker = true },
                    )

                    OutlinedTextField(
                        value = draft.merchant,
                        onValueChange = { draft = draft.copy(merchant = it) },
                        label = { Text("Merchant") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_merchant"),
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Category", style = MaterialTheme.typography.titleSmall)
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { categoryExpanded = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("edit_category"),
                            ) {
                                Text(TransactionsText.categoryLabel(draft.category))
                            }
                            DropdownMenu(
                                expanded = categoryExpanded,
                                onDismissRequest = { categoryExpanded = false },
                            ) {
                                Category.entries.forEach { category ->
                                    DropdownMenuItem(
                                        text = { Text(TransactionsText.categoryLabel(category)) },
                                        onClick = {
                                            draft = draft.copy(category = category)
                                            categoryExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Instrument", style = MaterialTheme.typography.titleSmall)
                        SegmentedChoice(
                            options = InstrumentType.entries,
                            selected = draft.instrumentType,
                            label = TransactionsText::instrumentTypeLabel,
                            tag = { "edit_instrument_${it.name.lowercase(Locale.ROOT)}" },
                            onSelect = { draft = draft.copy(instrumentType = it) },
                        )
                        OutlinedTextField(
                            value = draft.instrumentLast4,
                            onValueChange = { value ->
                                draft = draft.copy(
                                    instrumentLast4 = value.filter { it.isDigit() }.take(4),
                                )
                            },
                            label = { Text("Card last 4 digits") },
                            singleLine = true,
                            isError = errors.instrumentLast4 != null,
                            supportingText = errors.instrumentLast4?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_last4"),
                        )
                    }

                    OutlinedTextField(
                        value = draft.reference,
                        onValueChange = { draft = draft.copy(reference = it) },
                        label = { Text("Reference") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_reference"),
                    )
                }

                if (showDatePicker) {
                    EditDatePickerDialog(
                        initialIsoDate = draft.date,
                        onDismiss = { showDatePicker = false },
                        onPick = { date ->
                            draft = draft.copy(date = date.toString())
                            showDatePicker = false
                        },
                    )
                }

                if (showTimePicker) {
                    EditTimePickerDialog(
                        initialTime = draft.localTimeOrNull() ?: LocalTime.NOON,
                        onDismiss = { showTimePicker = false },
                        onPick = { time ->
                            draft = draft.copy(
                                time = String.format(Locale.US, "%02d:%02d", time.hour, time.minute),
                            )
                            showTimePicker = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SaveBar(
    saving: Boolean,
    onSave: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Button(
                onClick = onSave,
                enabled = !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .heightIn(min = 48.dp)
                    .testTag("edit_save"),
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Saving...")
                } else {
                    Text("Save changes")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    tag: (T) -> String,
    onSelect: (T) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                modifier = Modifier
                    .weight(1f)
                    .testTag(tag(option)),
                icon = {},
                label = {
                    Text(
                        text = label(option),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                },
            )
        }
    }
}

@Composable
private fun ReadOnlyValueField(
    label: String,
    value: String,
    iconRes: Int,
    error: String?,
    testTag: String,
    onClick: () -> Unit,
) {
    val borderColor = if (error != null) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clickable(role = Role.Button, onClick = onClick)
                    .testTag(testTag)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditDatePickerDialog(
    initialIsoDate: String,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialIsoDate.toPickerMillisOrNull(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { pickerState.selectedDateMillis?.let { onPick(it.toLocalDate()) } },
                enabled = pickerState.selectedDateMillis != null,
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    ) {
        DatePicker(
            state = pickerState,
            showModeToggle = false,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditTimePickerDialog(
    initialTime: LocalTime,
    onDismiss: () -> Unit,
    onPick: (LocalTime) -> Unit,
) {
    val pickerState = rememberTimePickerState(
        initialHour = initialTime.hour,
        initialMinute = initialTime.minute,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select time") },
        text = {
            TimePicker(
                state = pickerState,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onPick(LocalTime.of(pickerState.hour, pickerState.minute)) },
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/** Stored dates are ISO local dates; picker millis are UTC midnights. */
private fun String.toPickerMillisOrNull(): Long? = runCatching { LocalDate.parse(this) }
    .getOrNull()
    ?.atStartOfDay(ZoneOffset.UTC)
    ?.toInstant()
    ?.toEpochMilli()

private fun Long.toLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private fun TransactionEditDraft.localTimeOrNull(): LocalTime? =
    runCatching { LocalTime.parse(time, TransactionEditParser.TIME_FORMAT) }.getOrNull()

private fun TransactionEditDraft.timeDisplay(): String =
    localTimeOrNull()?.format(EDIT_TIME_DISPLAY) ?: time
