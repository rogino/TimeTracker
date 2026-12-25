package com.rioogino.timetracker

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class TimeSelectionTest {
    private val zone = ZoneId.of("Pacific/Auckland")
    private val today = LocalDate.of(2026, 12, 26)
    private val yesterday = today.minusDays(1)

    private fun at(date: LocalDate, time: String): Instant =
        LocalDateTime.of(date, LocalTime.parse(time)).atZone(zone).toInstant()

    private fun endAt(time: String, date: LocalDate, start: Instant, now: Instant) =
        resolveEndTime(date, LocalTime.parse(time), start, now, zone)

    @Test
    fun pickerKeepsTheDateInAnyTimeZone() {
        assertEquals(today, dateFromPickerMillis(today.toPickerMillis()))
        assertEquals(Instant.parse("2026-12-26T00:00:00Z").toEpochMilli(), today.toPickerMillis())
    }

    @Test
    fun startAfterNowIsYesterday() {
        val now = at(today, "00:10")
        assertEquals(at(yesterday, "23:50"), resolveStartTime(today, LocalTime.of(23, 50), now, zone))
        assertEquals(at(today, "00:05"), resolveStartTime(today, LocalTime.of(0, 5), now, zone))
    }

    @Test
    fun endPastMidnightIsTheNextDay() {
        val start = at(yesterday, "22:00")
        val now = at(today, "10:00")
        assertEquals(at(today, "01:00"), endAt("01:00", yesterday, start, now))
        assertEquals(at(yesterday, "23:30"), endAt("23:30", today, start, now))
        assertEquals(at(today, "09:30"), endAt("09:30", today, start, now))
    }

    @Test
    fun impossibleEndIsNotMovedToAnotherDay() {
        val now = at(today, "10:00")
        assertEquals(at(today, "08:00"), endAt("08:00", today, at(today, "09:00"), now))
        assertEquals(at(today, "11:00"), endAt("11:00", today, at(today, "09:00"), now))
    }

    @Test
    fun mistakesDoNotBecomeEntriesOfAboutADay() {
        // 9:30 PM instead of AM
        assertEquals(at(today, "21:30"), resolveStartTime(today, LocalTime.of(21, 30), at(today, "10:30"), zone))
        // Changing the end of an earlier entry to before its start
        assertEquals(at(yesterday, "11:00"), endAt("11:00", yesterday, at(yesterday, "14:00"), at(today, "15:00")))
    }

    @Test
    fun reasonsATimeCantBeSaved() {
        val now = at(today, "10:00")
        assertEquals(null, timeError(now, null, now.minusMillis(900)))
        assertEquals(null, timeError(at(today, "09:00"), now, now))
        assertEquals(R.string.error_start_in_future, timeError(at(today, "10:05"), null, now))
        assertEquals(R.string.error_end_before_start, timeError(at(today, "09:00"), at(today, "08:00"), now))
    }
}
