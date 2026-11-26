package com.expensetracker.ui.transactions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.expensetracker.R
import com.expensetracker.data.repository.TransactionEditorOptions
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.CategoryPicker
import com.expensetracker.ui.components.ProfilePicker
import com.expensetracker.ui.theme.AmountLargeTextStyle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val EDIT_TIME_DISPLAY: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val EDIT_DATE_DISPLAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

private const val TITLE_EDIT = "Edit transaction"
private const val TITLE_CREATE = "Add transaction"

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
    options: TransactionEditorOptions,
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

    // A legacy row may carry only the parser enum. Resolve the seeded category
    // row once the live options arrive so the picker shows a real selection.
    LaunchedEffect(options.categories) {
        if (draft.categoryId == null) {
            val match = options.categories.firstOrNull {
                it.systemKey == draft.category.name && !it.isDeleted
            }
            if (match != null) draft = draft.copy(categoryId = match.id)
        }
    }

    fun submit() {
        when (val result = TransactionEditParser.parse(draft, options.categories, options.profiles)) {
            is TransactionEditParseResult.Valid -> onSave(result.edit)
            is TransactionEditParseResult.Invalid -> errors = result.errors
        }
    }

    EditorDialog(onDismiss = { if (!saving) onDismiss() }) {
        Scaffold(
            topBar = {
                AppTopAppBar(
                    title = TITLE_EDIT,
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
            bottomBar = {
                EditorSaveBar(
                    saving = saving,
                    label = "Save changes",
                    savingLabel = "Saving...",
                    onSave = ::submit,
                    testTag = "edit_save",
                )
            },
        ) { innerPadding ->
            EditorFormColumn(innerPadding) {
                Text(
                    text = editorSubtitle(item),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                AmountCurrencyFields(
                    amount = draft.amount,
                    currency = draft.currency,
                    amountError = errors.amount,
                    currencyError = errors.currency,
                    amountTag = "edit_amount",
                    currencyTag = "edit_currency",
                    onAmount = { draft = draft.copy(amount = it) },
                    onCurrency = { draft = draft.copy(currency = it.uppercase(Locale.ROOT)) },
                )

                DirectionField(
                    selected = draft.direction,
                    tagPrefix = "edit_direction",
                    onSelect = { draft = draft.copy(direction = it) },
                )

                DateTimeFields(
                    date = draft.dateDisplay(),
                    time = draft.timeDisplay(),
                    dateError = errors.date,
                    timeError = errors.time,
                    dateTag = "edit_date",
                    timeTag = "edit_time",
                    onPickDate = { showDatePicker = true },
                    onPickTime = { showTimePicker = true },
                )

                val merchantCategoryName = options.knownMerchantCategoryName(draft.merchant)
                OutlinedTextField(
                    value = draft.merchant,
                    onValueChange = { draft = draft.copy(merchant = it) },
                    label = { Text("Merchant") },
                    singleLine = true,
                    supportingText = merchantCategoryName?.let { categoryName ->
                        {
                            Text(
                                TransactionsText.knownMerchantHint(categoryName),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_merchant"),
                )

                CategoryPicker(
                    categories = options.categories,
                    selectedCategoryId = draft.categoryId,
                    onSelect = { categoryId ->
                        val record = options.categories.firstOrNull { it.id == categoryId }
                        draft = draft.copy(
                            categoryId = categoryId,
                            category = record?.enumValue() ?: draft.category,
                        )
                    },
                    label = "Category",
                    error = errors.category,
                    testTag = "edit_category",
                )

                ProfilePicker(
                    profiles = options.profiles,
                    selectedProfileId = draft.profileId,
                    onSelect = { draft = draft.copy(profileId = it) },
                    label = "Profile",
                    includeUnassigned = true,
                    error = errors.profile,
                    testTag = "edit_profile",
                )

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

                NotesField(
                    notes = draft.notes,
                    error = errors.notes,
                    testTag = "edit_notes",
                    onNotes = { draft = draft.copy(notes = it) },
                )

                OutlinedTextField(
                    value = draft.reference,
                    onValueChange = { draft = draft.copy(reference = it) },
                    label = { Text("Reference") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_reference"),
                )            }

            if (showDatePicker) {
                EditorDatePickerDialog(
                    initialIsoDate = draft.date,
                    onDismiss = { showDatePicker = false },
                    onPick = { date ->
                        draft = draft.copy(date = date.toString())
                        showDatePicker = false
                    },
                )
            }

            if (showTimePicker) {
                EditorTimePickerDialog(
                    initialTime = draft.localTimeOrNull() ?: LocalTime.NOON,
                    onDismiss = { showTimePicker = false },
                    onPick = { time ->
                        draft = draft.copy(time = formatEditorTime(time))
                        showTimePicker = false
                    },
                )
            }
        }
    }
}

/**
 * Full-screen manual-entry form. Same scaffold and pickers as the edit form,
 * but starting from empty values with a live Cash wallet preselected when one
 * exists. With no Cash wallet the draft stays Unassigned; it never creates one.
 * Validation failures stay inline and never close the screen.
 */
@Composable
internal fun TransactionCreateScreen(
    options: TransactionEditorOptions,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (ManualTransaction) -> Unit,
    today: LocalDate = LocalDate.now(com.expensetracker.domain.model.TransactionFilter.BANK_LOCAL_ZONE),
    now: LocalTime = LocalTime.now(com.expensetracker.domain.model.TransactionFilter.BANK_LOCAL_ZONE),
) {
    var draft by remember {
        mutableStateOf(
            TransactionCreateDraft.initial(
                today = today,
                time = now,
                cashProfileId = options.cashProfileId,
            ),
        )
    }
    var errors by remember { mutableStateOf(TransactionCreateErrors()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var profileTouched by remember { mutableStateOf(false) }

    // Options can arrive a frame after the screen opens (Room emission). Fill
    // Cash only while the user has not made an explicit choice.
    LaunchedEffect(options.cashProfileId) {
        val cash = options.cashProfileId
        if (!profileTouched && cash != null && draft.profileId == null) {
            draft = draft.copy(profileId = cash)
        }
    }

    fun submit() {
        when (val result = TransactionCreateParser.parse(draft, options, today = today)) {
            is TransactionCreateParseResult.Valid -> onSave(result.manual)
            is TransactionCreateParseResult.Invalid -> errors = result.errors
        }
    }

    EditorDialog(onDismiss = { if (!saving) onDismiss() }) {
        Scaffold(
            topBar = {
                AppTopAppBar(
                    title = TITLE_CREATE,
                    navigationIcon = {
                        IconButton(
                            onClick = { if (!saving) onDismiss() },
                            enabled = !saving,
                            modifier = Modifier.testTag("create_cancel"),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = "Cancel",
                            )
                        }
                    },
                )
            },
            bottomBar = {
                EditorSaveBar(
                    saving = saving,
                    label = "Add transaction",
                    savingLabel = "Adding...",
                    onSave = ::submit,
                    testTag = "create_save",
                )
            },
        ) { innerPadding ->
            EditorFormColumn(innerPadding) {
                Text(
                    text = "Manual entry · no bank message",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                AmountCurrencyFields(
                    amount = draft.amount,
                    currency = draft.currency,
                    amountError = errors.amount,
                    currencyError = errors.currency,
                    amountTag = "create_amount",
                    currencyTag = "create_currency",
                    onAmount = { draft = draft.copy(amount = it) },
                    onCurrency = { draft = draft.copy(currency = it.uppercase(Locale.ROOT)) },
                )

                DirectionField(
                    selected = draft.direction,
                    tagPrefix = "create_direction",
                    onSelect = { draft = draft.copy(direction = it) },
                )

                DateTimeFields(
                    date = draft.dateDisplay(),
                    time = draft.timeDisplay(),
                    dateError = errors.date,
                    timeError = errors.time,
                    dateTag = "create_date",
                    timeTag = "create_time",
                    onPickDate = { showDatePicker = true },
                    onPickTime = { showTimePicker = true },
                )

                val merchantCategoryName = options.knownMerchantCategoryName(draft.merchant)
                OutlinedTextField(
                    value = draft.merchant,
                    onValueChange = { draft = draft.copy(merchant = it) },
                    label = { Text("Merchant (optional)") },
                    singleLine = true,
                    isError = errors.merchant != null,
                    supportingText = when {
                        errors.merchant != null -> {
                            { Text(requireNotNull(errors.merchant)) }
                        }

                        merchantCategoryName != null -> {
                            {
                                Text(
                                    TransactionsText.knownMerchantHint(merchantCategoryName),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        else -> null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_merchant"),
                )

                CategoryPicker(
                    categories = options.categories,
                    selectedCategoryId = draft.categoryId,
                    onSelect = { draft = draft.copy(categoryId = it) },
                    label = "Category",
                    error = errors.category,
                    testTag = "create_category",
                )

                ProfilePicker(
                    profiles = options.profiles,
                    selectedProfileId = draft.profileId,
                    onSelect = {
                        profileTouched = true
                        draft = draft.copy(profileId = it)
                    },
                    label = "Profile",
                    includeUnassigned = true,
                    error = errors.profile,
                    testTag = "create_profile",
                )

                NotesField(
                    notes = draft.notes,
                    error = errors.notes,
                    testTag = "create_notes",
                    onNotes = { draft = draft.copy(notes = it) },
                )
            }

            if (showDatePicker) {
                EditorDatePickerDialog(
                    initialIsoDate = draft.date,
                    onDismiss = { showDatePicker = false },
                    onPick = { date ->
                        draft = draft.copy(date = date.toString())
                        showDatePicker = false
                    },
                )
            }

            if (showTimePicker) {
                EditorTimePickerDialog(
                    initialTime = draft.localTimeOrNull() ?: LocalTime.NOON,
                    onDismiss = { showTimePicker = false },
                    onPick = { time ->
                        draft = draft.copy(time = formatEditorTime(time))
                        showTimePicker = false
                    },
                )
            }
        }
    }
}

@Composable
private fun EditorDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("transaction_editor_dialog"),
            color = MaterialTheme.colorScheme.background,
        ) {
            content()
        }
    }
}

@Composable
private fun EditorFormColumn(
    innerPadding: PaddingValues,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

@Composable
private fun AmountCurrencyFields(
    amount: String,
    currency: String,
    amountError: String?,
    currencyError: String?,
    amountTag: String,
    currencyTag: String,
    onAmount: (String) -> Unit,
    onCurrency: (String) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        OutlinedTextField(
            value = amount,
            onValueChange = onAmount,
            label = { Text("Amount") },
            singleLine = true,
            textStyle = AmountLargeTextStyle,
            isError = amountError != null,
            supportingText = amountError?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .weight(2f)
                .testTag(amountTag),
        )
        OutlinedTextField(
            value = currency,
            onValueChange = onCurrency,
            label = { Text("Currency") },
            singleLine = true,
            isError = currencyError != null,
            supportingText = currencyError?.let { { Text(it) } },
            modifier = Modifier
                .weight(1f)
                .testTag(currencyTag),
        )
    }
}

@Composable
private fun DirectionField(
    selected: Direction,
    tagPrefix: String,
    onSelect: (Direction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Direction", style = MaterialTheme.typography.titleSmall)
        SegmentedChoice(
            options = Direction.entries,
            selected = selected,
            label = TransactionsText::directionLabel,
            tag = { "$tagPrefix" + "_" + it.name.lowercase(Locale.ROOT) },
            onSelect = onSelect,
        )
    }
}

@Composable
private fun DateTimeFields(
    date: String,
    time: String,
    dateError: String?,
    timeError: String?,
    dateTag: String,
    timeTag: String,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
) {
    ReadOnlyValueField(
        label = "Date",
        value = date,
        iconRes = R.drawable.ic_calendar,
        error = dateError,
        testTag = dateTag,
        onClick = onPickDate,
    )
    ReadOnlyValueField(
        label = "Time",
        value = time,
        iconRes = R.drawable.ic_pending,
        error = timeError,
        testTag = timeTag,
        onClick = onPickTime,
    )
}

@Composable
private fun NotesField(
    notes: String,
    error: String?,
    testTag: String,
    onNotes: (String) -> Unit,
) {
    OutlinedTextField(
        value = notes,
        onValueChange = onNotes,
        label = { Text("Notes (optional)") },
        minLines = 2,
        maxLines = 4,
        isError = error != null,
        supportingText = {
            val counter = if (notes.isNotEmpty()) {
                "${notes.length}/${ManualTransaction.NOTES_MAX_LENGTH}"
            } else {
                null
            }
            if (error != null || counter != null) {
                Text(
                    text = error ?: counter.orEmpty(),
                    color = if (error != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    )
}

@Composable
private fun EditorSaveBar(
    saving: Boolean,
    label: String,
    savingLabel: String,
    onSave: () -> Unit,
    testTag: String,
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
                    .testTag(testTag),
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(savingLabel)
                } else {
                    Text(label)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> SegmentedChoice(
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
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
internal fun ReadOnlyValueField(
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
internal fun EditorDatePickerDialog(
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
internal fun EditorTimePickerDialog(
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

private fun editorSubtitle(item: TransactionListItem): String {
    val transaction = item.transaction
    val origin = TransactionsText.originLabel(transaction.origin)
    val bank = transaction.bankId
    return if (bank.isNullOrBlank()) {
        "$origin · ${TransactionsText.instrument(item)}"
    } else {
        "$bank · ${TransactionsText.instrument(item)} · $origin"
    }
}

private fun CategoryRecord.enumValue(): Category =
    systemKey
        ?.let { key -> runCatching { Category.valueOf(key) }.getOrNull() }
        ?: Category.OTHER

private fun formatEditorTime(time: LocalTime): String =
    String.format(Locale.US, "%02d:%02d", time.hour, time.minute)

private fun String.dateDisplay(): String =
    runCatching { LocalDate.parse(this) }.getOrNull()?.format(EDIT_DATE_DISPLAY) ?: this

private fun TransactionEditDraft.dateDisplay(): String = date.dateDisplay()

private fun TransactionCreateDraft.dateDisplay(): String = date.dateDisplay()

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

private fun TransactionCreateDraft.localTimeOrNull(): LocalTime? =
    TransactionCreateParser.parseTimeOrNull(time)

private fun TransactionEditDraft.timeDisplay(): String =
    localTimeOrNull()?.format(EDIT_TIME_DISPLAY) ?: time

private fun TransactionCreateDraft.timeDisplay(): String =
    localTimeOrNull()?.format(EDIT_TIME_DISPLAY) ?: time
