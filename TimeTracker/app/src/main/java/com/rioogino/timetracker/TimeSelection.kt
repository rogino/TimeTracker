package com.rioogino.timetracker

import android.content.Context
import android.text.format.DateFormat
import androidx.annotation.StringRes
import java.text.SimpleDateFormat
import java.time.Duration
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

/// The time, and "yesterday" if it was then. For times within the last day
fun recentTimeText(context: Context, time: Instant, zoneId: ZoneId): String {
    val text = systemTimeFormatter(context, zoneId).format(time)
    val isToday = time.atZone(zoneId).toLocalDate() == LocalDate.now(zoneId)
    return if (isToday) text else context.getString(R.string.time_yesterday, text)
}

/// The date picker represents a date as midnight in UTC, whatever the time zone is
fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun dateFromPickerMillis(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/// Only move a picked time to another day if it's within this long of the current or start time. Otherwise,
/// it's more likely to be a mistake, such as picking PM instead of AM
private val MAX_ON_ANOTHER_DAY = Duration.ofHours(12)

/// The start time when picking only a time of day. Shortly after midnight, 23:50 means yesterday
fun resolveStartTime(date: LocalDate, time: LocalTime, now: Instant, zoneId: ZoneId): Instant {
    fun onDay(offset: Long) = date.plusDays(offset).atTime(time).atZone(zoneId).toInstant()

    return if (onDay(0) > now && Duration.between(onDay(-1), now) < MAX_ON_ANOTHER_DAY) onDay(-1) else onDay(0)
}

/// The end time when picking only a time of day. Uses the day before or after `date` if only that is
/// after the start and not in the future, for entries that continue past midnight
fun resolveEndTime(date: LocalDate, time: LocalTime, start: Instant, now: Instant, zoneId: ZoneId): Instant {
    fun onDay(offset: Long) = date.plusDays(offset).atTime(time).atZone(zoneId).toInstant()
    fun isPossible(end: Instant) = end > start && end <= now

    if (isPossible(onDay(0))) return onDay(0)
    return listOf(onDay(-1), onDay(1))
        .firstOrNull { isPossible(it) && Duration.between(start, it) < MAX_ON_ANOTHER_DAY }
        ?: onDay(0)
}

/// Why an entry with these times can't be saved, or null if it can
@StringRes
fun timeError(start: Instant, end: Instant?, now: Instant): Int? = when {
    end != null && end < start -> R.string.error_end_before_start
    // Entries can start at the current second, but `now` is only updated every second
    end == null && start > now.plusSeconds(2) -> R.string.error_start_in_future
    else -> null
}
