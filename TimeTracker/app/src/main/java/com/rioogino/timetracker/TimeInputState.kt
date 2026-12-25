package com.rioogino.timetracker

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rioogino.timetracker.model.TimeEntryObservable
import com.rioogino.timetracker.model.toWholeSeconds
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class TimeField { START, END, DURATION }

/// Fills in what was left out, so that "930" is "0930". The result may still be incomplete, but is never
/// an impossible time. Null if there is no such time
fun completeTimeDigits(digits: String, is24Hour: Boolean): String? {
    val hours = if (is24Hour) 0..23 else 1..12
    var time = digits
    if (time.isNotEmpty() && time[0] - '0' > hours.last / 10) time = "0$time"
    if (time.length >= 2 && time.take(2).toInt() !in hours) time = "0$time"

    val isPossible = time.length <= 4 && (time.length < 2 || time.take(2).toInt() in hours) && time.getOrElse(2) { '0' } <= '5'
    return time.takeIf { isPossible }
}

/// The times of an entry, and the digits being typed to change one of them.
///
/// The duration follows from the start and end. Changing it moves the end, or the start if the entry is running
class TimeInputState(
    private val entry: TimeEntryObservable,
    private val zoneId: ZoneId,
    val is24Hour: Boolean,
    private val now: () -> Instant = Instant::now
) {
    var field by mutableStateOf(if (entry.isOngoing) TimeField.START else TimeField.END)
        private set

    private var digits by mutableStateOf("")

    /// The digits typed for a time, with any leading zero. Empty if nothing is being typed
    val typedTime: String get() = if (this.field == TimeField.DURATION) "" else completeTimeDigits(digits, is24Hour).orEmpty()

    /// If more has to be typed before it's a time
    val isIncomplete: Boolean get() = typedTime.length == 1
    val isTyping: Boolean get() = typedTime.length in 1..3

    // The times from before typing
    private var oldStart = entry.startTime
    private var oldEnd = entry.endTime
    private var isPm = false

    val duration: Duration get() = Duration.between(entry.startTime, entry.endTime ?: now()).coerceAtLeast(Duration.ZERO)

    /// The value of the selected field. While running, the end is now
    private val time: Instant get() = if (this.field == TimeField.START) entry.startTime else entry.endTime ?: now().toWholeSeconds()

    fun select(field: TimeField) {
        this.field = field
        digits = ""
    }

    fun selectNext() = select(TimeField.entries[(field.ordinal + 1) % TimeField.entries.size])

    fun type(digit: Int) {
        if (digits.isEmpty()) {
            oldStart = entry.startTime
            oldEnd = entry.endTime
            isPm = time.atZone(zoneId).hour >= 12
        }
        if (field == TimeField.DURATION) {
            digits = (if (digits.length == 4) "$digit" else "$digits$digit").toInt().toString()
        } else {
            // After a whole time, start again
            val next = if (typedTime.length == 4) "$digit" else "$digits$digit"
            if (completeTimeDigits(next, is24Hour) == null) return
            digits = next
        }
        applyDigits()
    }

    fun erase() {
        if (digits.isEmpty()) return
        digits = digits.dropLast(1)
        applyDigits()
    }

    private fun applyDigits() {
        entry.startTime = oldStart
        entry.endTime = oldEnd
        if (field == TimeField.DURATION) {
            val number = digits.toLongOrNull() ?: return
            val typed = Duration.ofMinutes(number / 100 * 60 + number % 100)
            // Keep the seconds if it's the same
            if (typed.toMinutes() != duration.toMinutes()) changeDuration(typed)
        } else {
            val time = typedTime
            if (time.length < 2) return
            val hour = time.take(2).toInt()
            changeTime(
                LocalTime.of(
                    if (is24Hour) hour else hour % 12 + (if (isPm) 12 else 0),
                    time.drop(2).padEnd(2, '0').toInt()
                )
            )
        }
    }

    private fun changeTime(newTime: LocalTime) {
        val old = time.atZone(zoneId)
        if (newTime == old.toLocalTime().truncatedTo(ChronoUnit.MINUTES) && !(field == TimeField.END && entry.isOngoing)) return
        if (field == TimeField.START) {
            entry.startTime = resolveStartTime(old.toLocalDate(), newTime, now(), zoneId)
        } else {
            entry.endTime = resolveEndTime(old.toLocalDate(), newTime, entry.startTime, now(), zoneId)
        }
    }

    fun changeDuration(duration: Duration) {
        if (entry.isOngoing) entry.startTime = now().toWholeSeconds().minus(duration)
        else entry.endTime = entry.startTime.plus(duration)
    }

    fun setDuration(duration: Duration) {
        digits = ""
        changeDuration(duration)
    }

    /// Set the start or end. An entry without an end is running
    fun setTime(time: Instant?) {
        digits = ""
        if (field == TimeField.START) entry.startTime = time ?: return
        else entry.endTime = time
    }

    fun canAdd(minutes: Long): Boolean = when (field) {
        TimeField.START -> true
        TimeField.END -> !entry.isOngoing || minutes < 0
        TimeField.DURATION -> !duration.plusMinutes(minutes).isNegative
    }

    fun add(minutes: Long) {
        digits = ""
        when {
            field != TimeField.DURATION -> setTime(time.plusSeconds(minutes * 60))
            entry.isOngoing -> entry.startTime = entry.startTime.minusSeconds(minutes * 60)
            else -> entry.endTime = entry.endTime?.plusSeconds(minutes * 60)
        }
    }

    /// For the 12-hour clock
    fun switchAmPm() {
        if (digits.isNotEmpty() && typedTime.length < 4) {
            isPm = !isPm
            applyDigits()
        } else {
            digits = ""
            changeTime(time.atZone(zoneId).toLocalTime().truncatedTo(ChronoUnit.MINUTES).plusHours(12))
        }
    }

    val date: LocalDate get() = time.atZone(zoneId).toLocalDate()

    /// Moving the start to another day also moves the end, as it's usually the whole entry that is on the wrong day
    fun changeDate(date: LocalDate) {
        digits = ""
        val days = ChronoUnit.DAYS.between(this.date, date)
        fun move(time: Instant) = time.atZone(zoneId).plusDays(days).toInstant()

        if (field == TimeField.START) entry.startTime = move(entry.startTime)
        entry.endTime = entry.endTime?.let(::move)
    }
}
