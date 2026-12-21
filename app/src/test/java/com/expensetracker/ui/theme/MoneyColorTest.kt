package com.expensetracker.ui.theme

import com.expensetracker.domain.model.Direction
import org.junit.Assert.assertEquals
import org.junit.Test

/** The money direction mapping is pure, so it is covered without Compose. */
class MoneyColorTest {

    @Test
    fun expenseIsDebit() {
        assertEquals(MoneyTone.EXPENSE, moneyTone(Direction.DEBIT))
    }

    @Test
    fun incomeIsCredit() {
        assertEquals(MoneyTone.INCOME, moneyTone(Direction.CREDIT))
    }

    @Test
    fun unknownDirectionIsNeutral() {
        assertEquals(MoneyTone.NEUTRAL, moneyTone(Direction.UNKNOWN))
    }
}
