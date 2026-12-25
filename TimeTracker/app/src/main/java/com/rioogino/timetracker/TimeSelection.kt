package com.rioogino.timetracker

import android.content.Context
import android.text.format.DateFormat
import androidx.annotation.StringRes
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/// Formats times using the 12 or 24-hour clock, as chosen in the system settings
fun systemTimeFormatter(context: Context, zoneId: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern((DateFormat.getTimeFormat(context) as SimpleDateFormat).toPattern()).withZone(zoneId)

fun systemDateFormatter(context: Context, zoneId: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern((DateFormat.getDateFormat(context) as SimpleDateFormat).toPattern()).withZone(zoneId)

/// The date picker represents a date as midnight in UTC, whatever the time zone is
fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun dateFromPickerMillis(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/// The start time when picking only a time of day. Shortly after midnight, 23:50 means yesterday
fun resolveStartTime(date: LocalDate, time: LocalTime, now: Instant, zoneId: ZoneId): Instant {
    val start = date.atTime(time).atZone(zoneId).toInstant()
    return if (start > now) date.minusDays(1).atTime(time).atZone(zoneId).toInstant() else start
}

/// The end time when picking only a time of day. Uses the day before or after `date` if only that is
/// after the start and not in the future, for entries that continue past midnight
fun resolveEndTime(date: LocalDate, time: LocalTime, start: Instant?, now: Instant, zoneId: ZoneId): Instant {
    fun onDay(offset: Long) = date.plusDays(offset).atTime(time).atZone(zoneId).toInstant()

    return listOf(0L, -1L, 1L).map(::onDay).firstOrNull { (start == null || it > start) && it <= now }
        ?: onDay(0)
}

/// Why an entry with these times can't be saved, or null if it can
@StringRes
fun timeError(start: Instant?, end: Instant?, now: Instant): Int? = when {
    start == null -> R.string.error_no_start_time
    end != null && end < start -> R.string.error_end_before_start
    // Entries can start at the current second, but `now` is only updated every second
    end == null && start > now.plusSeconds(2) -> R.string.error_start_in_future
    else -> null
}
