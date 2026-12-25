package com.rioogino.timetracker.components

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.rioogino.timetracker.R
import com.rioogino.timetracker.model.Message
import com.rioogino.timetracker.model.Preset
import com.rioogino.timetracker.model.Project
import kotlin.math.roundToInt

private val ROW_HEIGHT = 64.dp

/// Choose which presets there are, and their order
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetsPage(
    presets: List<Preset>,
    suggestions: List<Preset>,
    projects: Map<Long, Project>,
    message: Message?,
    dismissMessage: (Message) -> Unit,
    add: (Preset) -> Unit,
    remove: (Preset) -> Unit,
    move: (from: Int, to: Int) -> Unit,
    goBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.presets)) },
                navigationIcon = {
                    IconButton(onClick = goBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                }
            )
        },
        snackbarHost = { MessageBar(message, dismissMessage) }
    ) { scaffoldPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(scaffoldPadding)
                .padding(bottom = 16.dp)
        ) {
            presets.forEachIndexed { index, preset ->
                // Keeps the row being dragged when its position changes
                key(preset) {
                    PresetListItem(preset, projects, index, presets.lastIndex, move) { remove(preset) }
                }
            }
            Text(
                text = listOfNotNull(
                    if (presets.size > 1) stringResource(R.string.presets_order) else null,
                    stringResource(R.string.presets_add)
                ).joinToString(" "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
            if (suggestions.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.often_used),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                )
            }
            for (preset in suggestions) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(ROW_HEIGHT)
                        .padding(start = 16.dp, end = 8.dp)
                ) {
                    PresetDescription(preset, projects, Modifier.weight(1f))
                    TextButton(onClick = { add(preset) }) { Text(stringResource(R.string.add)) }
                }
            }
        }
    }
}

@Composable
private fun PresetListItem(
    preset: Preset,
    projects: Map<Long, Project>,
    index: Int,
    lastIndex: Int,
    move: (from: Int, to: Int) -> Unit,
    remove: () -> Unit
) {
    val name = presetName(preset, projects)
    val rowHeight = with(LocalDensity.current) { ROW_HEIGHT.toPx() }
    var isDragged by remember { mutableStateOf(false) }
    /// From where the row would be if it wasn't being dragged
    var offset by remember { mutableFloatStateOf(0f) }
    val currentIndex by rememberUpdatedState(index)
    val currentLastIndex by rememberUpdatedState(lastIndex)

    val moveUp = stringResource(R.string.move_up)
    val moveDown = stringResource(R.string.move_down)

    Surface(
        color = if (isDragged) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.background,
        shadowElevation = if (isDragged) 6.dp else 0.dp,
        modifier = Modifier
            .zIndex(if (isDragged) 1f else 0f)
            .graphicsLayer { translationY = offset }
            .semantics(mergeDescendants = true) {
                customActions = listOfNotNull(
                    if (index > 0) CustomAccessibilityAction(moveUp) { move(index, index - 1); true } else null,
                    if (index < lastIndex) CustomAccessibilityAction(moveDown) { move(index, index + 1); true } else null
                )
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(ROW_HEIGHT)
                .padding(horizontal = 4.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .pointerInput(rowHeight) {
                        fun drop() {
                            isDragged = false
                            offset = 0f
                        }
                        detectVerticalDragGestures(
                            onDragStart = { isDragged = true },
                            onDragEnd = ::drop,
                            onDragCancel = ::drop
                        ) { change, amount ->
                            change.consume()
                            offset += amount
                            val from = currentIndex
                            val to = (from + (offset / rowHeight).roundToInt()).coerceIn(0, currentLastIndex)
                            if (to != from) {
                                move(from, to)
                                offset -= (to - from) * rowHeight
                            }
                        }
                    }
            ) {
                Icon(
                    painterResource(R.drawable.ic_drag_handle),
                    // The accessibility actions of the row do the same
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            PresetDescription(preset, projects, Modifier.weight(1f))
            IconButton(onClick = remove) {
                Icon(Icons.Default.Close, stringResource(R.string.remove_preset, name))
            }
        }
    }
}

@Composable
private fun PresetDescription(preset: Preset, projects: Map<Long, Project>, modifier: Modifier = Modifier) {
    val project = projects[preset.projectId]
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
    ) {
        ColoredDot(project = project)
        Column {
            val title = presetName(preset, projects)
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val details = listOf(project?.nameAmong(projects).orEmpty(), preset.tagNames.joinToString())
                .filter { it.isNotEmpty() && it != title }
            if (details.isNotEmpty()) {
                Text(
                    text = details.joinToString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
