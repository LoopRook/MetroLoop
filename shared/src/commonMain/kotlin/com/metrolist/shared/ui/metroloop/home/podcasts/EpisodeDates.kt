/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: YouTube Music gives an episode's date only as text. This reads the English forms it writes; anything else is
 * left unknown, so the episode goes last with no day instead of showing a wrong one.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.milliseconds

/** "3 days ago" and "4d ago": minutes and hours use the phone's time, a week is seven days, a month 30, a year 365. */
private val AGO_SHORT = Regex("^(\\d+)\\s*([mhdwy])\\s+ago$", RegexOption.IGNORE_CASE)

private val AGO_WORDS = Regex("^(\\d+)\\s+(minute|hour|day|week|month|year)s?\\s+ago$", RegexOption.IGNORE_CASE)

/** A relative count this large is not a real YouTube text; it only keeps the date arithmetic in range. */
private const val MAX_AGO_COUNT = 1_000_000L

/** "Jul 4" or "July 4, 2025". Without a year, the latest one that is not in the future is used. */
private val MONTH_DAY = Regex("^([A-Za-z]+)\\.?\\s+(\\d{1,2})(?:,\\s*(\\d{4}))?$")

/** "4/7/2025" as YouTube writes it in English: month first, then day. Also accepts dashes and two-digit years. */
private val NUMERIC_DATE = Regex("^(\\d{1,2})[/-](\\d{1,2})[/-](\\d{2,4})$")

/**
 * The day [text] names, or null when it is not one of the English forms above. Callers pass today, so a relative
 * text has a real day and a month without a year is not in the future. [time] is the phone's local time when it is
 * known: it lets "20 hours ago" land on yesterday near midnight. Without it, sub-day counts use [today].
 */
fun episodeDay(
    text: String?,
    today: LocalDate,
    time: LocalDateTime? = null,
): LocalDate? {
    val raw = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    when (raw.lowercase()) {
        "today", "just now" -> return today
        "yesterday" -> return today.minus(1, DateTimeUnit.DAY)
    }
    AGO_SHORT.matchEntire(raw)?.let { match ->
        val count = match.groupValues[1].toIntOrNull() ?: return null
        return ago(count, match.groupValues[2], today, time)
    }
    AGO_WORDS.matchEntire(raw)?.let { match ->
        val count = match.groupValues[1].toIntOrNull() ?: return null
        return ago(count, match.groupValues[2], today, time)
    }
    MONTH_DAY.matchEntire(raw)?.let { match ->
        val month = monthNumber(match.groupValues[1]) ?: return null
        val day = match.groupValues[2].toIntOrNull() ?: return null
        val explicitYear = match.groupValues[3].toIntOrNull()
        val year = explicitYear ?: latestYear(month, day, today)
        return dateOf(year, month, day)
    }
    NUMERIC_DATE.matchEntire(raw)?.let { match ->
        val month = match.groupValues[1].toIntOrNull() ?: return null
        val day = match.groupValues[2].toIntOrNull() ?: return null
        val year =
            when (val twoOrFour = match.groupValues[3].toIntOrNull() ?: return null) {
                in 100..9999 -> twoOrFour
                in 0..68 -> twoOrFour + 2000
                else -> twoOrFour + 1900
            }
        return dateOf(year, month, day)
    }
    return null
}

private fun ago(
    count: Int,
    unit: String,
    today: LocalDate,
    time: LocalDateTime?,
): LocalDate? =
    when (unit.lowercase()) {
        "m", "minute", "minutes" -> minutesBefore(count, today, time)
        "h", "hour", "hours" -> hoursBefore(count, today, time)
        "d", "day", "days" -> daysBefore(today, count.toLong())
        "w", "week", "weeks" -> daysBefore(today, count.toLong() * 7L)
        "month", "months" -> daysBefore(today, count.toLong() * 30L)
        "y", "year", "years" -> daysBefore(today, count.toLong() * 365L)
        else -> null
    }

/** Minutes and hours are wall-clock time: with [time], "20 hours ago" can be yesterday in the phone's time zone. */
private fun minutesBefore(
    count: Int,
    today: LocalDate,
    time: LocalDateTime?,
): LocalDate = time?.let { wallClockMinus(it, count.toLong() * 60_000L) }?.date ?: today

private fun hoursBefore(
    count: Int,
    today: LocalDate,
    time: LocalDateTime?,
): LocalDate = time?.let { wallClockMinus(it, count.toLong() * 3_600_000L) }?.date ?: today

private fun wallClockMinus(
    time: LocalDateTime,
    millis: Long,
): LocalDateTime =
    time
        .toInstant(TimeZone.UTC)
        .minus(millis.milliseconds)
        .toLocalDateTime(TimeZone.UTC)

private fun daysBefore(
    today: LocalDate,
    days: Long,
): LocalDate = today.minus(days.coerceIn(0L, MAX_AGO_COUNT).toInt(), DateTimeUnit.DAY)

private fun latestYear(
    month: Int,
    day: Int,
    today: LocalDate,
): Int {
    val thisYear = dateOf(today.year, month, day)
    return if (thisYear == null || thisYear > today) today.year - 1 else today.year
}

private fun dateOf(
    year: Int,
    month: Int,
    day: Int,
): LocalDate? = runCatching { LocalDate(year, month, day) }.getOrNull()

private fun monthNumber(name: String): Int? =
    when (name.lowercase().removeSuffix(".")) {
        "jan", "january" -> 1
        "feb", "february" -> 2
        "mar", "march" -> 3
        "apr", "april" -> 4
        "may" -> 5
        "jun", "june" -> 6
        "jul", "july" -> 7
        "aug", "august" -> 8
        "sep", "sept", "september" -> 9
        "oct", "october" -> 10
        "nov", "november" -> 11
        "dec", "december" -> 12
        else -> null
    }
