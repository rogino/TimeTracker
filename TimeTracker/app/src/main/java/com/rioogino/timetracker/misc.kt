package com.rioogino.timetracker

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import java.util.Locale

/// Log.d(A, "some message")
val TAG = "GodModel"

/// Format a duration, showing the most significant `n` components
fun durationFormatter(duration: Duration, numComponents: Int = 2): String {
    val components: Array<Pair<Int, String>> = arrayOf(
        Pair(60, "s"),
        Pair(60, "m"),
        Pair(24, "h"),
        Pair(Int.MAX_VALUE, "d")
    )

    var bla = false
    var count = numComponents
    var out = ""
    var remainder = duration.seconds.toInt()
    val unitized = components.map { (divisor, shortSuffix) ->
        val unitValue = remainder % divisor
        remainder = (remainder - unitValue) / divisor
        Pair(unitValue, shortSuffix)
    }

    for ((unitValue, shortSuffix) in unitized.reversed()) {
        if (!bla && unitValue == 0) {
            continue
        }

        var unitValueText = "$unitValue"
        // TODO add property
        if (arrayOf("s", "m", "h").contains(shortSuffix)) {
            // All but the most significant unit should have leading zeros
            if (bla && unitValueText.length == 1) {
                unitValueText = "${"0".repeat(1)}$unitValue"
            }
        }

        // even if value is 0, show it
        bla = true
        if (out.isNotEmpty()) {
            out += " "
        }
        out += "$unitValueText$shortSuffix"

        count -= 1
        if (count <= 0) {
            break
        }
    }

    if (out.isEmpty()) {
        out = "Zero"
    }
    return out
}

/// Hours and minutes, or seconds if it's under a minute
fun shortDuration(duration: Duration): String {
    val minutes = duration.toMinutes()
    return when {
        minutes >= 60 -> "${minutes / 60}h ${"%02d".format(Locale.ROOT, minutes % 60)}m"
        minutes > 0 -> "${minutes}m"
        else -> "${duration.seconds.coerceAtLeast(0)}s"
    }
}

fun PaddingValues(horizontal: Dp = 0.dp, top: Dp = 0.dp, bottom: Dp = 0.dp): PaddingValues =
    PaddingValues(
        start = horizontal,
        top = top,
        end = horizontal,
        bottom = bottom
    )

fun Instant.minusDays(days: Long): Instant {
    return this.minusSeconds(60 * 60 * 24 * days)
}

fun Instant.plusDays(days: Long): Instant {
    return this.plusSeconds(60 * 60 * 24 * days)
}

fun showErrorToast(context: Context, error: Throwable) {
    Log.d(TAG, error.stackTraceToString())
    Toast.makeText(
        context,
        error.message ?: error.toString(),
        Toast.LENGTH_LONG
    ).show()
}
