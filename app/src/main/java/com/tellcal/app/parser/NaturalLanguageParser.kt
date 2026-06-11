package com.tellcal.app.parser

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

data class ParsedEvent(
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean
)

/**
 * Rule-based natural language event parser.
 *
 * Pure Kotlin on top of java.time — no network, no external services.
 * Understands inputs such as:
 *   "Lunch with Sam tomorrow at 1pm"
 *   "Dentist next friday at 3:30pm for 45 minutes"
 *   "Yoga from 6pm to 7:30pm"
 *   "Conference all day on 3/15"
 *   "Party on the 4th of July"
 *   "Offsite June 15-17"
 *   "Team retreat monday to wednesday"
 *
 * Conventions:
 *  - A bare hour 1–7 is read as PM, 8–12 as AM ("at 5" -> 17:00, "at 9" -> 09:00).
 *  - A plain weekday ("friday", "this friday") means the soonest such day,
 *    today included; "next friday" means one week after that.
 *  - A date with no time becomes an all-day event.
 *  - A time with no date means today, or tomorrow if the event already ended.
 *  - Default duration is one hour.
 */
object NaturalLanguageParser {

    fun parse(input: String, now: LocalDateTime = LocalDateTime.now()): ParsedEvent? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        val src = Source(trimmed)
        val today = now.toLocalDate()

        val allDayRequested = src.consume(ALL_DAY) != null

        // Order matters: date ranges first so "june 15 to 17" is not read as
        // a 15:00-17:00 time range, time ranges before single times so
        // "from 2pm to 4pm" is not read as one time, dates before single
        // times so "june 15" is not read as an hour.
        val dateRange = parseDateRange(src, today)
        val range = parseTimeRange(src)
        val dateResult = parseDate(src, today)
        val singleTime = if (range == null) parseSingleTime(src) else null
        val dayPart = parseDayPart(src)
        val durationMinutes = parseDuration(src)

        // A date range is a multi-day all-day event; any stray time tokens
        // were still consumed above so they don't pollute the title.
        if (dateRange != null) {
            return ParsedEvent(
                cleanTitle(src.remainder()),
                dateRange.first.atStartOfDay(),
                dateRange.second.atTime(23, 59),
                allDay = true
            )
        }

        var startTime: LocalTime? = range?.first ?: singleTime ?: dayPart ?: dateResult?.impliedTime
        if (allDayRequested) startTime = null
        val allDay = startTime == null

        val date = dateResult?.date ?: today
        val explicitDate = dateResult != null

        var start = if (allDay) date.atStartOfDay() else date.atTime(startTime)
        var end: LocalDateTime = when {
            allDay -> start.toLocalDate().atTime(23, 59)
            range != null -> {
                var e = start.toLocalDate().atTime(range.second)
                while (!e.isAfter(start)) e = e.plusHours(12)
                e
            }
            durationMinutes != null -> start.plusMinutes(durationMinutes)
            else -> start.plusHours(1)
        }

        // "at 8" typed at 10:00 means tomorrow, but an event still in
        // progress (its end hasn't passed) stays today.
        if (!explicitDate && !allDay && !end.isAfter(now)) {
            start = start.plusDays(1)
            end = end.plusDays(1)
        }

