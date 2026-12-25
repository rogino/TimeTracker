package com.rioogino.timetracker.components

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.model.GodModel
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntryObservable
import com.rioogino.timetracker.model.mockModel
import com.rioogino.timetracker.model.stoppedRecently
import com.rioogino.timetracker.resolveEndTime
import com.rioogino.timetracker.resolveStartTime
import com.rioogino.timetracker.timeError
import com.rioogino.timetracker.ui.theme.AppTheme
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditEntryPage(
    model: GodModel,
    now: State<Instant> = mutableStateOf(Instant.now()),
    zoneId: ZoneId = Clock.systemDefaultZone().zone,
    isSaving: Boolean = false,
    save: () -> Unit = {},
    stopEntry: () -> Unit = {},
    continueEntry: () -> Unit = {},
    deleteEntry: () -> Unit = {},
    goBack: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(0.dp),
    modifier: Modifier = Modifier
) {
    val entry = model.currentlyEditedEntry
    val timeError by remember(entry) {
        derivedStateOf { timeError(entry.startTime, entry.endTime, now.value) }
    }
    val focusManager = LocalFocusManager.current

    var confirmDiscard by remember { mutableStateOf(false) }
    // While saving, there is nothing to discard as it will finish in the background
    fun goBackOrConfirm() = if (!isSaving && model.hasUnsavedChanges) confirmDiscard = true else goBack()

    BackHandler(onBack = ::goBackOrConfirm)

    if (confirmDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.confirm_discard_changes),
            confirmText = stringResource(R.string.discard),
            confirm = goBack,
            dismiss = { confirmDiscard = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(if (entry.id != null) R.string.edit_time_entry else R.string.create_time_entry)
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        focusManager.clearFocus()
                        goBackOrConfirm()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            focusManager.clearFocus()
                            save()
                        },
                        enabled = timeError == null && !isSaving,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.primary,
                            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.save),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            )
        },
    ) { scaffoldPaddingValues ->
        EditEntryView(
            entry = entry,
            lastEntryStopTime = model.lastEntryStopTime(entry.id),
            projects = model.projects,
            allTags = model.tags,
            now = now,
            zoneId = zoneId,
            isSaving = isSaving,
            timeError = timeError?.let { stringResource(it) },
            isCurrentOrNewestTimeEntry = entry.isOngoing || model.mostRecentEntry?.id == entry.id,
            wasRunning = model.currentlyEditedEntrySaveState?.isOngoing != false,
            stopEntry = stopEntry,
            continueEntry = continueEntry,
            deleteEntry = deleteEntry,
            contentPadding = contentPadding,
            modifier = modifier
                .padding(scaffoldPaddingValues)
                .consumeWindowInsets(scaffoldPaddingValues)
                .imePadding()
        )
    }
}


