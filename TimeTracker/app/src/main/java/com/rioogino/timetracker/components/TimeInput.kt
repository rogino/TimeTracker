package com.rioogino.timetracker.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.TimeField
import com.rioogino.timetracker.TimeInputState
import com.rioogino.timetracker.dateFromPickerMillis
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TimeEntryObservable
import com.rioogino.timetracker.model.toWholeSeconds
import com.rioogino.timetracker.recentTimeText
import com.rioogino.timetracker.shortDuration
import com.rioogino.timetracker.systemDateFormatter
import com.rioogino.timetracker.systemTimeFormatter
import com.rioogino.timetracker.toPickerMillis
import com.rioogino.timetracker.ui.theme.AppTheme
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/// The start, end and duration of an entry side by side, and one number pad to change them
@Composable
fun TimeInput(
    entry: TimeEntryObservable,
    state: TimeInputState,
    now: State<Instant>,
    zoneId: ZoneId,
    lastStop: Instant?,
    canKeepRunning: Boolean,
    error: String?,
    enabled: Boolean,
    showNumberPad: Boolean,
    onFieldSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        TimeFields(entry, state, now, zoneId, enabled, onFieldSelected)

        // It would come and go while typing
        val shownError = error.takeUnless { state.isTyping }
        if (shownError != null || showNumberPad) {
            Text(
                text = shownError ?: explanation(state.field, entry.isOngoing),
                color = if (shownError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { if (shownError != null) liveRegion = LiveRegionMode.Polite }
            )
        }
        if (showNumberPad) {
            Shortcuts(entry, state, zoneId, lastStop, canKeepRunning, enabled)
            NumberPad(state, enabled)
        }
    }
}

@Composable
private fun explanation(field: TimeField, isOngoing: Boolean) = stringResource(
    when {
        field == TimeField.START -> R.string.type_start
        field == TimeField.END -> if (isOngoing) R.string.type_end_running else R.string.type_end
        isOngoing -> R.string.type_duration_running
        else -> R.string.type_duration
    }
)

@Composable
private fun TimeFields(
    entry: TimeEntryObservable,
    state: TimeInputState,
    now: State<Instant>,
    zoneId: ZoneId,
    enabled: Boolean,
    onFieldSelected: () -> Unit
) {
    val context = LocalContext.current
    val timeFormatter = remember(context, zoneId) { systemTimeFormatter(context, zoneId) }
    val dateFormatter = remember(context, zoneId) { systemDateFormatter(context, zoneId) }

    @Composable
    fun withDate(label: String, time: Instant): String {
        val date = time.atZone(zoneId).toLocalDate()
        val today = now.value.atZone(zoneId).toLocalDate()
        val dateText = when (date) {
            today -> stringResource(R.string.today)
            today.minusDays(1) -> stringResource(R.string.yesterday)
            else -> dateFormatter.format(time)
        }
        return "$label\n$dateText"
    }

    @Composable
    fun RowScope.Field(field: TimeField, label: String, value: String) {
        val isSelected = state.field == field
        val typed = state.typedTime.takeIf { isSelected && it.length in 1..3 }
        val contentColor = when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurface
        }
        Surface(
            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            contentColor = contentColor,
            modifier = Modifier
                .weight(1f)
                .selectable(selected = isSelected, enabled = enabled, role = Role.Tab) {
                    state.select(field)
                    onFieldSelected()
                }
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    minLines = 2,
                    maxLines = 2
                )
                Text(
                    text = if (typed != null) typedTimeText(typed) else AnnotatedString(value),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"
                    ),
                    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 22.sp),
                    maxLines = 1
                )
            }
        }
    }

    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
        Row(modifier = Modifier.selectableGroup()) {
            val start = stringResource(R.string.start)
            val end = stringResource(R.string.end)
            val endTime = entry.endTime
            Field(TimeField.START, withDate(start, entry.startTime), timeFormatter.format(entry.startTime))
            Field(
                TimeField.END,
                if (endTime != null) withDate(end, endTime) else end,
                if (endTime != null) timeFormatter.format(endTime) else stringResource(R.string.running)
            )
            val duration = Duration.between(entry.startTime, endTime ?: now.value).coerceAtLeast(Duration.ZERO)
            Field(TimeField.DURATION, stringResource(R.string.duration), shortDuration(duration))
        }
    }
}

/// What has been typed so far, followed by what it'd be if nothing else was typed
@Composable
private fun typedTimeText(typed: String) = buildAnnotatedString {
    // One digit isn't a time yet
    val whole = typed.padEnd(4, if (typed.length == 1) '–' else '0').let { "${it.take(2)}:${it.drop(2)}" }
    val typedLength = if (typed.length > 2) typed.length + 1 else typed.length
    append(whole.take(typedLength))
    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f))) {
        append(whole.drop(typedLength))
    }
}