        return ParsedEvent(cleanTitle(src.remainder()), start, end, allDay)
    }

    // ----------------------------------------------------------- date ranges

    private fun parseDateRange(src: Source, today: LocalDate): Pair<LocalDate, LocalDate>? {
        var result: Pair<LocalDate, LocalDate>? = null
        src.consumeWhere(MONTH_DAY_RANGE) { m ->
            result = monthDayRange(m, today)
            result != null
        }
        result?.let { return it }

        src.consume(WEEKDAY_RANGE)?.let { m ->
            val from = WEEKDAY_BY_PREFIX.getValue(m.groupValues[1].take(3))
            val to = WEEKDAY_BY_PREFIX.getValue(m.groupValues[2].take(3))
            val start = today.with(TemporalAdjusters.nextOrSame(from))
            val end = start.with(TemporalAdjusters.nextOrSame(to))
            return start to end
        }
        return null
    }

    private fun monthDayRange(m: MatchResult, today: LocalDate): Pair<LocalDate, LocalDate>? {
        val month1 = MONTH_BY_PREFIX[m.groupValues[1].take(3)] ?: return null
        val day1 = m.groupValues[2].toIntOrNull() ?: return null
        val month2 = m.groupValues[3].ifEmpty { m.groupValues[1] }
            .take(3).let { MONTH_BY_PREFIX[it] } ?: return null
        val day2 = m.groupValues[4].toIntOrNull() ?: return null
        val year = m.groupValues[5].toIntOrNull()
        val start = monthDayDate(month1, day1, year, today) ?: return null
        var end = runCatching { LocalDate.of(start.year, month2, day2) }.getOrNull() ?: return null
        if (end.isBefore(start)) end = end.plusYears(1) // "dec 30 to jan 2"
        return start to end
    }

    // ---------------------------------------------------------------- dates

    private class DateResult(val date: LocalDate, val impliedTime: LocalTime? = null)

    private fun parseDate(src: Source, today: LocalDate): DateResult? {
        src.consume(DAY_AFTER_TOMORROW)?.let { return DateResult(today.plusDays(2)) }
        src.consume(TOMORROW)?.let { return DateResult(today.plusDays(1)) }
        src.consume(TONIGHT)?.let { return DateResult(today, LocalTime.of(20, 0)) }
        src.consume(TODAY)?.let { return DateResult(today) }
        src.consume(NEXT_WEEK)?.let { return DateResult(today.plusWeeks(1)) }
        src.consume(NEXT_MONTH)?.let { return DateResult(today.plusMonths(1)) }

        src.consume(IN_RELATIVE)?.let { m ->
            val n = m.groupValues[1].toLong()
            val unit = m.groupValues[2]
            return DateResult(
                when {
                    unit.startsWith("day") -> today.plusDays(n)
                    unit.startsWith("week") -> today.plusWeeks(n)
                    else -> today.plusMonths(n)
                }
            )
        }

        src.consume(WEEKDAY)?.let { m ->
            val dow = WEEKDAY_BY_PREFIX.getValue(m.groupValues[2].take(3))
            var date = today.with(TemporalAdjusters.nextOrSame(dow))
            if (m.groupValues[1] == "next") date = date.plusWeeks(1)
            return DateResult(date)
        }

        src.consume(ISO_DATE)?.let { m ->
            val (y, mo, d) = m.destructured
            runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) }
                .getOrNull()?.let { return DateResult(it) }
        }

        src.consume(MONTH_DAY)?.let { m ->
            val month = MONTH_BY_PREFIX.getValue(m.groupValues[1].take(3))
            val day = m.groupValues[2].toInt()
            val year = m.groupValues[3].toIntOrNull()
            monthDayDate(month, day, year, today)?.let { return DateResult(it) }
        }

        src.consume(DAY_MONTH)?.let { m ->
            val day = m.groupValues[1].toInt()
            val month = MONTH_BY_PREFIX.getValue(m.groupValues[2].take(3))
            val year = m.groupValues[3].toIntOrNull()
            monthDayDate(month, day, year, today)?.let { return DateResult(it) }
        }

        src.consumeWhere(SLASH_DATE) { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            (a in 1..12 && b in 1..31) || (a in 1..31 && b in 1..12)
        }?.let { m ->
            var month = m.groupValues[1].toInt()
            var day = m.groupValues[2].toInt()
            if (month > 12) {
                val t = month
                month = day
                day = t
            }
            val rawYear = m.groupValues[3].toIntOrNull()
            val year = rawYear?.let { if (it < 100) it + 2000 else it }
            monthDayDate(month, day, year, today)?.let { return DateResult(it) }
        }

        return null
    }

    /** Month/day with no year rolls to next year if the date already passed. */
    private fun monthDayDate(month: Int, day: Int, year: Int?, today: LocalDate): LocalDate? {
        return runCatching {
            if (year != null) {
                LocalDate.of(year, month, day)
            } else {
                var d = LocalDate.of(today.year, month, day)
                if (d.isBefore(today)) d = d.plusYears(1)
                d
            }
        }.getOrNull()
    }

    // ---------------------------------------------------------------- times

    private fun parseTimeRange(src: Source): Pair<LocalTime, LocalTime>? {
        val m = src.consumeWhere(TIME_RANGE) { match ->
            val hasFrom = match.groupValues[1].isNotEmpty()
            val wordSeparator = match.groupValues[5].any { it.isLetter() }
            val meridiem = match.groupValues[4].isNotEmpty() || match.groupValues[8].isNotEmpty()
            // A bare "7-9" is too ambiguous to treat as a time range.
            (hasFrom || wordSeparator || meridiem) && validHour(match.groupValues[2]) &&
                validHour(match.groupValues[6]) &&
                validMinute(match.groupValues[3]) && validMinute(match.groupValues[7])
        } ?: return null

        val start = toTime(m.groupValues[2], m.groupValues[3], m.groupValues[4]) ?: return null
        val end = toTime(m.groupValues[6], m.groupValues[7], m.groupValues[8]) ?: return null
        return start to end
    }

    private fun parseSingleTime(src: Source): LocalTime? {
        src.consume(NOON)?.let { return LocalTime.NOON }
        src.consume(MIDNIGHT)?.let { return LocalTime.MIDNIGHT }

        val m = src.consumeWhere(SINGLE_TIME) { match ->
            val hasAt = match.groupValues[1].isNotEmpty()
            val hasColon = match.groupValues[3].isNotEmpty()
            val hasMeridiem = match.groupValues[4].isNotEmpty()
            // A bare number is only a time when anchored by "at", a colon,
            // or am/pm — otherwise "room 12" would become a time.
            (hasAt || hasColon || hasMeridiem) &&
                validHour(match.groupValues[2]) && validMinute(match.groupValues[3])
        } ?: return null
        return toTime(m.groupValues[2], m.groupValues[3], m.groupValues[4])
    }

    private fun parseDayPart(src: Source): LocalTime? {
        val m = src.consume(DAY_PART) ?: return null
        return when (m.groupValues[1]) {
            "morning" -> LocalTime.of(9, 0)
            "afternoon" -> LocalTime.of(14, 0)
            "evening" -> LocalTime.of(18, 0)
            else -> LocalTime.of(20, 0) // night
        }
    }

    private fun parseDuration(src: Source): Long? {
        src.consume(FOR_HOUR_AND_HALF)?.let { return 90L }
        src.consume(FOR_HALF_HOUR)?.let { return 30L }
        src.consume(FOR_AN_HOUR)?.let { return 60L }
        src.consume(FOR_HOURS)?.let { m ->
            return (m.groupValues[1].toDouble() * 60).toLong()
        }
        src.consume(FOR_MINUTES)?.let { m ->
            return m.groupValues[1].toLong()
        }
        return null
    }

    private fun validHour(s: String) = s.toIntOrNull() in 0..23

    private fun validMinute(s: String) = s.isEmpty() || s.toIntOrNull() in 0..59

    private fun toTime(hourStr: String, minuteStr: String, meridiem: String): LocalTime? {
        var hour = hourStr.toIntOrNull() ?: return null
        val minute = if (minuteStr.isEmpty()) 0 else minuteStr.toIntOrNull() ?: return null
        if (hour > 23 || minute > 59) return null
        when {
            meridiem.startsWith("p") -> if (hour < 12) hour += 12
            meridiem.startsWith("a") -> if (hour == 12) hour = 0
            // No am/pm marker: hours 1-7 are far more often afternoon/evening.
            else -> if (hour in 1..7) hour += 12
        }
        if (hour > 23) return null
        return LocalTime.of(hour, minute)
    }

    // ---------------------------------------------------------------- title

    private val LEADING_FILLER = setOf("at", "on", "in", "from", "to", "until", "till", "for", "of")
    private val TRAILING_FILLER = LEADING_FILLER + setOf("the", "a", "an", "next", "this")

    private fun cleanTitle(raw: String): String {
        var text = raw.replace(Regex("\\s+"), " ").trim()
        text = text.trim(' ', ',', '.', ';', ':', '-', '–')

        val words = text.split(" ").toMutableList()
        while (words.isNotEmpty() && words.first().lowercase() in LEADING_FILLER) {
            words.removeAt(0)
        }
        while (words.isNotEmpty() && words.last().lowercase() in TRAILING_FILLER) {
            words.removeAt(words.size - 1)
        }

        val title = words.joinToString(" ").trim(' ', ',', '.', ';', ':', '-', '–')
        if (title.isEmpty()) return "Untitled event"
        return title.replaceFirstChar { it.uppercaseChar() }
    }

    // -------------------------------------------------------------- source

    /**
     * Tracks which character ranges of the input have been consumed by a
     * matched pattern, so the leftover text can become the event title.
     */
    private class Source(val text: String) {
        private val lower = text.lowercase()
        private val consumed = mutableListOf<IntRange>()

        fun consume(regex: Regex): MatchResult? = consumeWhere(regex) { true }

        fun consumeWhere(regex: Regex, predicate: (MatchResult) -> Boolean): MatchResult? {
            var m = regex.find(lower)
            while (m != null) {
                if (!overlaps(m.range) && predicate(m)) {
                    consumed.add(m.range)
                    return m
                }
                m = m.next()
            }
            return null
        }

        private fun overlaps(r: IntRange) =
            consumed.any { it.first <= r.last && r.first <= it.last }

        fun remainder(): String {
            val sb = StringBuilder()
            for (i in text.indices) {
                if (consumed.none { i in it }) sb.append(text[i])
            }
            return sb.toString()
        }
    }

    // ------------------------------------------------------------ patterns

    private const val MONTHS =
        "january|february|march|april|may|june|july|august|september|october|november|december|" +
            "jan|feb|mar|apr|jun|jul|aug|sept|sep|oct|nov|dec"

    private const val WEEKDAYS =
        "monday|tuesday|wednesday|thursday|friday|saturday|sunday|" +
            "mon|tues|tue|wed|thurs|thur|thu|fri|sat|sun"

    private val MONTH_BY_PREFIX = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12
    )

    private val WEEKDAY_BY_PREFIX = mapOf(
        "mon" to DayOfWeek.MONDAY, "tue" to DayOfWeek.TUESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thu" to DayOfWeek.THURSDAY, "fri" to DayOfWeek.FRIDAY, "sat" to DayOfWeek.SATURDAY,
        "sun" to DayOfWeek.SUNDAY
    )

    private val ALL_DAY = Regex("""\ball[\s-]day\b""")
    private val DAY_AFTER_TOMORROW = Regex("""\b(?:the\s+)?day\s+after\s+tomorrow\b""")
    private val TOMORROW = Regex("""\b(?:tomorrow|tmrw)\b""")
    private val TONIGHT = Regex("""\btonight\b""")
    private val TODAY = Regex("""\btoday\b""")
    private val NEXT_WEEK = Regex("""\bnext\s+week\b""")
    private val NEXT_MONTH = Regex("""\bnext\s+month\b""")
    private val IN_RELATIVE = Regex("""\bin\s+(\d+)\s+(days?|weeks?|months?)\b""")
    private val WEEKDAY = Regex("""\b(?:on\s+)?(?:(next|this)\s+)?($WEEKDAYS)\b""")
    private val ISO_DATE = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val MONTH_DAY = Regex(
        """\b(?:on\s+)?(?:the\s+)?($MONTHS)\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?\b"""
    )
    private val DAY_MONTH = Regex(
        """\b(?:on\s+)?(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?($MONTHS)\b(?:,?\s+(\d{4}))?"""
    )
    private val SLASH_DATE = Regex("""\b(?:on\s+)?(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?\b""")
    private val MONTH_DAY_RANGE = Regex(
        """\b(?:from\s+)?($MONTHS)\.?\s+(\d{1,2})(?:st|nd|rd|th)?\s*(?:to|until|till|through|thru|–|-)\s*(?:($MONTHS)\.?\s+)?(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?\b"""
    )
    private val WEEKDAY_RANGE = Regex(
        """\b(?:from\s+)?($WEEKDAYS)\s*(?:to|until|till|through|thru|–|-)\s*($WEEKDAYS)\b"""
    )

    private val TIME_RANGE = Regex(
        """\b(from\s+)?(\d{1,2})(?::(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?\s*(to|until|till|–|-)\s*(\d{1,2})(?::(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?\b"""
    )
    private val SINGLE_TIME = Regex(
        """\b(at\s+)?(\d{1,2})(?::(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?\b"""
    )
    private val NOON = Regex("""\b(?:at\s+)?(?:noon|midday)\b""")
    private val MIDNIGHT = Regex("""\b(?:at\s+)?midnight\b""")
    private val DAY_PART = Regex("""\b(?:in\s+the\s+)?(morning|afternoon|evening|night)\b""")

    private val FOR_HOUR_AND_HALF = Regex("""\bfor\s+an?\s+hour\s+and\s+a\s+half\b""")
    private val FOR_HALF_HOUR = Regex("""\bfor\s+half\s+an?\s+hour\b""")
    private val FOR_AN_HOUR = Regex("""\bfor\s+an?\s+hour\b""")
    private val FOR_HOURS = Regex("""\bfor\s+(\d+(?:\.\d+)?)\s*(?:hours?|hrs?|h)\b""")
    private val FOR_MINUTES = Regex("""\bfor\s+(\d+)\s*(?:minutes?|mins?|min)\b""")
}
