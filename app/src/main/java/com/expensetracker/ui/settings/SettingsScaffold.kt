package com.expensetracker.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar

/**
 * Common shell for a Settings subpage: flat top app bar with a back icon that
 * also answers the system Back gesture, one scrolling column, and an optional
 * snackbar host. The app Scaffold owns system insets, so this adds none.
 */
@Composable
fun SettingsSubpage(
    title: String,
    testTag: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(testTag),
    ) {
        AppTopAppBar(
            title = title,
            navigationIcon = { AppBackButton(onBack = onBack) },
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                content = content,
            )
            if (snackbarHostState != null) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

/**
 * Flat section: titleSmall heading, at most one supporting sentence, a 12 dp
 * content rhythm, then a hairline divider with 24 dp separation.
 */
@Composable
fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    supportingTag: String? = null,
    showDivider: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                )
                if (supporting != null) {
                    Text(
                        text = supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = if (supportingTag != null) {
                            Modifier.testTag(supportingTag)
                        } else {
                            Modifier
                        },
                    )
                }
            }
            content()
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 24.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

/** A wrapping button row so paired actions never overflow narrow screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsButtonRow(
    content: @Composable FlowRowScope.() -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Ready states use primary; an incomplete setup is a prompt, not a failure. */
@Composable
fun settingsStatusColor(present: Boolean): Color =
    if (present) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary

/**
 * A single-line status label. Status is always textual, never color-only, so a
 * color-blind user or a monochrome screenshot still reads the state.
 */
@Composable
fun SettingsStatusLine(
    text: String,
    present: Boolean,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = settingsStatusColor(present),
        modifier = modifier,
    )
}
