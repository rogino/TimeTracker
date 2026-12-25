package com.rioogino.timetracker.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.model.Preset
import com.rioogino.timetracker.model.Project

/// Without the space for the navigation bar. The bar is as high when something is running, so that nothing moves
val BOTTOM_BAR_HEIGHT = 84.dp

@Composable
fun presetName(preset: Preset, projects: Map<Long, Project>): String =
    preset.description.ifBlank { projects[preset.projectId]?.name ?: stringResource(R.string.no_description) }

/// The presets, in one row that scrolls. A long press opens the preset as a new entry without starting it
@Composable
fun PresetRow(
    presets: List<Preset>,
    projects: Map<Long, Project>,
    running: Preset?,
    enabled: Boolean,
    start: (Preset) -> Unit,
    fillIn: (Preset) -> Unit,
    openRunning: () -> Unit,
    arrange: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        ) {
            items(presets) { preset ->
                val isRunning = running?.matches(preset) == true
                Pill(
                    text = presetName(preset, projects),
                    project = projects[preset.projectId],
                    selected = isRunning,
                    enabled = enabled,
                    onClickLabel = stringResource(if (isRunning) R.string.edit_time_entry else R.string.start),
                    onLongClickLabel = stringResource(R.string.create_time_entry),
                    onLongClick = { fillIn(preset) },
                    onClick = { if (isRunning) openRunning() else start(preset) }
                )
            }
            if (presets.isEmpty()) {
                item { Pill(text = stringResource(R.string.add_presets), onClick = arrange) }
            }
        }
    }
}

/// Shown while nothing is running. Chooses when the next entry starts
@Composable
fun StartBar(
    lastStop: String?,
    fromLastStop: Boolean,
    setFromLastStop: (Boolean) -> Unit,
    createEntry: () -> Unit,
    enabled: Boolean
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                )
                .heightIn(min = BOTTOM_BAR_HEIGHT)
                .padding(horizontal = 16.dp)
        ) {
            Text(stringResource(R.string.start), style = MaterialTheme.typography.titleMedium)
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .height(IntrinsicSize.Min)
                        .clip(CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .selectableGroup()
                ) {
                    StartOption(stringResource(R.string.now), !fromLastStop, enabled) { setFromLastStop(false) }
                    if (lastStop != null) {
                        StartOption(
                            stringResource(R.string.last_stop_at, lastStop), fromLastStop, enabled,
                            Modifier.weight(1f, fill = false)
                        ) { setFromLastStop(true) }
                    }
                }
            }
            FilledIconButton(
                onClick = createEntry,
                enabled = enabled,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.size(56.dp)
            ) {
                Icon(Icons.Default.Add, stringResource(R.string.create_time_entry))
            }
        }
    }
}

@Composable
private fun StartOption(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxHeight()
            .background(if (selected) colors.primaryContainer else colors.surfaceContainerHigh)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}
