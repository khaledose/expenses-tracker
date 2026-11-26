package com.expensetracker.ui.review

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
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.data.repository.ReviewDetail
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.parse.SmsNormalizer
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.EmptyState
import com.expensetracker.ui.components.SectionHeader
import com.expensetracker.ui.theme.AmountLargeTextStyle
import com.expensetracker.ui.transactions.TransactionEditDraft
import com.expensetracker.ui.transactions.TransactionEditErrors
import com.expensetracker.ui.transactions.TransactionEditParseResult
import com.expensetracker.ui.transactions.TransactionEditParser
import com.expensetracker.ui.transactions.TransactionsText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val REVIEW_RECEIVED_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.US)
private val REVIEW_TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/**
 * Full-screen review detail. This is the only app surface allowed to render the
 * original SMS body; the body lives in local state read from [ReviewDetail] and
 * is never written to a notice, log, or notification.
 *
 * Approve reuses [TransactionEditParser] (the same validation as the transaction
 * editor) and hands the validated edit to [ReviewDetailViewModel.approve].
 */
@Composable
fun ReviewDetailScreen(
    viewModel: ReviewDetailViewModel,
    reviewItemId: String,
    onBack: () -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(reviewItemId) {
        viewModel.load(reviewItemId)
    }

    val notice = state.notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            snackbarHostState.showSnackbar(
                message = notice.message,
                withDismissAction = true,
            )
            viewModel.dismissNotice(notice.id)
        }
    }

    val outcome = state.outcome
    LaunchedEffect(outcome?.id) {
        if (outcome != null) {
            viewModel.consumeOutcome(outcome.id)
            onFinished()
        }
    }

    ReviewDetailContent(
        state = state,
        onBack = onBack,
        onApprove = { edit -> viewModel.approve(reviewItemId, edit) },
        onReject = { viewModel.reject(reviewItemId) },
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    )
}

