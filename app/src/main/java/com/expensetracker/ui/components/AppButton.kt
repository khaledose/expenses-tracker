package com.expensetracker.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.expensetracker.ui.theme.AppDimens

private val AppButtonShape = RoundedCornerShape(12.dp)

/** Filled primary action at the ledger 12 dp radius and 48 dp minimum. */
@Composable
fun AppButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = AppDimens.controlMin),
        enabled = enabled,
        shape = AppButtonShape,
        colors = colors,
        content = content,
    )
}

/** Outlined secondary action at the ledger 12 dp radius and 48 dp minimum. */
@Composable
fun AppOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = AppDimens.controlMin),
        enabled = enabled,
        shape = AppButtonShape,
        contentPadding = contentPadding,
        content = content,
    )
}

/** Text-only tertiary action at the ledger 12 dp radius and 48 dp minimum. */
@Composable
fun AppTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = AppDimens.controlMin),
        enabled = enabled,
        shape = AppButtonShape,
        content = content,
    )
}
