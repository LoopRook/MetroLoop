/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: YouTube Music gives an episode's date only as text. This reads the English forms it writes; anything else is
 * left unknown, so the episode goes last with no day instead of showing a wrong one.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** "3 days ago" and "4d ago": hours and minutes are today, a week is seven days, a year 365. */
private val AGO_SHORT = Regex("^(\\d+)\\s*([mhdwy])\\s+ago$", RegexOption.IGNORE_CASE)

private val AGO_WORDS = Regex("^(\\d+)\\s+(minute|hour|day|week|year)s?\\s+ago$", RegexOption.IGNORE_CASE)

/** "Jul 4" or "July 4, 2025". Without a year, the latest one that is not in the future is used. */
private val MONTH_DAY = Regex("^([A-Za-z]+)\\.?\\s+(\\d{1,2})(?:,\\s*(\\d{4}))?$")

/** "4/7/2025" as YouTube writes it in English: month first, then day. Also accepts dashes and two-digit years. */
private val NUMERIC_DATE = Regex("^(\\d{1,2})[/-](\\d{1,2})[/-](\\d{2,4})$")

/**
 * The day [text] names, or null when it is not one of the English forms above. Callers pass today, so a relative
 * text has a real day and a month without a year is not in the future.
 */
fun episodeDay(
    text: String?,
    today: LocalDate,
): LocalDate? {
    val raw = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    when (raw.lowercase()) {
        "today", "just now" -> return today
        "yesterday" -> return today.minus(1, DateTimeUnit.DAY)
    }
    AGO_SHORT.matchEntire(raw)?.let { match ->
        val count = match.groupValues[1].toIntOrNull() ?: return null
        return ago(count, match.groupValues[2], today)
    }
    AGO_WORDS.matchEntire(raw)?.let { match ->
        val count = match.groupValues[1].toIntOrNull() ?: return null
        return ago(count, match.groupValues[2], today)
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
): LocalDate =
    when (unit.lowercase().first()) {
        'm', 'h' -> today
        'd' -> today.minus(count, DateTimeUnit.DAY)
        'w' -> today.minus(count * 7, DateTimeUnit.DAY)
        'y' -> today.minus(count * 365, DateTimeUnit.DAY)
        else -> today
    }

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
