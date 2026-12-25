package com.rioogino.timetracker.components

import android.content.res.Configuration
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.mockModel
import com.rioogino.timetracker.shortDuration
import com.rioogino.timetracker.systemTimeFormatter
import com.rioogino.timetracker.ui.theme.AppTheme
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/// A finished entry, with a button to start the same thing again
@Composable
fun TimeEntryListItem(
    timeEntry: TimeEntry,
    project: Project?,
    timeFormatter: DateTimeFormatter,
    canStart: Boolean,
    edit: () -> Unit,
    start: () -> Unit,
    fillIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUnnamed = timeEntry.description.isBlank()
    val name = if (isUnnamed) stringResource(R.string.no_description) else timeEntry.description
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.padding(end = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .combinedClickable(
                    onClickLabel = stringResource(R.string.edit_time_entry),
                    onLongClickLabel = stringResource(R.string.create_time_entry),
                    onLongClick = fillIn,
                    onClick = edit
                )
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = if (isUnnamed) FontStyle.Italic else FontStyle.Normal,
                    color = if (isUnnamed) secondaryColor else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (project != null) {
                        ColoredDot(color = project.colorCompose, size = 10.dp)
                        Text(
                            text = project.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    Text(
                        text = listOfNotNull(timeEntry.startTime, timeEntry.endTime)
                            .joinToString(" – ", transform = timeFormatter::format),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryColor,
                        maxLines = 1
                    )
                    val tags = timeEntry.tagNames.orEmpty()
                    if (tags.isNotEmpty()) {
                        Text(
                            text = tags.joinToString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryColor,
                            fontStyle = FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }
            Text(
                text = shortDuration(timeEntry.duration ?: Duration.ZERO),
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                maxLines = 1
            )
        }
        IconButton(
            onClick = start,
            enabled = canStart,
            colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.size(48.dp)
        ) {
            Icon(Icons.Default.PlayArrow, stringResource(R.string.start_entry, name))
        }
    }
}

@Preview(name = "TimeEntryListItem Light")
@Preview(name = "TimeEntryListItem Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeEntryListItem_Preview() {
    AppTheme {
        Surface {
            Column {
                val now = Instant.now()
                val finished = mockModel.timeEntries.filter { !it.isOngoing }
                val unnamed = TimeEntry(id = 1, startTime = now.minusSeconds(3600), endTime = now.minusSeconds(1800))
                for (entry in finished + unnamed) {
                    TimeEntryListItem(
                        timeEntry = entry,
                        project = mockModel.projects[entry.projectId],
                        timeFormatter = systemTimeFormatter(LocalContext.current, ZoneId.systemDefault()),
                        canStart = true,
                        edit = {}, start = {}, fillIn = {}
                    )
                }
            }
        }
    }
}
