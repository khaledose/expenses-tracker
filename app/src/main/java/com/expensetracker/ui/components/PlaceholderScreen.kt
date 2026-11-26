package com.expensetracker.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/**
 * Honest stand-in for a v5 surface that is not implemented yet. It owns the
 * standard top app bar and back affordance so every destination still behaves
 * like a real Android screen, and it carries the stable tag that the shell and
 * UI tests navigate by.
 */
@Composable
fun PlaceholderScreen(
    title: String,
    explanation: String,
    testTag: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(testTag),
    ) {
        AppTopAppBar(
            title = title,
            navigationIcon = {
                if (onBack != null) {
                    AppBackButton(onBack = onBack)
                }
            },
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            EmptyState(
                title = "Not available yet",
                message = explanation,
                showIcon = false,
            )
        }
    }
}
