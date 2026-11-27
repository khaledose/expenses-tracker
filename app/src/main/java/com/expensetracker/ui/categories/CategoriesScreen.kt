package com.expensetracker.ui.categories

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.CategoryPicker
import com.expensetracker.ui.components.CategorySwatch
import com.expensetracker.ui.components.CategoryVisuals
import com.expensetracker.ui.components.EmptyState
import com.expensetracker.ui.components.SectionHeader

/**
 * Actions the Categories surface exposes. Grouping them keeps the stateful
 * screen, the stateless content used by Compose tests, the editor, and the
 * confirmation dialog in sync.
 */
data class CategoriesActions(
    val onAdd: () -> Unit,
    val onEdit: (String) -> Unit,
    val onDismissForm: () -> Unit,
    val onName: (String) -> Unit,
    val onIcon: (String) -> Unit,
    val onColor: (String) -> Unit,
    val onSave: () -> Unit,
    val onRemove: (String) -> Unit,
    val onDismissDelete: () -> Unit,
    val onDeleteDestination: (String?) -> Unit,
    val onDeleteBudgetAction: (CategoryBudgetAction) -> Unit,
    val onConfirmDelete: () -> Unit,
    val onMessageShown: () -> Unit = {},
)

/**
 * Categories destination: a flat list of icon/color/name/usage rows plus a
 * full-screen add/edit editor and Material confirmation dialogs for
 * remove/reassign.
 *
 * It is a subpage, so it owns a top app bar with a back affordance and does not
 * re-apply system insets. The editor is a full-size dialog with its own
 * Scaffold so it covers the list, answers system Back, and keeps a sticky save
 * action within one-handed reach.
 */
@Composable
fun CategoriesScreen(
    viewModel: CategoriesViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    CategoriesContent(
        state = state,
        actions = CategoriesActions(
            onAdd = viewModel::openCreate,
            onEdit = viewModel::openEdit,
            onDismissForm = viewModel::closeForm,
            onName = viewModel::setName,
            onIcon = viewModel::setIcon,
            onColor = viewModel::setColor,
            onSave = viewModel::save,
            onRemove = viewModel::requestDelete,
            onDismissDelete = viewModel::dismissDelete,
            onDeleteDestination = viewModel::setDeleteDestination,
            onDeleteBudgetAction = viewModel::setDeleteBudgetAction,
            onConfirmDelete = viewModel::confirmDelete,
            onMessageShown = viewModel::onMessageShown,
        ),
        onBack = onBack,
        modifier = modifier,
    )
}

/** State-driven surface used by both the app and Compose UI tests. */
@Composable
internal fun CategoriesContent(
    state: CategoriesUiState,
    actions: CategoriesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val form = state.form
    val delete = state.delete

    BackHandler(enabled = form != null || delete != null) {
        when {
            form != null -> actions.onDismissForm()
            delete != null -> actions.onDismissDelete()
        }
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_categories"),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AppTopAppBar(
                title = CategoriesText.TITLE,
                navigationIcon = { AppBackButton(onBack = onBack) },
                actions = {
                    IconButton(
                        onClick = actions.onAdd,
                        modifier = Modifier.testTag("categories_add"),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = CategoriesText.ADD,
                        )
                    }
                },
            )

            state.message?.let { message ->
                MessageBand(
                    message = message,
                    onDismiss = actions.onMessageShown,
                )
            }

            when {
                state.loading -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("categories_loading"),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                }

                state.loadError != null -> EmptyState(
                    title = "Categories unavailable",
                    message = state.loadError,
                    showIcon = false,
                    modifier = Modifier.testTag("categories_error"),
                )

                state.isEmpty -> EmptyState(
                    title = CategoriesText.EMPTY_TITLE,
                    message = CategoriesText.EMPTY_MESSAGE,
                    actionLabel = CategoriesText.EMPTY_ACTION,
                    onAction = actions.onAdd,
                    iconRes = R.drawable.ic_receipt_long,
                    modifier = Modifier.testTag("categories_empty"),
                )

                else -> LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("categories_list"),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(state.rows, key = { it.id }) { row ->
                        CategoryRow(display = row, onEdit = actions.onEdit)
                        if (row != state.rows.last()) {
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

    form?.let { formState ->
        CategoryFormEditor(
            form = formState,
            saving = state.saving,
            onDismiss = actions.onDismissForm,
            onName = actions.onName,
            onIcon = actions.onIcon,
            onColor = actions.onColor,
            onSave = actions.onSave,
            onRemove = {
                formState.categoryId?.let(actions.onRemove)
            },
        )
    }

    delete?.let { deleteState ->
        CategoryDeleteDialog(
            delete = deleteState,
            categories = state.categories,
            saving = state.saving,
            onDismiss = actions.onDismissDelete,
            onDestination = actions.onDeleteDestination,
            onBudgetAction = actions.onDeleteBudgetAction,
            onConfirm = actions.onConfirmDelete,
        )
    }
}

@Composable
private fun MessageBand(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("categories_message"),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Dismiss")
            }
        }
    }
}

