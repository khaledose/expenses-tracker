package com.expensetracker.ui.merchants

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppFormScreen
import com.expensetracker.ui.components.AppListRow
import com.expensetracker.ui.components.AppSaveBar
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.CategoryPicker
import com.expensetracker.ui.components.EmptyState

/**
 * Actions the Merchants surface exposes. Grouping them keeps the stateful
 * screen, the stateless content used by Compose tests, and the full-screen
 * editor in sync.
 */
data class MerchantsActions(
    val onQuery: (String) -> Unit,
    val onEdit: (String) -> Unit,
    val onDismissEdit: () -> Unit,
    val onAlias: (String) -> Unit,
    val onCategory: (String?) -> Unit,
    val onSave: () -> Unit,
    val onMessageShown: () -> Unit = {},
)

/**
 * Merchants destination: a searchable flat list of alias/name, category, and
 * live transaction count. Tapping a row opens a full-screen editor for the
 * alias and category; the merchant name itself is read-only and there is no
 * delete action in this round.
 *
 * It is a subpage, so it owns a top app bar with a back affordance and does not
 * re-apply system insets. The editor is the shared full-screen form so it covers
 * the list, answers system Back, and keeps a sticky save action within
 * one-handed reach.
 */
@Composable
fun MerchantsScreen(
    viewModel: MerchantsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MerchantsContent(
        state = state,
        actions = MerchantsActions(
            onQuery = viewModel::setQuery,
            onEdit = viewModel::openEdit,
            onDismissEdit = viewModel::closeEdit,
            onAlias = viewModel::setAlias,
            onCategory = viewModel::setCategory,
            onSave = viewModel::save,
            onMessageShown = viewModel::onMessageShown,
        ),
        onBack = onBack,
        modifier = modifier,
    )
}

/** State-driven surface used by both the app and Compose UI tests. */
@Composable
internal fun MerchantsContent(
    state: MerchantsUiState,
    actions: MerchantsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val edit = state.edit

    BackHandler(enabled = edit != null) {
        if (edit != null) actions.onDismissEdit()
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_merchants"),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AppTopAppBar(
                title = MerchantsText.TITLE,
                navigationIcon = { AppBackButton(onBack = onBack) },
            )

            state.message?.let { message ->
                MessageBand(
                    message = message,
                    onDismiss = actions.onMessageShown,
                )
            }

            if (state.loading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("merchants_loading"),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                }
            } else if (state.loadError != null) {
                EmptyState(
                    title = MerchantsText.LOAD_ERROR_TITLE,
                    message = state.loadError,
                    showIcon = false,
                    modifier = Modifier.testTag("merchants_error"),
                )
            } else {
                if (state.merchants.isNotEmpty()) {
                    MerchantSearchField(
                        query = state.query,
                        onQuery = actions.onQuery,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        state.isEmpty -> EmptyState(
                            title = MerchantsText.EMPTY_TITLE,
                            message = MerchantsText.EMPTY_MESSAGE,
                            iconRes = R.drawable.ic_receipt_long,
                            modifier = Modifier.testTag("merchants_empty"),
                        )

                        state.hasNoSearchResults -> EmptyState(
                            title = MerchantsText.NO_RESULTS_TITLE,
                            message = MerchantsText.NO_RESULTS_MESSAGE,
                            showIcon = false,
                            modifier = Modifier.testTag("merchants_no_results"),
                        )

                        else -> LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("merchants_list"),
                            contentPadding = PaddingValues(bottom = 16.dp),
                        ) {
                            items(state.rows, key = { it.id }) { row ->
                                MerchantRow(display = row, onEdit = actions.onEdit)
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
        }
    }

    edit?.let { editState ->
        MerchantEditor(
            edit = editState,
            categories = state.categories,
            saving = state.saving,
            onDismiss = actions.onDismissEdit,
            onAlias = actions.onAlias,
            onCategory = actions.onCategory,
            onSave = actions.onSave,
        )
    }
}

@Composable
private fun MerchantSearchField(
    query: String,
    onQuery: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        label = { Text(MerchantsText.SEARCH_LABEL) },
        placeholder = { Text(MerchantsText.SEARCH_PLACEHOLDER) },
        leadingIcon = {
            Icon(
                painter = painterResource(R.drawable.ic_search),
                contentDescription = null,
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(
                    onClick = { onQuery("") },
                    modifier = Modifier.testTag("merchant_search_clear"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = MerchantsText.SEARCH_CLEAR,
                    )
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Words,
            imeAction = ImeAction.Search,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("merchant_search"),
    )
}

@Composable
private fun MessageBand(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("merchants_message"),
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
private fun MerchantRow(
    display: MerchantRowDisplay,
    onEdit: (String) -> Unit,
) {
    AppListRow(
        title = display.displayName,
        onClick = { onEdit(display.id) },
        onClickLabel = MerchantsText.EDIT_ACTION,
        testTag = display.testTag,
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = display.supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // One exception line, only when an alias hides the raw name.
                if (display.showsRawName) {
                    Text(
                        text = display.rawLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
    )
}

@Composable
private fun MerchantEditor(
    edit: MerchantEditState,
    categories: List<CategoryRecord>,
    saving: Boolean,
    onDismiss: () -> Unit,
    onAlias: (String) -> Unit,
    onCategory: (String?) -> Unit,
    onSave: () -> Unit,
) {
    AppFormScreen(
        title = MerchantsText.EDIT_TITLE,
        onDismiss = onDismiss,
        dismissEnabled = !saving,
        dismissOnClickOutside = false,
        testTag = "merchant_edit_dialog",
        closeTag = "merchant_cancel",
        closeLabel = MerchantsText.CANCEL,
        saveBar = {
            AppSaveBar(
                label = MerchantsText.SAVE,
                savingLabel = MerchantsText.SAVING,
                saving = saving,
                onSave = onSave,
                testTag = "merchant_save",
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = MerchantsText.NAME_LABEL,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = edit.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("merchant_edit_name"),
            )
        }

        OutlinedTextField(
            value = edit.alias,
            onValueChange = onAlias,
            label = { Text(MerchantsText.ALIAS_LABEL) },
            singleLine = true,
            isError = edit.aliasError != null,
            supportingText = {
                Text(edit.aliasError ?: MerchantsText.ALIAS_SUPPORT)
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("merchant_edit_alias"),
        )

        CategoryPicker(
            categories = categories,
            selectedCategoryId = edit.categoryId,
            onSelect = onCategory,
            label = MerchantsText.CATEGORY_LABEL,
            placeholder = MerchantsText.CATEGORY_PLACEHOLDER,
            error = edit.categoryError,
            enabled = !saving,
            testTag = "merchant_edit_category",
        )

        edit.generalError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("merchant_edit_error"),
            )
        }
    }
}
