package com.rioogino.timetracker

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

class DurationFormatterTest {
    @Test
    fun showsTheMostSignificantComponents() {
        assertEquals("Zero", durationFormatter(Duration.ZERO))
        assertEquals("9s", durationFormatter(Duration.ofSeconds(9)))
        assertEquals("1h 05m", durationFormatter(Duration.ofMinutes(65).plusSeconds(9)))
        assertEquals("1h 05m 09s", durationFormatter(Duration.ofMinutes(65).plusSeconds(9), numComponents = 10))
    }

    @Test
    fun showsMoreThanAWeekInDays() {
        assertEquals("8d 03h", durationFormatter(Duration.ofDays(8).plusHours(3)))
        assertEquals("70d 00h", durationFormatter(Duration.ofDays(70)))
    }
}
