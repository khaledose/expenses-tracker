package com.expensetracker.ui.components

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import com.expensetracker.R

/**
 * Shared 48 dp back affordance for subpages. The icon has a stable tag and an
 * explicit description so TalkBack announces it, while the caller wires the
 * same action to the system Back gesture.
 */
@Composable
fun AppBackButton(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onBack,
        modifier = modifier.testTag("screen_back"),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_arrow_back),
            contentDescription = "Back",
        )
    }
}