@Composable
internal fun ReviewDetailContent(
    state: ReviewDetailUiState,
    onBack: () -> Unit,
    onApprove: (TransactionEdit) -> Unit,
    onReject: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val detail = state.detail
    var draft by remember(detail?.item?.id) { mutableStateOf(initialDraft(detail)) }
    var errors by remember(detail?.item?.id) { mutableStateOf(TransactionEditErrors()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var categoryExpanded by remember { mutableStateOf(false) }
    var showRejectDialog by remember { mutableStateOf(false) }
    val knownMerchantCategory = remember(draft.merchant, detail?.merchantCategoryHints) {
        val normalized = draft.merchant
            .takeIf { it.isNotBlank() }
            ?.let(SmsNormalizer::normalizeMerchant)
        normalized?.let { detail?.merchantCategoryHints?.get(it) }
    }

    fun submit() {
        when (val result = TransactionEditParser.parse(draft)) {
            is TransactionEditParseResult.Valid -> onApprove(result.edit)
            is TransactionEditParseResult.Invalid -> errors = result.errors
        }
    }

    if (showRejectDialog) {
        RejectConfirmationDialog(
            onDismiss = { showRejectDialog = false },
            onConfirm = {
                showRejectDialog = false
                onReject()
            },
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("review_detail_screen"),
        topBar = {
            AppTopAppBar(
                title = ReviewText.DETAIL_TITLE,
                navigationIcon = {
                    AppBackButton(onBack = onBack)
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (detail != null) {
                ReviewActionBar(
                    saving = state.saving,
                    onApprove = ::submit,
                    onReject = { showRejectDialog = true },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                state.loading -> CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(32.dp),
                )

                state.missing || detail == null -> EmptyState(
                    title = ReviewText.MISSING_TITLE,
                    message = ReviewText.MISSING_MESSAGE,
                    showIcon = false,
                    modifier = Modifier.align(Alignment.Center),
                )

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ReviewHeader(detail = detail, saving = state.saving)

                        SectionHeader(title = ReviewText.ORIGINAL_MESSAGE)
                        OriginalMessageCard(detail = detail)

                        SectionHeader(
                            title = ReviewText.TRANSACTION_DETAILS,
                            supporting = if (state.saving) ReviewText.APPROVING else null,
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
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                ),
                                modifier = Modifier
                                    .weight(2f)
                                    .testTag("review_amount"),
                            )
                            OutlinedTextField(
                                value = draft.currency,
                                onValueChange = {
                                    draft = draft.copy(currency = it.uppercase(Locale.ROOT))
                                },
                                label = { Text("Currency") },
                                singleLine = true,
                                isError = errors.currency != null,
                                supportingText = errors.currency?.let { { Text(it) } },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("review_currency"),
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Direction", style = MaterialTheme.typography.titleSmall)
                            SegmentedChoice(
                                options = Direction.entries,
                                selected = draft.direction,
                                label = TransactionsText::directionLabel,
                                tag = { "review_direction_${it.name.lowercase(Locale.ROOT)}" },
                                onSelect = { draft = draft.copy(direction = it) },
                            )
                        }

                        ReadOnlyValueField(
                            label = "Date",
                            value = draft.date,
                            iconRes = R.drawable.ic_calendar,
                            error = errors.date,
                            testTag = "review_date",
                            onClick = { showDatePicker = true },
                        )
                        ReadOnlyValueField(
                            label = "Time",
                            value = formattedTime(draft),
                            iconRes = R.drawable.ic_pending,
                            error = errors.time,
                            testTag = "review_time",
                            onClick = { showTimePicker = true },
                        )

                        OutlinedTextField(
                            value = draft.merchant,
                            onValueChange = { draft = draft.copy(merchant = it) },
                            label = { Text("Merchant") },
                            singleLine = true,
                            supportingText = knownMerchantCategory?.let { categoryName ->
                                {
                                    Text(
                                        TransactionsText.knownMerchantHint(categoryName),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("review_merchant"),
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Category", style = MaterialTheme.typography.titleSmall)
                            Box(modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { categoryExpanded = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("review_category"),
                                ) {
                                    Text(TransactionsText.categoryLabel(draft.category))
                                }
                                DropdownMenu(
                                    expanded = categoryExpanded,
                                    onDismissRequest = { categoryExpanded = false },
                                ) {
                                    Category.entries.forEach { category ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(TransactionsText.categoryLabel(category))
                                            },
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
                                tag = {
                                    "review_instrument_${it.name.lowercase(Locale.ROOT)}"
                                },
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
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("review_last4"),
                            )
                        }

                        OutlinedTextField(
                            value = draft.reference,
                            onValueChange = { draft = draft.copy(reference = it) },
                            label = { Text("Reference") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("review_reference"),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        ReviewDatePickerDialog(
            initialIsoDate = draft.date,
            onDismiss = { showDatePicker = false },
            onPick = { date ->
                draft = draft.copy(date = date.toString())
                showDatePicker = false
            },
        )
    }

    if (showTimePicker) {
        ReviewTimePickerDialog(
            initialTime = parsedTime(draft) ?: LocalTime.NOON,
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

@Composable
private fun ReviewHeader(
    detail: ReviewDetail,
    saving: Boolean,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("review_header"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = ReviewText.reasonLabel(detail.item.reason),
                    style = MaterialTheme.typography.titleSmall,
                    color = when (detail.item.reason) {
                        ReviewReason.LOW_CONFIDENCE -> MaterialTheme.colorScheme.tertiary
                        ReviewReason.PARSE_FAILURE -> MaterialTheme.colorScheme.error
                    },
                )
                if (detail.item.reason == ReviewReason.LOW_CONFIDENCE) {
                    Text(
                        text = ReviewText.confidenceLabel(detail.item.confidence),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("review_confidence"),
                    )
                }
            }
            Text(
                text = when (detail.item.reason) {
                    ReviewReason.LOW_CONFIDENCE -> ReviewText.LOW_CONFIDENCE_HINT
                    ReviewReason.PARSE_FAILURE -> ReviewText.PARSE_FAILURE_HINT
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (saving) {
                Text(
                    text = ReviewText.APPROVING,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun OriginalMessageCard(detail: ReviewDetail) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${detail.sender} · ${
                    detail.receivedAt.atZone(TransactionFilter.BANK_LOCAL_ZONE)
                        .format(REVIEW_RECEIVED_FORMAT)
                }",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SelectionContainer {
                Text(
                    text = detail.body,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("review_sms_body"),
                )
            }
        }
    }
}

@Composable
private fun ReviewActionBar(
    saving: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onReject,
                    enabled = !saving,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("review_reject"),
                ) {
                    Text(
                        text = ReviewText.REJECT,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Button(
                    onClick = onApprove,
                    enabled = !saving,
                    modifier = Modifier
                        .weight(2f)
                        .heightIn(min = 48.dp)
                        .testTag("review_approve"),
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (saving) ReviewText.APPROVING else ReviewText.APPROVE)
                }
            }
        }
    }
}

@Composable
private fun RejectConfirmationDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ReviewText.REJECT_DIALOG_TITLE) },
        text = { Text(ReviewText.REJECT_DIALOG_MESSAGE) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("review_reject_confirm"),
            ) {
                Text(
                    text = ReviewText.REJECT_CONFIRM,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("review_reject_cancel"),
            ) {
                Text(ReviewText.CANCEL)
            }
        },
    )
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
private fun ReviewDatePickerDialog(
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
                onClick = {
                    pickerState.selectedDateMillis?.let { onPick(it.toLocalDate()) }
                },
                enabled = pickerState.selectedDateMillis != null,
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(ReviewText.CANCEL) }
        },
    ) {
        DatePicker(state = pickerState, showModeToggle = false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewTimePickerDialog(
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
            TextButton(onClick = onDismiss) { Text(ReviewText.CANCEL) }
        },
    )
}

/**
 * Prefills the validated editor from the stored parser snapshot. A parse
 * failure has no snapshot, so amount/merchant/last4 start blank while date and
 * time fall back to the SMS receipt moment.
 */
internal fun initialDraft(detail: ReviewDetail?): TransactionEditDraft {
    val parsed = detail?.parsed
    if (parsed != null) {
        return TransactionEditDraft(
            amount = TransactionEditParser.formatAmountMinor(
                parsed.amountMinor,
                parsed.currency,
            ),
            currency = parsed.currency,
            direction = runCatching { Direction.valueOf(parsed.direction) }
                .getOrDefault(Direction.DEBIT),
            date = parsed.occurredOn,
            time = parsed.occurredTime,
            merchant = parsed.merchant.orEmpty(),
            category = runCatching { Category.valueOf(parsed.category) }
                .getOrDefault(Category.OTHER),
            instrumentType = runCatching { InstrumentType.valueOf(parsed.instrumentType) }
                .getOrDefault(InstrumentType.ACCOUNT),
            instrumentLast4 = parsed.instrumentLast4.orEmpty(),
            reference = parsed.reference.orEmpty(),
        )
    }

    val local = detail?.receivedAt?.atZone(TransactionFilter.BANK_LOCAL_ZONE)
    return TransactionEditDraft(
        amount = "",
        currency = "EGP",
        direction = Direction.DEBIT,
        date = local?.toLocalDate()?.toString().orEmpty(),
        time = local?.toLocalTime()?.format(REVIEW_TIME_FORMAT).orEmpty(),
        merchant = "",
        category = Category.OTHER,
        instrumentType = InstrumentType.ACCOUNT,
        instrumentLast4 = "",
        reference = "",
    )
}

private fun formattedTime(draft: TransactionEditDraft): String {
    val time = parsedTime(draft) ?: return draft.time
    return time.format(REVIEW_TIME_FORMAT)
}

private fun parsedTime(draft: TransactionEditDraft): LocalTime? =
    runCatching { LocalTime.parse(draft.time, TransactionEditParser.TIME_FORMAT) }.getOrNull()

private fun String.toPickerMillisOrNull(): Long? = runCatching { LocalDate.parse(this) }
    .getOrNull()
    ?.atStartOfDay(ZoneOffset.UTC)
    ?.toInstant()
    ?.toEpochMilli()

private fun Long.toLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
