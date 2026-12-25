package com.rioogino.timetracker.components

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.dateFromPickerMillis
import com.rioogino.timetracker.model.toWholeSeconds
import com.rioogino.timetracker.systemDateFormatter
import com.rioogino.timetracker.systemTimeFormatter
import com.rioogino.timetracker.toPickerMillis
import com.rioogino.timetracker.ui.theme.AppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/// `resolveTime` returns the moment to use when a time of day was picked while the given date was shown
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectTimeView(
    label: String,
    date: Instant?,
    zoneId: ZoneId,
    lastStopTime: Instant?,
    unsetText: String?,
    setDate: (Instant?) -> Unit,
    resolveTime: (LocalDate, LocalTime) -> Instant = { day, time -> day.atTime(time).atZone(zoneId).toInstant() },
    allowEditing: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var showDatePickerDialog by remember { mutableStateOf(false) }
    var showTimePickerDialog by remember { mutableStateOf(false) }

    val interactionSource = remember { MutableInteractionSource() }

    val context = LocalContext.current
    val dateFormatter = remember(context, zoneId) { systemDateFormatter(context, zoneId) }
    val timeFormatter = remember(context, zoneId) { systemTimeFormatter(context, zoneId) }

    var isExpanded by remember { mutableStateOf(false) }
    fun toggleExpand() {
        if (allowEditing) isExpanded = !isExpanded
    }

    Column(modifier = modifier) {
        if (showDatePickerDialog && date != null) {
            val initial = remember { date.atZone(zoneId) }
            val datePickerState = rememberDatePickerState(
                initialSelectedDateMillis = initial.toLocalDate().toPickerMillis(),
            )
            DatePickerDialog(
                onDismissRequest = { showDatePickerDialog = false },
                confirmButton = {
                    TextButton(onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            setDate(dateFromPickerMillis(millis).atTime(initial.toLocalTime()).atZone(zoneId).toInstant())
                        }
                        showDatePickerDialog = false
                    }) { Text(stringResource(R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { showDatePickerDialog = false }) { Text(stringResource(R.string.cancel)) }
                }
            ) {
                DatePicker(
                    state = datePickerState,
                    title = { Text(stringResource(R.string.select_date), modifier = Modifier.padding(start = 24.dp, top = 24.dp, end=24.dp, bottom = 12.dp)) }
                )
            }
        }

        if (showTimePickerDialog) {
            val initial = remember { (date ?: Instant.now()).atZone(zoneId) }
            val timePickerState = rememberTimePickerState(
                initialHour = initial.hour,
                initialMinute = initial.minute,
                is24Hour = DateFormat.is24HourFormat(context)
            )
            AlertDialog(
                onDismissRequest = { showTimePickerDialog = false },
                title = {
                    Text(stringResource(R.string.select_time))
                },
                text = {
                       TimePicker(state = timePickerState)
                },
                confirmButton = {
                    TextButton(onClick = {
                        val time = LocalTime.of(timePickerState.hour, timePickerState.minute)
                        // Keep the seconds if the time wasn't changed
                        if (date == null || time != initial.toLocalTime().truncatedTo(ChronoUnit.MINUTES)) {
                            setDate(resolveTime(initial.toLocalDate(), time))
                        }
                        showTimePickerDialog = false
                    }) { Text(stringResource(R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { showTimePickerDialog = false }) { Text(stringResource(R.string.cancel)) }
                }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .border(
                    width = 1.dp,
                    color = if (isExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    shape = MaterialTheme.shapes.extraSmall
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    enabled = allowEditing,
                    onClickLabel = stringResource(if (isExpanded) R.string.hide_shortcuts else R.string.show_shortcuts),
                    onClick = ::toggleExpand
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )

                if (date != null) {
                    val localDate = date.atZone(zoneId).toLocalDate()
                    val today = LocalDate.now(zoneId)
                    TextButton(
                        onClick = { showDatePickerDialog = true },
                        enabled = allowEditing,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text(
                            when (localDate) {
                                today -> stringResource(R.string.today)
                                today.minusDays(1) -> stringResource(R.string.yesterday)
                                else -> dateFormatter.format(date)
                            }
                        )
                    }
                }

                TextButton(
                    onClick = { showTimePickerDialog = true },
                    enabled = allowEditing,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(if (date != null) timeFormatter.format(date) else stringResource(R.string.not_set))
                }
            }
        }

        if (isExpanded && allowEditing) {
            Spacer(Modifier.height(8.dp))
            SelectTimeViewDeltaButtons(
                currentDate = date,
                setDate = setDate,
                lastStopTime = lastStopTime,
                unsetText = unsetText,
                allowEditing = allowEditing
            )
        }
    }
}

@Composable
fun SelectTimeViewDeltaButtons(
    currentDate: Instant?,
    setDate: (Instant?) -> Unit,
    lastStopTime: Instant?,
    unsetText: String?,
    allowEditing: Boolean
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth()
        ) {
            val increments = listOf(-5L, -1L, 1L, 5L)
            increments.forEach { min ->
                OutlinedButton(
                    onClick = {
                        setDate((currentDate ?: Instant.now().toWholeSeconds()).plusSeconds(min * 60))
                    },
                    // If not set, these are relative to now
                    enabled = allowEditing && (currentDate != null || min < 0),
                    modifier = Modifier.padding(horizontal = 2.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    val change = "${if (min > 0) "+" else ""}$min"
                    val spokenChange = pluralStringResource(R.plurals.change_in_minutes, abs(min.toInt()), change)
                    Text(text = change, modifier = Modifier.semantics { contentDescription = spokenChange })
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = { setDate(Instant.now().toWholeSeconds()) },
                enabled = allowEditing,
                modifier = Modifier.padding(horizontal = 4.dp)
            ) {
                Text(stringResource(R.string.now))
            }
            if (lastStopTime != null) {
                OutlinedButton(
                    onClick = { setDate(lastStopTime) },
                    enabled = allowEditing,
                    modifier = Modifier.padding(horizontal = 4.dp)
                ) {
                    Text(stringResource(R.string.last_stop_time))
                }
            }
            if (unsetText != null) {
                OutlinedButton(
                    onClick = { setDate(null) },
                    enabled = allowEditing && currentDate != null,
                    modifier = Modifier.padding(horizontal = 4.dp)
                ) {
                    Text(text = unsetText)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true, name = "SelectTimeView Light - Expanded Placeholder")
@Composable
fun SelectTimeView_Preview_Light_Set_Expanded() {
    AppTheme(useDarkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            val previewNow = remember { Instant.now() }
            SelectTimeView(
                label = "Start Time (Click to Expand)",
                date = previewNow.minusSeconds(3600),
                zoneId = ZoneId.systemDefault(),
                lastStopTime = previewNow.minusSeconds(7200),
                unsetText = "Ongoing",
                setDate = {},
                allowEditing = true
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true, name = "SelectTimeView Dark - Set (Restored Box)", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun SelectTimeView_Preview_Dark_Set() {
    AppTheme(useDarkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            val previewNow = remember { Instant.now() }
            SelectTimeView(
                label = "End Time",
                date = previewNow,
                zoneId = ZoneId.systemDefault(),
                lastStopTime = previewNow.minusSeconds(3600),
                unsetText = "Current",
                setDate = {},
                allowEditing = true
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true, name = "SelectTimeView Light - Not Set (Restored Box)")
@Composable
fun SelectTimeView_Preview_Light_Not_Set() {
    AppTheme(useDarkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            val previewNow = remember { Instant.now() } 
            SelectTimeView(
                label = "End Time",
                date = null, 
                zoneId = ZoneId.systemDefault(),
                lastStopTime = previewNow.minusSeconds(3600),
                unsetText = "Track",
                setDate = {},
                allowEditing = true
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true, name = "SelectTimeView Dark - Not Set (Restored Box)", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun SelectTimeView_Preview_Dark_Not_Set() {
    AppTheme(useDarkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            val previewNow = remember { Instant.now() } 
            SelectTimeView(
                label = "End Time",
                date = null, 
                zoneId = ZoneId.systemDefault(),
                lastStopTime = previewNow.minusSeconds(3600),
                unsetText = "Track",
                setDate = {},
                allowEditing = true
            )
        }
    }
}
