package com.rioogino.timetracker.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.durationFormatter
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TimeEntryObservable
import com.rioogino.timetracker.model.toWholeSeconds
import com.rioogino.timetracker.ui.theme.AppTheme
import java.time.Duration
import java.time.Instant

/// Shows how long an entry is. Changing it moves the end, or the start if the entry is still running
@Composable
fun EditDurationView(
    entry: TimeEntryObservable,
    now: State<Instant>,
    allowEditing: Boolean,
    modifier: Modifier = Modifier
) {
    val start = entry.startTime
    val duration = Duration.between(start, entry.endTime ?: now.value).coerceAtLeast(Duration.ZERO)
    var showDialog by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.extraSmall)
            .clickable(enabled = allowEditing) { showDialog = true }
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = stringResource(R.string.duration),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = durationFormatter(duration, numComponents = 10),
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = if (allowEditing) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            modifier = Modifier.padding(end = 12.dp)
        )
    }

    if (showDialog) {
        EditDurationDialog(
            initial = remember { duration },
            explanation = stringResource(
                if (entry.isOngoing) R.string.duration_changes_start else R.string.duration_changes_end
            ),
            setDuration = {
                if (entry.isOngoing) entry.startTime = Instant.now().toWholeSeconds().minus(it)
                else entry.endTime = start.plus(it)
            },
            dismiss = { showDialog = false }
        )
    }
}

@Composable
private fun EditDurationDialog(
    initial: Duration,
    explanation: String,
    setDuration: (Duration) -> Unit,
    dismiss: () -> Unit
) {
    fun selected(number: Long) = "$number".let { TextFieldValue(it, TextRange(0, it.length)) }

    var hours by remember { mutableStateOf(selected(initial.toHours())) }
    var minutes by remember { mutableStateOf(selected(initial.toMinutes() % 60)) }
    val hoursFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { hoursFocus.requestFocus() }

    fun confirm() {
        val duration = Duration.ofHours(hours.text.toLongOrNull() ?: 0)
            .plusMinutes(minutes.text.toLongOrNull() ?: 0)
        // Keep the seconds if the duration wasn't changed
        if (duration.toMinutes() != initial.toMinutes()) setDuration(duration)
        dismiss()
    }

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.duration)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(explanation)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(
                        value = hours,
                        setValue = { hours = it },
                        label = stringResource(R.string.hours),
                        imeAction = ImeAction.Next,
                        onDone = ::confirm,
                        modifier = Modifier.weight(1f).focusRequester(hoursFocus)
                    )
                    NumberField(
                        value = minutes,
                        setValue = { minutes = it },
                        label = stringResource(R.string.minutes),
                        imeAction = ImeAction.Done,
                        onDone = ::confirm,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = ::confirm) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun NumberField(
    value: TextFieldValue,
    setValue: (TextFieldValue) -> Unit,
    label: String,
    imeAction: ImeAction,
    onDone: () -> Unit,
    modifier: Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = { new ->
            if (new.text.length <= 3 && new.text.all { it in '0'..'9' }) setValue(new)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.onFocusChanged {
            // Typing then replaces the old value
            if (it.isFocused) setValue(value.copy(selection = TextRange(0, value.text.length)))
        }
    )
}

@Preview(showBackground = true)
@Composable
fun EditDurationView_Preview() {
    AppTheme {
        val now = Instant.now()
        EditDurationView(
            entry = remember { TimeEntryObservable(TimeEntry(startTime = now.minusSeconds(5025))) },
            now = remember { mutableStateOf(now) },
            allowEditing = true
        )
    }
}
