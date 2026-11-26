package com.expensetracker.notifications

import com.expensetracker.domain.parse.CurrencyCodes
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Display formatting for notification text. Amounts stay in minor units all the
 * way to this formatter; it only converts for presentation and never feeds a
 * value back into money logic.
 */
object NotificationText {

    private val DATE_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

    fun formatMoney(amountMinor: Long, currency: String): String {
        val exponent = CurrencyCodes.exponent(currency)
        val value = BigDecimal.valueOf(amountMinor)
            .movePointLeft(exponent)
            .setScale(exponent)
        val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = exponent
            maximumFractionDigits = exponent
        }
        return "$currency ${formatter.format(value)}"
    }

    fun formatDate(date: LocalDate): String = date.format(DATE_FORMAT)

    /** Integer percent used purely for notification copy; never for budget math. */
    fun usedPercent(spentMinor: Long, limitMinor: Long): Int {
        if (limitMinor <= 0L) return 0
        return BigDecimal.valueOf(spentMinor.coerceAtLeast(0L))
            .multiply(BigDecimal.valueOf(100))
            .divide(BigDecimal.valueOf(limitMinor), 0, RoundingMode.HALF_UP)
            .toInt()
    }
}
