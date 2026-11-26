package com.expensetracker.domain.parse

import com.expensetracker.domain.model.TimePrecision
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

data class ParsedDateTime(
    val occurredAt: Instant,
    val occurredOn: LocalDate,
    val occurredTime: LocalTime,
    val timePrecision: TimePrecision,
)

/**
 * Extracts the bank-local date/time and applies the locked fallback rules:
 *
 * - date + time -> EXACT
 * - date only -> date from SMS, time-of-day from [receivedAt] -> RECEIVED_TIME
 * - no usable date -> [receivedAt] entirely -> RECEIVED_TIMESTAMP
 */
object DateTimeExtractor {

    /** `dd/MM/yy` or `dd/MM/yyyy`. Groups are day, month, year. */
    val SLASH_DATE: Regex = Regex("""\b(\d{1,2})/(\d{1,2})/(\d{2,4})\b""")

    /** `dd-MM-yyyy` or `dd-MM-yy`. Groups are day, month, year. */
    val DASH_DATE: Regex = Regex("""\b(\d{1,2})-(\d{1,2})-(\d{2,4})\b""")

    /** `yyyy-MM-dd`, common in generic bank notifications. Groups are year, month, day. */
    val ISO_DATE: Regex = Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""")

    private val TIME: Regex = Regex("""\b(\d{1,2}):(\d{2})\b""")

    fun extract(
        body: String,
        datePattern: Regex,
        zone: ZoneId,
        receivedAt: Instant,
    ): ParsedDateTime {
        val receivedLocal = receivedAt.atZone(zone)
        val receivedDate = receivedLocal.toLocalDate()
        val receivedTime = receivedLocal.toLocalTime().truncatedTo(ChronoUnit.SECONDS)

        val dateMatch = datePattern.find(body)
        val date = dateMatch?.let { match ->
            resolveDate(
                day = match.groupValues[1].toInt(),
                month = match.groupValues[2].toInt(),
                year = match.groupValues[3].toInt(),
                receivedDate = receivedDate,
            )
        }

        if (date == null) {
            return ParsedDateTime(
                occurredAt = receivedAt,
                occurredOn = receivedDate,
                occurredTime = receivedTime,
                timePrecision = TimePrecision.RECEIVED_TIMESTAMP,
            )
        }

        val time = TIME.find(body)?.let { match ->
            val hour = match.groupValues[1].toInt()
            val minute = match.groupValues[2].toInt()
            runCatching { LocalTime.of(hour, minute) }.getOrNull()
        }

        val effectiveTime = time ?: receivedTime
        return ParsedDateTime(
            occurredAt = ZonedDateTime.of(date, effectiveTime, zone).toInstant(),
            occurredOn = date,
            occurredTime = effectiveTime,
            timePrecision = if (time != null) TimePrecision.EXACT else TimePrecision.RECEIVED_TIME,
        )
    }

    /**
     * Sender/bank-agnostic date extraction: `dd/MM`, `dd-MM`, then ISO
     * `yyyy-MM-dd`. Falls back to the received timestamp only when none of the
     * forms is usable, matching [extract]'s rules.
     */
    fun extractGeneric(
        body: String,
        zone: ZoneId,
        receivedAt: Instant,
    ): ParsedDateTime {
        val slash = extract(body, SLASH_DATE, zone, receivedAt)
        if (slash.timePrecision != TimePrecision.RECEIVED_TIMESTAMP) return slash

        val dash = extract(body, DASH_DATE, zone, receivedAt)
        if (dash.timePrecision != TimePrecision.RECEIVED_TIMESTAMP) return dash

        val iso = ISO_DATE.find(body) ?: return dash
        val receivedLocal = receivedAt.atZone(zone)
        val date = resolveDate(
            day = iso.groupValues[3].toInt(),
            month = iso.groupValues[2].toInt(),
            year = iso.groupValues[1].toInt(),
            receivedDate = receivedLocal.toLocalDate(),
        ) ?: return dash
        val receivedTime = receivedLocal.toLocalTime().truncatedTo(ChronoUnit.SECONDS)
        val time = TIME.find(body)?.let { match ->
            runCatching {
                LocalTime.of(match.groupValues[1].toInt(), match.groupValues[2].toInt())
            }.getOrNull()
        }
        val effectiveTime = time ?: receivedTime
        return ParsedDateTime(
            occurredAt = ZonedDateTime.of(date, effectiveTime, zone).toInstant(),
            occurredOn = date,
            occurredTime = effectiveTime,
            timePrecision = if (time != null) TimePrecision.EXACT else TimePrecision.RECEIVED_TIME,
        )
    }

    /**
     * Two-digit years are interpreted as 20yy. If that lands more than one day
     * in the future, the year rolls back by 100 (19yy). A four-digit future
     * date rolls back one year. Invalid calendar dates are unusable and fall
     * back to the received timestamp.
     */
    fun resolveDate(
        day: Int,
        month: Int,
        year: Int,
        receivedDate: LocalDate,
    ): LocalDate? {
        if (year >= 100) {
            val candidate = safeDate(year, month, day) ?: return null
            return if (candidate.isAfter(receivedDate.plusDays(1))) {
                safeDate(year - 1, month, day) ?: candidate
            } else {
                candidate
            }
        }

        var candidate = safeDate(2000 + year, month, day) ?: return null
        if (candidate.isAfter(receivedDate.plusDays(1))) {
            candidate = safeDate(1900 + year, month, day) ?: return null
        }
        return candidate
    }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate? =
        runCatching { LocalDate.of(year, month, day) }.getOrNull()
}
