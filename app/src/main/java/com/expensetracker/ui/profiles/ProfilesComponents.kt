package com.expensetracker.ui.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expensetracker.R
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar

/**
 * Full-screen editor page shell: top app bar with Back, one scrolling column,
 * and a sticky save action within thumb reach. Editors are pages inside the
 * Profiles destination, not dialogs.
 */
@Composable
internal fun EditorPage(
    title: String,
    screenTag: String,
    onBack: () -> Unit,
    saveTag: String,
    saving: Boolean,
    saveEnabled: Boolean = true,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(screenTag),
    ) {
        AppTopAppBar(
            title = title,
            navigationIcon = { AppBackButton(onBack = onBack) },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
        EditorSaveBar(
            saving = saving,
            enabled = saveEnabled,
            onSave = onSave,
            testTag = saveTag,
        )
    }
}

@Composable
internal fun EditorSaveBar(
    saving: Boolean,
    enabled: Boolean,
    onSave: () -> Unit,
    testTag: String,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            androidx.compose.material3.Button(
                onClick = onSave,
                enabled = enabled && !saving,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(testTag),
            ) {
                Text(if (saving) ProfilesText.SAVING else ProfilesText.SAVE)
            }
        }
    }
}

/** Read-only label/value pair used by the profile detail surface. */
@Composable
internal fun ProfileValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (supporting != null) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun StatusBadges(
    autoCreated: Boolean,
    needsSetup: Boolean,
    testId: String,
) {
    if (!autoCreated && !needsSetup) return
    StatusBadgeRow(
        autoCreated = autoCreated,
        needsSetup = needsSetup,
        testId = testId,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusBadgeRow(
    autoCreated: Boolean,
    needsSetup: Boolean,
    testId: String,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        if (autoCreated) {
            StatusBadge(
                text = ProfilesText.AUTO_CREATED,
                modifier = Modifier.testTag("badge_auto_created_$testId"),
            )
        }
        if (needsSetup) {
            StatusBadge(
                text = ProfilesText.NEEDS_SETUP,
                modifier = Modifier.testTag("badge_needs_setup_$testId"),
            )
        }
    }
}

@Composable
private fun StatusBadge(text: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

internal data class PickerOption(
    val key: String?,
    val label: String,
)

/**
 * Read-only button that opens a Material dropdown. Type lists are short, so a
 * menu is the right control; a bottom sheet would add a second navigation
 * layer for no benefit.
 */
@Composable
internal fun PickerField(
    label: String,
    value: String,
    options: List<PickerOption>,
    onSelect: (String?) -> Unit,
    testTag: String,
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
                        text = { Text(option.label) },
                        onClick = {
                            onSelect(option.key)
                            expanded = false
                        },
                        modifier = Modifier.testTag(
                            "${testTag}_option_${option.key ?: "none"}",
                        ),
                    )
                }
            }
        }
    }
}

/** Quiet in-page "choose from inbox" affordance shared by both editors. */
@Composable
internal fun ChooseFromInboxButton(
    onClick: () -> Unit,
    enabled: Boolean,
    testTag: String,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(testTag),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_inbox),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = ProfilesText.CHOOSE_FROM_INBOX,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** One current sender value with an explicit Remove action. */
@Composable
internal fun SenderValueRow(
    sender: String,
    enabled: Boolean,
    onRemove: () -> Unit,
    rowTag: String,
    removeTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(rowTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = sender,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onRemove,
            enabled = enabled,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(removeTag),
        ) {
            Text(ProfilesText.REMOVE)
        }
    }
}
