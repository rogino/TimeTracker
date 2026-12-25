package com.rioogino.timetracker.components

import android.content.res.Configuration
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.model.Preset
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

/// A finished entry. `menu` is shown after a long press
@Composable
fun TimeEntryListItem(
    timeEntry: TimeEntry,
    projects: Map<Long, Project>,
    timeFormatter: DateTimeFormatter,
    edit: () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val project = projects[timeEntry.projectId]
    val isUnnamed = timeEntry.description.isBlank()
    val title = Preset(timeEntry).title(projects)
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant
    var isMenuOpen by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClickLabel = stringResource(R.string.edit_time_entry),
                    onLongClickLabel = stringResource(R.string.more),
                    onLongClick = { isMenuOpen = true },
                    onClick = edit
                )
                .heightIn(min = 54.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(
                    text = title ?: stringResource(R.string.no_description),
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = if (isUnnamed) FontStyle.Italic else FontStyle.Normal,
                    color = if (title == null) secondaryColor.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Space that one weighted text doesn't need isn't given to the other,
                    // so give the project more than half if the tags are short
                    val projectName = project?.nameAmong(projects).orEmpty()
                    val tags = if (isUnnamed) "" else timeEntry.tagNames.orEmpty().joinToString()
                    if (project != null) ColoredDot(color = project.colorCompose, size = 10.dp)
                    if (project != null && projectName != title) {
                        Text(
                            text = projectName,
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(projectName.length + 4f, fill = false)
                        )
                    }
                    Text(
                        text = listOfNotNull(timeEntry.startTime, timeEntry.endTime)
                            .joinToString(" – ", transform = timeFormatter::format),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryColor,
                        maxLines = 1
                    )
                    if (tags.isNotEmpty()) {
                        Text(
                            text = tags,
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryColor,
                            fontStyle = FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(minOf(tags.length, projectName.length) + 4f, fill = false)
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
        DropdownMenu(
            expanded = isMenuOpen,
            onDismissRequest = { isMenuOpen = false },
            offset = DpOffset(16.dp, 0.dp)
        ) {
            menu { isMenuOpen = false }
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
                        projects = mockModel.projects,
                        timeFormatter = systemTimeFormatter(LocalContext.current, ZoneId.systemDefault()),
                        edit = {},
                        menu = {}
                    )
                }
            }
        }
    }
}