@Composable
private fun CategoryRow(
    display: CategoryRowDisplay,
    onEdit: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag(display.testTag)
            .clickable(
                onClickLabel = CategoriesText.EDIT_ACTION,
                role = Role.Button,
            ) { onEdit(display.id) }
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategorySwatch(
            iconKey = display.iconKey,
            colorHex = display.colorHex,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = display.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = display.supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (display.hasBudget) {
                    Text(
                        text = "· Budget",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CategoryFormEditor(
    form: CategoryFormState,
    saving: Boolean,
    onDismiss: () -> Unit,
    onName: (String) -> Unit,
    onIcon: (String) -> Unit,
    onColor: (String) -> Unit,
    onSave: () -> Unit,
    onRemove: () -> Unit,
) {
    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("category_form"),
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
                                modifier = Modifier.testTag("category_form_cancel"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_close),
                                    contentDescription = CategoriesText.CANCEL,
                                )
                            }
                        },
                    )
                },
                bottomBar = {
                    CategorySaveBar(saving = saving, onSave = onSave)
                },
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
                            modifier = Modifier.testTag("category_form_error"),
                        )
                    }

                    OutlinedTextField(
                        value = form.name,
                        onValueChange = onName,
                        label = { Text(CategoriesText.NAME_LABEL) },
                        singleLine = true,
                        isError = form.nameError != null,
                        supportingText = {
                            Text(form.nameError ?: MAX_NAME_HINT)
                        },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("category_form_name"),
                    )

                    SectionHeader(
                        title = CategoriesText.ICON_SECTION,
                    )
                    form.iconError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    IconPalette(
                        selectedKey = form.iconKey,
                        enabled = !saving,
                        onSelect = onIcon,
                    )

                    SectionHeader(
                        title = CategoriesText.COLOR_SECTION,
                    )
                    form.colorError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    ColorPalette(
                        selectedHex = form.colorHex,
                        enabled = !saving,
                        onSelect = onColor,
                    )

                    if (form.isEditing && form.isOtherFallback) {
                        Text(
                            text = CategoriesText.OTHER_PROTECTION,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("category_form_other_note"),
                        )
                    }

                    if (form.isEditing && !form.isOtherFallback) {
                        TextButton(
                            onClick = onRemove,
                            enabled = !saving,
                            modifier = Modifier.testTag("category_form_remove"),
                        ) {
                            Text(
                                text = CategoriesText.REMOVE,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Sticky bottom action bar: one full-width primary action, above the
 * navigation bar and keyboard insets so it stays reachable one-handed.
 */
@Composable
private fun CategorySaveBar(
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
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .heightIn(min = 48.dp)
                    .testTag("category_form_save"),
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Text(
                        text = CategoriesText.SAVING,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                } else {
                    Text(CategoriesText.SAVE)
                }
            }
        }
    }
}

/**
 * Equal-width icon chooser. Five cells per row so the ten authored icons form
 * two balanced rows; each cell takes its share of the content width instead of
 * sitting in a fixed 48 dp cluster on the leading edge.
 */
