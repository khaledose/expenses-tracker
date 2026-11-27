package com.expensetracker.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.expensetracker.R
import com.expensetracker.ui.theme.AppDimens

/**
 * Full-screen create/edit form: dialog window, app bar with a close icon, one
 * scrolling 16 dp column, and a caller-supplied sticky save bar. System Back
 * and outside taps dismiss only while [dismissEnabled] is true.
 */
@Composable
fun AppFormScreen(
    title: String,
    onDismiss: () -> Unit,
    testTag: String,
    closeTag: String,
    closeLabel: String,
    saveBar: @Composable () -> Unit,
    dismissEnabled: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = { if (dismissEnabled) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = dismissEnabled,
            dismissOnClickOutside = dismissOnClickOutside,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag(testTag),
            color = MaterialTheme.colorScheme.background,
        ) {
            Scaffold(
                topBar = {
                    AppTopAppBar(
                        title = title,
                        navigationIcon = {
                            IconButton(
                                onClick = { if (dismissEnabled) onDismiss() },
                                enabled = dismissEnabled,
                                modifier = Modifier.testTag(closeTag),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_close),
                                    contentDescription = closeLabel,
                                )
                            }
                        },
                    )
                },
                bottomBar = saveBar,
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(
                            horizontal = AppDimens.gutter,
                            vertical = AppDimens.gutter,
                        ),
                    verticalArrangement = Arrangement.spacedBy(AppDimens.fieldGap),
                    content = content,
                )
            }
        }
    }
}
