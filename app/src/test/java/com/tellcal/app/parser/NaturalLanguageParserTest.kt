package com.tellcal.app.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class NaturalLanguageParserTest {

    // Thursday, 11 June 2026, 10:00.
    private val now: LocalDateTime = LocalDateTime.of(2026, 6, 11, 10, 0)

    private fun parse(input: String): ParsedEvent =
        NaturalLanguageParser.parse(input, now)
            ?: throw AssertionError("expected a parse result for: $input")

    @Test
    fun tomorrowWithPmTime() {
        val e = parse("Lunch with Sam tomorrow at 1pm")
        assertEquals("Lunch with Sam", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 12, 13, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 6, 12, 14, 0), e.end)
        assertFalse(e.allDay)
    }

    @Test
    fun nextWeekdayWithDuration() {
        val e = parse("Dentist next friday at 3:30pm for 45 minutes")
        assertEquals("Dentist", e.title)
        // Plain "friday" would be Jun 12; "next friday" is one week later.
        assertEquals(LocalDateTime.of(2026, 6, 19, 15, 30), e.start)
        assertEquals(LocalDateTime.of(2026, 6, 19, 16, 15), e.end)
    }

    @Test
    fun plainWeekdayMeansSoonest() {
        val e = parse("Team standup monday 9am")
        assertEquals("Team standup", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 15, 9, 0), e.start)
    }

    @Test
    fun timeRange() {
        val e = parse("Yoga from 6pm to 7:30pm")
        assertEquals("Yoga", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 11, 18, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 6, 11, 19, 30), e.end)
    }

    @Test
    fun rangeWithBareHours() {
        val e = parse("Workshop from 9 to 11")
        assertEquals("Workshop", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 11, 9, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 6, 11, 11, 0), e.end)
    }

    @Test
    fun monthNameDate() {
        val e = parse("Flight to Paris on June 15 at 7am")
        assertEquals("Flight to Paris", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 15, 7, 0), e.start)
    }

    @Test
    fun dayOfMonthWordOrder() {
        val e = parse("Party on the 4th of July")
        assertEquals("Party", e.title)
        assertTrue(e.allDay)
        assertEquals(LocalDateTime.of(2026, 7, 4, 0, 0), e.start)
    }

    @Test
    fun isoDateWith24hTime() {
        val e = parse("Project review 2026-07-04 14:00")
        assertEquals("Project review", e.title)
        assertEquals(LocalDateTime.of(2026, 7, 4, 14, 0), e.start)
    }

    @Test
    fun slashDateRollsToNextYearWhenPast() {
        val e = parse("Conference all day on 3/15")
        assertEquals("Conference", e.title)
        assertTrue(e.allDay)
        assertEquals(LocalDateTime.of(2027, 3, 15, 0, 0), e.start)
    }

    @Test
    fun tonightDefaultsToEightPm() {
        val e = parse("Call mom tonight")
        assertEquals("Call mom", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 11, 20, 0), e.start)
        assertFalse(e.allDay)
    }

    @Test
    fun timeOnlyLaterTodayStaysToday() {
        val e = parse("9pm movie")
        assertEquals("Movie", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 11, 21, 0), e.start)
    }

    @Test
    fun timeOnlyAlreadyPassedMovesToTomorrow() {
        // 8am has already passed at the reference time of 10:00.
        val e = parse("Coffee at 8")
        assertEquals("Coffee", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 12, 8, 0), e.start)
    }

    @Test
    fun bareSmallHourReadAsPm() {
        val e = parse("Pick up kids from school at 3")
        assertEquals("Pick up kids from school", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 11, 15, 0), e.start)
    }

    @Test
    fun relativeDays() {
        val e = parse("Standup in 3 days at 10am")
        assertEquals("Standup", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 14, 10, 0), e.start)
    }

    @Test
    fun nextWeekAllDay() {
        val e = parse("Sprint planning next week")
        assertEquals("Sprint planning", e.title)
        assertTrue(e.allDay)
        assertEquals(LocalDateTime.of(2026, 6, 18, 0, 0), e.start)
    }

    @Test
    fun durationInHours() {
        val e = parse("Hike on saturday at noon for 2 hours")
        assertEquals("Hike", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 13, 12, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 6, 13, 14, 0), e.end)
    }

    @Test
    fun dayPartGivesDefaultTime() {
        val e = parse("Run tomorrow morning")
        assertEquals("Run", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 12, 9, 0), e.start)
    }

    @Test
    fun titleOnlyBecomesAllDayToday() {
        val e = parse("Groceries")
        assertEquals("Groceries", e.title)
        assertTrue(e.allDay)
        assertEquals(LocalDateTime.of(2026, 6, 11, 0, 0), e.start)
    }

    @Test
    fun defaultDurationIsOneHour() {
        val e = parse("Sync at 4pm")
        assertEquals(LocalDateTime.of(2026, 6, 11, 16, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 6, 11, 17, 0), e.end)
    }

    @Test
    fun multiDayMonthRange() {
        val e = parse("Offsite june 15-17")
        assertEquals("Offsite", e.title)
        assertTrue(e.allDay)
        assertEquals(LocalDateTime.of(2026, 6, 15, 0, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 6, 17, 23, 59), e.end)
    }

    @Test
    fun multiDayRangeAcrossMonths() {
        val e = parse("Vacation from june 29 to july 3")
        assertEquals("Vacation", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 29, 0, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 7, 3, 23, 59), e.end)
    }

    @Test
    fun multiDayRangeAcrossYears() {
        val e = parse("Ski trip dec 30 to jan 2")
        assertEquals("Ski trip", e.title)
        assertEquals(LocalDateTime.of(2026, 12, 30, 0, 0), e.start)
        assertEquals(LocalDateTime.of(2027, 1, 2, 23, 59), e.end)
    }

    @Test
    fun multiDayWeekdayRange() {
        // From Thursday Jun 11: soonest Monday is Jun 15, Wednesday after it Jun 17.
        val e = parse("Team retreat monday to wednesday at the lake")
        assertEquals("Team retreat at the lake", e.title)
        assertEquals(LocalDateTime.of(2026, 6, 15, 0, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 6, 17, 23, 59), e.end)
    }

    @Test
    fun timeRangeStillWinsWithoutMonthName() {
        // No month name: "6pm to 7:30pm" stays a same-day time range.
        val e = parse("Yoga 6pm to 7:30pm")
        assertFalse(e.allDay)
        assertEquals(LocalDateTime.of(2026, 6, 11, 18, 0), e.start)
    }

    @Test
    fun blankInputReturnsNull() {
        assertNull(NaturalLanguageParser.parse("   ", now))
        assertNull(NaturalLanguageParser.parse("", now))
    }

    @Test
    fun emptyTitleFallsBack() {
        val e = parse("tomorrow at 5pm")
        assertEquals("Untitled event", e.title)
        assertNotNull(e)
    }
}
