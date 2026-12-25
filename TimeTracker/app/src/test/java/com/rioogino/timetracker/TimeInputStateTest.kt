package com.rioogino.timetracker

import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TimeEntryObservable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class TimeInputStateTest {
    private val zone = ZoneId.of("Pacific/Auckland")
    private val today = LocalDate.of(2026, 12, 26)
    private fun at(time: String, date: LocalDate = today): Instant =
        LocalDateTime.of(date, LocalTime.parse(time)).atZone(zone).toInstant()

    private val now = at("15:00")
    private val entry = TimeEntryObservable(TimeEntry(startTime = at("13:05:20"), endTime = at("14:10")))
    private val input = TimeInputState(entry, zone, is24Hour = true) { now }

    private fun TimeInputState.type(digits: String) = digits.forEach { type(it - '0') }

    @Test
    fun completesDigits() {
        fun complete24(digits: String) = completeTimeDigits(digits, is24Hour = true)
        assertEquals("0930", complete24("930"))
        assertEquals("2", complete24("2"))
        assertEquals("0245", complete24("245"))
        assertEquals("2345", complete24("2345"))
        assertEquals("0000", complete24("0000"))
        assertNull(complete24("2360"))
        assertNull(complete24("9300"))

        fun complete12(digits: String) = completeTimeDigits(digits, is24Hour = false)
        assertEquals("02", complete12("2"))
        assertEquals("0130", complete12("130"))
        assertEquals("1230", complete12("1230"))
        assertNull(complete12("1330"))
    }

    @Test
    fun typesTimes() {
        input.select(TimeField.START)
        input.type("1")
        assertTrue(input.isIncomplete)
        assertEquals(at("13:05:20"), entry.startTime)
        input.type("2")
        assertFalse(input.isIncomplete)
        assertEquals(at("12:00"), entry.startTime)
        input.type("45")
        assertEquals(at("12:45"), entry.startTime)

        // The next digit starts again, and erasing them all goes back to before typing
        input.type("930")
        assertEquals(at("09:30"), entry.startTime)
        repeat(3) { input.erase() }
        assertEquals(at("13:05:20"), entry.startTime)
        input.type("1245")

        input.selectNext()
        input.type("1420")
        assertEquals(at("14:20"), entry.endTime)
        assertEquals(at("12:45"), entry.startTime)
    }

    @Test
    fun retypingATimeIgnoresTheDateOfTheFirst() {
        val entry = TimeEntryObservable(TimeEntry(startTime = at("00:40")))
        val input = TimeInputState(entry, zone, is24Hour = true) { at("00:50") }
        input.type("2330")
        assertEquals(at("23:30", today.minusDays(1)), entry.startTime)
        input.type("0010")
        assertEquals(at("00:10"), entry.startTime)
    }

    @Test
    fun ignoresDigitsThatCanNotBeATime() {
        input.type("14")
        input.type("7")
        assertEquals("14", input.typedTime)
        assertEquals(at("14:00"), entry.endTime)
    }

    @Test
    fun durationMovesTheEndOrTheStartWhileRunning() {
        input.select(TimeField.DURATION)
        input.type("130")
        assertEquals(at("14:35:20"), entry.endTime)

        input.select(TimeField.END)
        input.setTime(null)
        input.select(TimeField.DURATION)
        input.setDuration(Duration.ofMinutes(45))
        assertEquals(at("14:15"), entry.startTime)
        input.add(5)
        assertEquals(at("14:10"), entry.startTime)
        assertNull(entry.endTime)
        assertFalse(TimeInputState(entry, zone, true) { at("14:12") }.apply { select(TimeField.DURATION) }.canAdd(-5))
    }

    @Test
    fun switchesBetweenAmAndPm() {
        val input = TimeInputState(entry, zone, is24Hour = false) { now }
        input.select(TimeField.START)
        input.type("230")
        assertEquals(at("14:30"), entry.startTime)
        input.switchAmPm()
        assertEquals(at("02:30"), entry.startTime)
        input.type("1215")
        assertEquals(at("00:15"), entry.startTime)
    }

    @Test
    fun changingTheStartDateMovesTheWholeEntry() {
        val yesterday = today.minusDays(1)
        input.select(TimeField.START)
        input.changeDate(yesterday)
        assertEquals(at("13:05:20", yesterday), entry.startTime)
        assertEquals(at("14:10", yesterday), entry.endTime)

        input.select(TimeField.END)
        input.changeDate(today)
        assertEquals(at("13:05:20", yesterday), entry.startTime)
        assertEquals(at("14:10"), entry.endTime)
    }
}
