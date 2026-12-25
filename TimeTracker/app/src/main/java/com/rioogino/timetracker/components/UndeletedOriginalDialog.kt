package com.rioogino.timetracker.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.rioogino.timetracker.R
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.systemTimeFormatter
import java.time.ZoneId

/// Continuing an entry replaces it with a running copy. Shown if the original still exists,
/// as the same time would be counted twice
@Composable
fun UndeletedOriginalDialog(original: TimeEntry, delete: () -> Unit, keep: () -> Unit) {
    val timeFormatter = systemTimeFormatter(LocalContext.current, ZoneId.systemDefault())
    val name = original.description.ifBlank { stringResource(R.string.no_description) }
    val times = listOfNotNull(original.startTime, original.endTime).joinToString(" - ", transform = timeFormatter::format)

    AlertDialog(
        onDismissRequest = keep,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.undeleted_original_title)) },
        text = { Text(stringResource(R.string.undeleted_original_message, name, times)) },
        confirmButton = {
            TextButton(
                onClick = delete,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text(stringResource(R.string.delete_original)) }
        },
        dismissButton = { TextButton(onClick = keep) { Text(stringResource(R.string.keep_both)) } }
    )
}
