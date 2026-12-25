package com.rioogino.timetracker.components

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.durationFormatter
import com.rioogino.timetracker.model.Preset
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.mockModel
import com.rioogino.timetracker.systemTimeFormatter
import com.rioogino.timetracker.ui.theme.AppTheme
import java.time.Instant
import java.time.ZoneId

/// The running entry. Coloured to stand out from the list of entries above it
@Composable
fun CurrentEntryBar(
    entry: TimeEntry,
    projects: Map<Long, Project>,
    now: State<Instant>,
    zoneId: ZoneId,
    onClick: () -> Unit,
    stop: () -> Unit,
    /// While a change to it is being saved
    isUpdating: Boolean = false,
    modifier: Modifier = Modifier
) {
    val project = projects[entry.projectId]
    val context = LocalContext.current
    val timeFormatter = remember(context, zoneId) { systemTimeFormatter(context, zoneId) }

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !isUpdating, onClickLabel = stringResource(R.string.edit_time_entry), onClick = onClick)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                )
                .heightIn(min = BOTTOM_BAR_HEIGHT)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                val title = Preset(entry).title(projects)
                Text(
                    text = title ?: stringResource(R.string.no_description),
                    style = MaterialTheme.typography.titleMedium,
                    fontStyle = if (entry.description.isBlank()) FontStyle.Italic else FontStyle.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (project != null) {
                        ColoredDot(color = project.colorCompose, modifier = Modifier.padding(end = 4.dp))
                        val projectName = project.nameAmong(projects)
                        if (projectName != title) {
                            Text(
                                text = projectName,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .padding(end = 8.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.time_entry_started_time, timeFormatter.format(entry.startTime)),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = durationFormatter(entry.duration(now.value), numComponents = 10),
                // Digits of equal width, so that the text doesn't move every second
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                maxLines = 1
            )
            FilledIconButton(onClick = stop, enabled = !isUpdating, modifier = Modifier.size(56.dp)) {
                if (isUpdating) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                else Icon(painterResource(R.drawable.ic_stop), stringResource(R.string.stop_time_entry))
            }
        }
    }
}

@Preview(name = "CurrentEntryBar Light")
@Preview(name = "CurrentEntryBar Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun CurrentEntryBar_Preview() {
    AppTheme {
        val entry = mockModel.currentEntry!!
        CurrentEntryBar(
            entry = entry,
            projects = mockModel.projects,
            now = remember { mutableStateOf(Instant.now()) },
            zoneId = ZoneId.systemDefault(),
            onClick = {}, stop = {}
        )
    }
}