@Composable
private fun IconPalette(
    selectedKey: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CategoryVisuals.icons.chunked(ICON_ROW_SIZE).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { option ->
                    val selected = option.key == selectedKey
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            )
                            .selectable(
                                selected = selected,
                                enabled = enabled,
                                role = Role.RadioButton,
                                onClick = { onSelect(option.key) },
                            )
                            .semantics { contentDescription = option.label }
                            .testTag("category_form_icon_${option.key}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(option.iconRes),
                            contentDescription = null,
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Equal-width color chooser. Six cells per row so the six authored swatches form
 * one complete row; the circular swatch sits inset inside its touch cell so the
 * row keeps an even rhythm without an oversized circle.
 */
@Composable
private fun ColorPalette(
    selectedHex: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CategoryVisuals.colors.chunked(COLOR_ROW_SIZE).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { option ->
                    val selected = option.hex.equals(selectedHex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = selected,
                                enabled = enabled,
                                role = Role.RadioButton,
                                onClick = { onSelect(option.hex) },
                            )
                            .semantics { contentDescription = option.label }
                            .testTag("category_form_color_${option.hex.removePrefix("#")}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(COLOR_SWATCH_INSET)
                                .clip(CircleShape)
                                .background(
                                    CategoryVisuals.color(
                                        hex = option.hex,
                                        fallback = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                                .then(
                                    if (selected) {
                                        Modifier.border(
                                            width = 2.dp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            shape = CircleShape,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    tint = androidx.compose.ui.graphics.Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryDeleteDialog(
    delete: CategoryDeleteState,
    categories: List<CategoryRecord>,
    saving: Boolean,
    onDismiss: () -> Unit,
    onDestination: (String?) -> Unit,
    onBudgetAction: (CategoryBudgetAction) -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !saving,
            dismissOnClickOutside = !saving,
        ),
        title = { Text(CategoriesText.removeTitle(delete.categoryName)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = CategoriesText.REMOVE_MESSAGE,
                    style = MaterialTheme.typography.bodyMedium,
                )

                CategoryPicker(
                    categories = categories,
                    selectedCategoryId = delete.destinationId,
                    onSelect = onDestination,
                    label = CategoriesText.DESTINATION_LABEL,
                    placeholder = "Choose a category",
                    excludeCategoryId = delete.categoryId,
                    error = delete.destinationError,
                    enabled = !saving,
                    testTag = "category_delete_picker",
                )

                if (delete.hasBudget) {
                    SectionHeader(
                        title = CategoriesText.BUDGET_SECTION,
                    )
                    BudgetActionRow(
                        title = CategoriesText.BUDGET_MOVE,
                        supporting = CategoriesText.BUDGET_MOVE_SUPPORT,
                        selected = delete.budgetAction == CategoryBudgetAction.MOVE,
                        enabled = !saving,
                        testTag = "category_delete_budget_move",
                        onClick = { onBudgetAction(CategoryBudgetAction.MOVE) },
                    )
                    BudgetActionRow(
                        title = CategoriesText.BUDGET_DELETE,
                        supporting = CategoriesText.BUDGET_DELETE_SUPPORT,
                        selected = delete.budgetAction == CategoryBudgetAction.DELETE,
                        enabled = !saving,
                        testTag = "category_delete_budget_delete",
                        onClick = { onBudgetAction(CategoryBudgetAction.DELETE) },
                    )
                }

                delete.generalError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("category_delete_error"),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !saving,
                modifier = Modifier.testTag("category_delete_confirm"),
            ) {
                Text(
                    text = CategoriesText.REMOVE_CONFIRM,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !saving,
                modifier = Modifier.testTag("category_delete_cancel"),
            ) {
                Text(CategoriesText.CANCEL)
            }
        },
        modifier = Modifier.testTag("category_delete_dialog"),
    )
}

@Composable
private fun BudgetActionRow(
    title: String,
    supporting: String,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .testTag(testTag)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Shared helper for the swatch size used by the screenshot preview. */
internal const val MAX_NAME_HINT: String = "40 characters or fewer"

/** Ten authored icons, five per row, so both rows stay balanced. */
private const val ICON_ROW_SIZE = 5

/** Six authored colors, one complete row with no ragged trailing gap. */
private const val COLOR_ROW_SIZE = 6

/** Inset from the 48 dp touch cell to the circular swatch inside it. */
private val COLOR_SWATCH_INSET = 4.dp
