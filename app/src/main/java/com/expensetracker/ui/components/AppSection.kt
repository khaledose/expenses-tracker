package com.expensetracker.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.expensetracker.ui.theme.AppDimens

/** SectionHeader with the 16 dp screen gutter applied by the section itself. */
@Composable
fun AppSection(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    SectionHeader(
        title = title,
        supporting = supporting,
        trailing = trailing,
        modifier = modifier.padding(horizontal = AppDimens.gutter),
    )
}