@Composable
private fun Shortcuts(
    entry: TimeEntryObservable,
    state: TimeInputState,
    zoneId: ZoneId,
    lastStop: Instant?,
    canKeepRunning: Boolean,
    enabled: Boolean
) {
    val context = LocalContext.current
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        DateDialog(state.date, select = state::changeDate, dismiss = { showDatePicker = false })
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun Shortcut(onClick: () -> Unit, modifier: Modifier = Modifier.weight(1f), content: @Composable () -> Unit) =
            OutlinedButton(
                onClick = onClick,
                enabled = enabled,
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = modifier.heightIn(min = 48.dp)
            ) { content() }

        @Composable
        fun Shortcut(text: String, onClick: () -> Unit) = Shortcut(onClick) { Text(text, textAlign = TextAlign.Center) }

        if (state.field == TimeField.DURATION) {
            for (minutes in listOf(15L, 30L, 45L, 60L)) {
                val duration = Duration.ofMinutes(minutes)
                Shortcut(if (minutes == 60L) "1h" else shortDuration(duration)) { state.setDuration(duration) }
            }
        } else {
            Shortcut(stringResource(R.string.now)) { state.setTime(Instant.now().toWholeSeconds()) }
            if (state.field == TimeField.START && lastStop != null) {
                Shortcut(stringResource(R.string.last_stop_at, recentTimeText(context, lastStop, zoneId))) {
                    state.setTime(lastStop)
                }
            }
            if (state.field == TimeField.END && canKeepRunning) {
                Shortcut(stringResource(R.string.keep_running)) { state.setTime(null) }
            }
            if (state.field == TimeField.START || !entry.isOngoing) {
                if (!state.is24Hour) Shortcut(stringResource(R.string.switch_am_pm), state::switchAmPm)
                Shortcut(onClick = { showDatePicker = true }, modifier = Modifier) {
                    Icon(Icons.Default.DateRange, stringResource(R.string.select_date))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(date: LocalDate, select: (LocalDate) -> Unit, dismiss: () -> Unit) {
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = date.toPickerMillis())
    DatePickerDialog(
        onDismissRequest = dismiss,
        confirmButton = {
            TextButton(onClick = {
                pickerState.selectedDateMillis?.let { select(dateFromPickerMillis(it)) }
                dismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } }
    ) {
        DatePicker(
            state = pickerState,
            title = {
                Text(
                    stringResource(R.string.select_date),
                    modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 12.dp)
                )
            }
        )
    }
}

@Composable
private fun NumberPad(state: TimeInputState, enabled: Boolean) {
    @Composable
    fun RowScope.Key(onClick: () -> Unit, isDigit: Boolean = false, isEnabled: Boolean = true, content: @Composable () -> Unit) {
        val color = if (isDigit) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary
        Surface(
            onClick = onClick,
            enabled = enabled && isEnabled,
            shape = MaterialTheme.shapes.medium,
            color = if (isDigit) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
            contentColor = if (enabled && isEnabled) color else color.copy(alpha = 0.38f),
            modifier = Modifier.weight(1f)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.heightIn(min = 50.dp)
            ) { content() }
        }
    }

    @Composable
    fun RowScope.Digit(digit: Int) = Key(onClick = { state.type(digit) }, isDigit = true) {
        Text("$digit", style = MaterialTheme.typography.titleLarge)
    }

    @Composable
    fun RowScope.Change(minutes: Long) =
        Key(onClick = { state.add(minutes) }, isEnabled = state.canAdd(minutes)) { ChangeInMinutes(minutes) }

    val rows = listOf<@Composable RowScope.() -> Unit>(
        { for (digit in 1..3) Digit(digit); Change(-5) },
        { for (digit in 4..6) Digit(digit); Change(-1) },
        { for (digit in 7..9) Digit(digit); Change(1) },
        {
            Key(onClick = state::erase) {
                Icon(painterResource(R.drawable.ic_backspace), stringResource(R.string.erase_digit))
            }
            Digit(0)
            Key(onClick = state::selectNext) { Text(stringResource(R.string.next)) }
            Change(5)
        }
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in rows) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row() }
    }
}

@Preview(name = "TimeInput Light")
@Preview(name = "TimeInput Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeInput_Preview() {
    AppTheme {
        Surface {
            val now = Instant.now()
            val zoneId = ZoneId.systemDefault()
            val entry = remember { TimeEntryObservable(TimeEntry(startTime = now.minusSeconds(5025))) }
            TimeInput(
                entry = entry,
                state = remember { TimeInputState(entry, zoneId, is24Hour = true) },
                now = remember { mutableStateOf(now) },
                zoneId = zoneId,
                lastStop = now.minusSeconds(5400),
                canKeepRunning = true,
                error = null,
                enabled = true,
                showNumberPad = true,
                onFieldSelected = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
