package com.expensetracker.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.expensetracker.ui.theme.AppDimens

/**
 * Sticky primary action shared by every form: hairline divider, navigation and
 * IME insets, and one full-width 48 dp button.
 */
@Composable
fun AppSaveBar(
    label: String,
    onSave: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    saving: Boolean = false,
    savingLabel: String = label,
    enabled: Boolean = true,
    showDivider: Boolean = true,
    applyNavigationBarsPadding: Boolean = true,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = AppDimens.saveBarHeight)
                .then(
                    if (applyNavigationBarsPadding) {
                        Modifier.navigationBarsPadding()
                    } else {
                        Modifier
                    },
                )
                .imePadding(),
        ) {
            if (showDivider) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            AppButton(
                onClick = onSave,
                enabled = enabled && !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppDimens.gutter, vertical = 8.dp)
                    .testTag(testTag),
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(AppDimens.iconInline),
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
