package dev.searchlight.lookout.search

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Turns "today", "tomorrow", "fri", "next monday", "dec 25", "25/12", "2026-12-25" into a date. */
object DateParse {
    private val days = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY,
    )
    private val months = Month.entries.flatMap { m ->
        val full = m.name.lowercase()
        listOf(full to m, full.take(3) to m) + (if (m == Month.SEPTEMBER) listOf("sept" to m) else emptyList())
    }.toMap()

    private val iso = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$")
    private val slash = Regex("^(\\d{1,2})[/.](\\d{1,2})(?:[/.](\\d{2,4}))?$")
    private val monthDay = Regex("^([a-z]+)\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:\\s+(\\d{4}))?$")
    private val dayMonth = Regex("^(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?([a-z]+)(?:\\s+(\\d{4}))?$")

    fun parse(raw: String, today: LocalDate = LocalDate.now()): LocalDate? {
        val q = raw.trim().lowercase().replace(Regex("^(on|events|agenda|calendar)\\s+"), "").replace(",", "")
        when (q) {
            "today", "tonight", "now" -> return today
            "tomorrow", "tmrw", "tmr", "tomorow" -> return today.plusDays(1)
            "yesterday" -> return today.minusDays(1)
        }
        val next = q.startsWith("next ")
        val dayWord = q.removePrefix("next ").removePrefix("this ")
        days[dayWord]?.let { d ->
            val base = if (today.dayOfWeek == d && !next) today else today.with(TemporalAdjusters.next(d))
            return if (next && base.minusDays(7).isAfter(today)) base.minusDays(7) else base
        }
        iso.find(q)?.let { m ->
            return runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
        }
        slash.find(q)?.let { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            val us = Locale.getDefault().country in setOf("US", "PH", "CA", "FM")
            val (month, day) = if (us) a to b else b to a
            return build(month, day, m.groupValues[3], today)
        }
        monthDay.find(q)?.let { m ->
            val mon = months[m.groupValues[1]] ?: return@let
            return build(mon.value, m.groupValues[2].toInt(), m.groupValues[3], today)
        }
        dayMonth.find(q)?.let { m ->
            val mon = months[m.groupValues[2]] ?: return@let
            return build(mon.value, m.groupValues[1].toInt(), m.groupValues[3], today)
        }
        return null
    }

    private fun build(month: Int, day: Int, year: String, today: LocalDate): LocalDate? = runCatching {
        if (year.isNotEmpty()) {
            val y = year.toInt().let { if (it < 100) 2000 + it else it }
            LocalDate.of(y, month, day)
        } else {
            val d = LocalDate.of(today.year, month, day)
            // A date more than a month in the past most likely means next year.
            if (d.isBefore(today.minusDays(31))) d.plusYears(1) else d
        }
    }.getOrNull()
}
