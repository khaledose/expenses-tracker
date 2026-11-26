package com.expensetracker.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.expensetracker.ui.theme.Amount

/**
 * A single amount with tabular figures and end alignment. Pass an already
 * formatted string and keep the default style so digits hold their column.
 */
@Composable
fun AmountText(
    amount: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.Amount,
    color: Color = Color.Unspecified,
) {
    Text(
        text = amount,
        modifier = modifier,
        color = color,
        style = style,
        textAlign = TextAlign.End,
        maxLines = 1,
    )
}
