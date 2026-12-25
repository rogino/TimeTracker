package com.rioogino.timetracker.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.toWholeSeconds
import com.rioogino.timetracker.recentTimeText
import com.rioogino.timetracker.shortDuration
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/// Asks what to do with the running entry when starting another. The switch may have been a while ago
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwitchEntrySheet(
    running: TimeEntry,
    runningName: String,
    newName: String,
    now: State<Instant>,
    zoneId: ZoneId,
    switchAt: (Instant) -> Unit,
    changeRunning: () -> Unit,
    cancel: () -> Unit
) {
    val context = LocalContext.current
    var minutesAgo by remember { mutableLongStateOf(0) }
    fun timeAt(minutesAgo: Long): Instant = now.value.toWholeSeconds().minusSeconds(minutesAgo * 60)
    // Its start can be a little after `now`, which is only updated every second
    val time = timeAt(minutesAgo).coerceAtLeast(running.startTime)
    fun timeText(time: Instant) = recentTimeText(context, time, zoneId)

    ModalBottomSheet(onDismissRequest = cancel, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.still_running, runningName),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.large
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(12.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        @Composable
                        fun ChangeButton(minutes: Long) = FilledTonalButton(
                            onClick = { minutesAgo -= minutes },
                            enabled = minutesAgo - minutes >= 0 && timeAt(minutesAgo - minutes) >= running.startTime,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { ChangeInMinutes(minutes) }

                        ChangeButton(-5)
                        ChangeButton(-1)
                        Text(
                            text = timeText(time),
                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(2f)
                        )
                        ChangeButton(1)
                        ChangeButton(5)
                    }
                    Choice(
                        title = stringResource(R.string.stop_and_start, newName, timeText(time)),
                        explanation = stringResource(
                            R.string.keeps_duration, runningName, shortDuration(Duration.between(running.startTime, time))
                        )
                    ) { content ->
                        Button(
                            onClick = { switchAt(time) },
                            shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(16.dp, 12.dp)
                        ) { content() }
                    }
                }
            }
            Choice(
                title = stringResource(R.string.change_to, newName),
                explanation = stringResource(
                    R.string.counts_as, shortDuration(running.duration(now.value)), timeText(running.startTime), newName
                )
            ) { content ->
                OutlinedButton(
                    onClick = changeRunning,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(16.dp, 12.dp)
                ) { content() }
            }
            TextButton(onClick = cancel, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
        }
    }
}

@Composable
private fun Choice(title: String, explanation: String, button: @Composable (content: @Composable () -> Unit) -> Unit) = button {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(explanation, style = MaterialTheme.typography.bodyMedium)
    }
}

/// Such as "+5", which is read out as "5 minutes later"
@Composable
fun ChangeInMinutes(minutes: Long) {
    val count = Math.abs(minutes).toInt()
    val spoken = pluralStringResource(if (minutes < 0) R.plurals.minutes_less else R.plurals.minutes_more, count, count)
    Text(text = if (minutes < 0) "−$count" else "+$count", modifier = Modifier.semantics { contentDescription = spoken })
}
