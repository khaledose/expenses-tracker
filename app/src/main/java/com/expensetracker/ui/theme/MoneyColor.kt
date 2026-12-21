package com.expensetracker.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.expensetracker.domain.model.Direction

/**
 * Direction of a money row, independent of its sync/parse status. Keeping the
 * tone separate from the colour lets tests assert the mapping without a
 * composition and keeps the status colour (Blocked, Pending) free to differ.
 */
enum class MoneyTone {
    EXPENSE,
    INCOME,
    NEUTRAL,
}

/** Pure mapping so a plain unit test covers every direction. */
fun moneyTone(direction: Direction): MoneyTone = when (direction) {
    Direction.DEBIT -> MoneyTone.EXPENSE
    Direction.CREDIT -> MoneyTone.INCOME
    Direction.UNKNOWN -> MoneyTone.NEUTRAL
}

/**
 * Money direction colours: red for spend, ink-green for income. These reuse the
 * Material roles on purpose (no second palette); the status word still carries
 * any parse/sync state, so colour is never the only signal.
 */
@Composable
fun moneyColor(tone: MoneyTone): Color = when (tone) {
    MoneyTone.EXPENSE -> MaterialTheme.colorScheme.error
    MoneyTone.INCOME -> MaterialTheme.colorScheme.primary
    MoneyTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun moneyColor(direction: Direction): Color = moneyColor(moneyTone(direction))