@Composable
fun EditEntryView(
    entry: TimeEntryObservable = remember { TimeEntryObservable() },
    lastEntryStopTime: Instant? = null,
    projects: Map<Long, Project>,
    allTags: Collection<String>,
    now: State<Instant> = mutableStateOf(Instant.now()),
    zoneId: ZoneId = Clock.systemDefaultZone().zone,
    isSaving: Boolean = false,
    timeError: String? = null,
    isCurrentOrNewestTimeEntry: Boolean = false,
    /// If it's a new entry, or one which hadn't ended before it was edited
    wasRunning: Boolean = true,
    stopEntry: () -> Unit = {},
    continueEntry: () -> Unit = {},
    deleteEntry: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(0.dp),
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val allowEditing = !isSaving
    var confirmDelete by remember { mutableStateOf(false) }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.confirm_delete_time_entry),
            confirmText = stringResource(R.string.delete),
            confirm = deleteEntry,
            dismiss = { confirmDelete = false }
        )
    }

    val selectedRowColor = blendColors(
        MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.surface,
        0.2f
    )
    Column(
        modifier = modifier
            .verticalScroll(state = rememberScrollState())
            .padding(contentPadding)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .height(10.dp)
                .fillMaxWidth(), verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSaving) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
        }

        var descriptionFocused by remember { mutableStateOf(false) }
        OutlinedTextField(
            value = entry.description,
            label = { Text(text = stringResource(R.string.description)) },
            onValueChange = {
                if (it.contains(newlineEtAlRegex)) {
                    focusManager.moveFocus(FocusDirection.Down)
                } else {
                    entry.description = it
                }
            },
            enabled = allowEditing,
            trailingIcon = {
                TextFieldClearButton(
                    textFieldValue = TextFieldValue(entry.description),
                    clear = { entry.description = "" },
                    isFocused = descriptionFocused
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { descriptionFocused = it.hasFocus }
        )

        SelectProjectDropdown(
            selectedProjectId = entry.projectId,
            projectSelected = { entry.projectId = it },
            projects = projects,
            selectedRowColor = selectedRowColor,
            allowEditing = allowEditing
        )

        SelectTagsDropdown(
            selectedTags = entry.tagNames,
            tagToggled = { tagName, add ->
                if (add) entry.tagNames.add(tagName)
                else entry.tagNames.remove(tagName)
            },
            allTags = allTags,
            selectedRowColor = selectedRowColor,
            allowEditing = allowEditing
        )

        SelectTimeView(
            label = stringResource(R.string.start_time),
            date = entry.startTime,
            zoneId = zoneId,
            lastStopTime = lastEntryStopTime,
            unsetText = null,
            setDate = { if (it != null) entry.startTime = it },
            resolveTime = { date, time -> resolveStartTime(date, time, Instant.now(), zoneId) },
            allowEditing = allowEditing,
        )

        SelectTimeView(
            label = stringResource(R.string.end_time),
            date = entry.endTime,
            zoneId = zoneId,
            lastStopTime = null,
            unsetText = when {
                wasRunning -> stringResource(R.string.keep_running)
                isCurrentOrNewestTimeEntry -> stringResource(R.string.clear_field)
                else -> null
            },
            setDate = { entry.endTime = it },
            resolveTime = { date, time -> resolveEndTime(date, time, entry.startTime, Instant.now(), zoneId) },
            allowEditing = allowEditing,
        )

        EditDurationView(entry = entry, now = now, allowEditing = allowEditing)

        if (timeError != null) {
            Text(
                text = timeError,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (entry.id != null) {
                Button(
                    onClick = { confirmDelete = true },
                    enabled = allowEditing,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete_time_entry))
                }
            }
            if (entry.id != null && isCurrentOrNewestTimeEntry && stoppedRecently(entry.endTime)) {
                Button(
                    onClick = continueEntry,
                    enabled = allowEditing && timeError == null,
                ) {
                    Text(stringResource(R.string.continue_time_entry))
                }
            }
            if (entry.isOngoing) {
                Button(
                    onClick = stopEntry,
                    enabled = allowEditing && timeError == null,
                ) {
                    Text(stringResource(R.string.stop_time_entry))
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(title: String, confirmText: String, confirm: () -> Unit, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        confirmButton = {
            TextButton(
                onClick = {
                    dismiss()
                    confirm()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text(confirmText) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

fun blendColors(c1: Color, c2: Color, t: Float): Color {
    val t_ = 1 - t
    return Color(
        red = c1.red * t + c2.red * t_,
        green = c1.green * t + c2.green * t_,
        blue = c1.blue * t + c2.blue * t_,
        alpha = c1.alpha * t + c2.alpha * t_
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectProjectDropdown(
    selectedProjectId: Long?,
    projectSelected: (Long?) -> Unit,
    projects: Map<Long, Project>,
    allowEditing: Boolean = true,
    selectedRowColor: Color,
    listOpen: MutableState<Boolean> = remember { mutableStateOf(false) }
) {
    val expanded = listOpen.value && allowEditing

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { listOpen.value = !expanded }, 
        modifier = Modifier.fillMaxWidth()
    ) {
        val projectsAndNull = listOf<Project?>(null) + projects.values.sortedBy { it.name.lowercase() }
        val selectedProject = projects[selectedProjectId]

        OutlinedTextField(
            value = selectedProject?.name ?: stringResource(R.string.no_project_selected),
            onValueChange = {}, 
            readOnly = true,
            enabled = allowEditing,
            label = { Text(text = stringResource(R.string.project)) },
            trailingIcon = {
                 ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            leadingIcon = { 
                ColoredDot(project = selectedProject, modifier = Modifier.padding(start = 8.dp))
            },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                           .fillMaxWidth()
        )
        
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { listOpen.value = false },
        ) {
            projectsAndNull.forEach { project ->
                val isSelected = selectedProjectId == project?.id
                DropdownMenuItem(
                    text = { 
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ColoredDot(
                                project = project,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            Text(text = project?.name ?: stringResource(R.string.no_project))
                        }
                    },
                    onClick = {
                        if (allowEditing) {
                            projectSelected(project?.id)
                        }
                        listOpen.value = false
                    },
                    modifier = Modifier.background(
                        color = if (isSelected) selectedRowColor else Color.Transparent
                    )
                )
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectTagsDropdown(
    selectedTags: Collection<String>,
    tagToggled: (String, Boolean) -> Unit,
    allTags: Collection<String>,
    allowEditing: Boolean = true,
    selectedRowColor: Color,
    listOpen: MutableState<Boolean> = remember { mutableStateOf(false) }
) {
    val expanded = listOpen.value && allowEditing

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { listOpen.value = !expanded },
        modifier = Modifier.fillMaxWidth()
    ) {
        // The entry may have tags which have since been deleted
        val sortedAllTags = (allTags + selectedTags).distinct().sortedBy { it.lowercase() }

        OutlinedTextField(
            value = if (selectedTags.isNotEmpty()) selectedTags.joinToString() else stringResource(R.string.no_tags_selected),
            onValueChange = {}, 
            readOnly = true,
            enabled = allowEditing,
            label = { Text(text = stringResource(R.string.tags)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                           .fillMaxWidth()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { listOpen.value = false },
        ) {
            sortedAllTags.forEach { tagName ->
                val isSelected = selectedTags.contains(tagName)
                DropdownMenuItem(
                    text = { Text(text = tagName) },
                    onClick = {
                        if (allowEditing) {
                            tagToggled(tagName, !isSelected)
                        }
                    },
                    modifier = Modifier.background(
                        color = if (isSelected) selectedRowColor else Color.Transparent
                    ),
                    trailingIcon = if (isSelected) {
                        { Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.selected)) }
                    } else null
                )
            }
        }
    }
}


@Preview(showBackground = true, name = "EditEntryPage Light")
@Composable
fun EditEntryPage_Preview_Light() {
    AppTheme(useDarkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            val mock = remember { mockModel }
            EditEntryPage(
                model = mock, 
                goBack = {},
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "EditEntryPage Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun EditEntryPage_Preview_Dark() {
    AppTheme(useDarkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            val mock = remember { mockModel }
            EditEntryPage(
                model = mock,
                goBack = {},
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.padding(16.dp) 
            )
        }
    }
}

