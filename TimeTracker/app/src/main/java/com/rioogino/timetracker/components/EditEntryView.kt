package com.rioogino.timetracker.components

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.TimeInputState
import com.rioogino.timetracker.model.GodModel
import com.rioogino.timetracker.model.Preset
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntryObservable
import com.rioogino.timetracker.model.mockModel
import com.rioogino.timetracker.timeError
import com.rioogino.timetracker.ui.theme.AppTheme
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/// More than fit on one line
private const val MAX_PILLS = 10

/// If there's less space than this, the number pad scrolls along with the rest of the page
private val MIN_HEIGHT_FOR_FIXED_NUMBER_PAD = 580.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditEntryPage(
    model: GodModel,
    presets: List<Preset>,
    hiddenTags: Set<String> = emptySet(),
    now: State<Instant> = mutableStateOf(Instant.now()),
    zoneId: ZoneId = Clock.systemDefaultZone().zone,
    isSaving: Boolean = false,
    save: () -> Unit = {},
    stopEntry: () -> Unit = {},
    startAgain: () -> Unit = {},
    deleteEntry: () -> Unit = {},
    addPreset: (Preset) -> Unit = {},
    removePreset: (Preset) -> Unit = {},
    openLists: () -> Unit = {},
    goBack: () -> Unit = {}
) {
    val entry = model.currentlyEditedEntry
    val timeError by remember(entry) {
        derivedStateOf { timeError(entry.startTime, entry.endTime, now.value) }
    }
    val context = LocalContext.current
    val timeInput = remember(entry, zoneId) { TimeInputState(entry, zoneId, DateFormat.is24HourFormat(context)) }
    val focusManager = LocalFocusManager.current
    val canSave = timeError == null && !timeInput.isIncomplete && !isSaving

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
        // Close the keyboard when tapping anywhere that doesn't do something else
        modifier = Modifier.pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } },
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
                    val preset = Preset(entry.toTimeEntry())
                    val isPreset = presets.any { it.matches(preset) }
                    IconToggleButton(
                        checked = isPreset,
                        onCheckedChange = { if (it) addPreset(preset) else removePreset(preset) },
                        enabled = preset.description.isNotEmpty() || preset.projectId != null
                    ) {
                        if (isPreset) Icon(Icons.Default.Star, stringResource(R.string.preset))
                        else Icon(painterResource(R.drawable.ic_star_outline), stringResource(R.string.preset))
                    }
                    if (entry.id != null) {
                        IconButton(onClick = deleteEntry, enabled = !isSaving) {
                            Icon(Icons.Outlined.Delete, stringResource(R.string.delete_time_entry))
                        }
                    }
                }
            )
        },
    ) { scaffoldPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPadding)
                .consumeWindowInsets(scaffoldPadding)
                .imePadding()
        ) {
            val isKeyboardOpen = WindowInsets.isImeVisible
            val scrollsAsOne = !isKeyboardOpen && maxHeight < MIN_HEIGHT_FOR_FIXED_NUMBER_PAD

            @Composable
            fun Times() {
                val isNewest = model.currentEntry == null && model.mostRecentEntry?.id == entry.id
                TimeInput(
                    entry = entry,
                    state = timeInput,
                    now = now,
                    zoneId = zoneId,
                    lastStop = model.lastEntryStopTime(entry.id),
                    // Only one entry can run at a time
                    canKeepRunning = isNewest || model.currentlyEditedEntrySaveState?.isOngoing == true ||
                        (entry.id == null && model.currentEntry == null),
                    error = timeError?.let { stringResource(it) },
                    enabled = !isSaving,
                    showNumberPad = !isKeyboardOpen,
                    onFieldSelected = { focusManager.clearFocus() },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            Column {
                Box(modifier = Modifier.heightIn(min = 4.dp)) {
                    if (isSaving) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp)
                ) {
                    EntryDetails(entry, model, hiddenTags, isEnabled = !isSaving, openLists)
                    if (scrollsAsOne) Times()
                }
                if (!scrollsAsOne) Times()

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    val buttonModifier = Modifier.weight(1f).heightIn(min = 52.dp)
                    if (entry.id != null && entry.isOngoing) {
                        OutlinedButton(onClick = stopEntry, enabled = canSave, modifier = buttonModifier) {
                            Text(stringResource(R.string.stop_now))
                        }
                    } else if (entry.id != null) {
                        OutlinedButton(
                            onClick = startAgain,
                            enabled = !isSaving && !model.hasUnsavedChanges,
                            modifier = buttonModifier
                        ) {
                            Text(stringResource(R.string.start_again))
                        }
                    }
                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            save()
                        },
                        enabled = canSave,
                        modifier = buttonModifier
                    ) {
                        Text(
                            stringResource(
                                when {
                                    entry.id != null -> R.string.save
                                    entry.isOngoing -> R.string.start
                                    else -> R.string.add
                                }
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryDetails(
    entry: TimeEntryObservable,
    model: GodModel,
    hiddenTags: Set<String>,
    isEnabled: Boolean,
    openLists: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(entry) {
        if (entry.id == null && entry.description.isEmpty()) focusRequester.requestFocus()
    }

    var descriptionFocused by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = entry.description,
        label = { Text(text = stringResource(R.string.description)) },
        onValueChange = {
            if (it.contains(newlineEtAlRegex)) focusManager.clearFocus()
            else entry.description = it
        },
        enabled = isEnabled,
        trailingIcon = {
            TextFieldClearButton(
                textFieldValue = TextFieldValue(entry.description),
                clear = { entry.description = "" },
                isFocused = descriptionFocused
            )
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { descriptionFocused = it.hasFocus }
    )

    val projects = model.projects.toMap()
    Choices(
        title = stringResource(R.string.project),
        // Don't reorder them when one is selected
        all = remember(entry, projects) {
            projects.values.filter { it.active || it.id == entry.projectId }.sortedBy { it.name.lowercase() }
                .recentFirst(listOf(entry.projectId) + model.timeEntries.map { it.projectId }) { it.id }
        },
        name = { it.name },
        project = { it },
        isSelected = { it.id == entry.projectId },
        toggle = { entry.projectId = if (it.id == entry.projectId) null else it.id },
        isEnabled = isEnabled,
        openLists = openLists
    )

    val tags = model.tags - hiddenTags
    Choices(
        title = stringResource(R.string.tags),
        all = remember(entry, tags) {
            // The entry may have tags which have since been hidden or deleted
            (tags + entry.tagNames).distinct().sortedBy { it.lowercase() }
                .recentFirst(entry.tagNames.toList() + model.timeEntries.flatMap { it.tagNames.orEmpty() }) { it }
        },
        name = { it },
        isSelected = { it in entry.tagNames },
        toggle = { if (it in entry.tagNames) entry.tagNames.remove(it) else entry.tagNames.add(it) },
        canSelectSeveral = true,
        isEnabled = isEnabled,
        openLists = openLists
    )
}

/// Move those that were used to the start, in the order they were used in
private fun <T, K> List<T>.recentFirst(used: List<K?>, key: (T) -> K): List<T> {
    val order = used.distinct()
    return sortedBy { item -> order.indexOf(key(item)).let { if (it == -1) Int.MAX_VALUE else it } }
}

/// As many as fit on one line, with a menu for the rest
@Composable
private fun <T> Choices(
    title: String,
    all: List<T>,
    name: (T) -> String,
    isSelected: (T) -> Boolean,
    toggle: (T) -> Unit,
    isEnabled: Boolean,
    openLists: () -> Unit,
    project: (T) -> Project? = { null },
    canSelectSeveral: Boolean = false
) {
    if (all.isEmpty()) return
    val focusManager = LocalFocusManager.current
    // Those selected from the menu are moved to the start, where they can be seen
    var moved by remember(all) { mutableStateOf(emptyList<T>()) }
    val ordered = (moved + all).distinct()
    var shownCount by remember { mutableIntStateOf(all.size) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Layout(
            contents = listOf(
                {
                    for (item in ordered.take(MAX_PILLS)) {
                        key(item) {
                            Pill(
                                text = name(item),
                                project = project(item),
                                showClient = true,
                                selected = isSelected(item),
                                enabled = isEnabled,
                                onClick = {
                                    focusManager.clearFocus()
                                    toggle(item)
                                }
                            )
                        }
                    }
                },
                {
                    ChoicesMenu(
                        all = all,
                        name = name,
                        project = project,
                        isSelected = isSelected,
                        toggle = {
                            if (!isSelected(it) && ordered.indexOf(it) >= shownCount) moved = listOf(it) + moved
                            toggle(it)
                        },
                        canSelectSeveral = canSelectSeveral,
                        hidesSelected = ordered.drop(shownCount).any(isSelected),
                        isEnabled = isEnabled,
                        openLists = openLists
                    )
                }
            ),
            modifier = Modifier.weight(1f)
        ) { (pills, menu), constraints ->
            val gap = 8.dp.roundToPx()
            // Where each would end
            val ends = pills.map { it.maxIntrinsicWidth(constraints.maxHeight) }
                .runningFold(-gap) { end, width -> end + gap + width }.drop(1)
            val allFit = pills.size == all.size && ends.last() <= constraints.maxWidth
            val button = if (allFit) null else menu.single().measure(Constraints())
            val available = constraints.maxWidth - if (button == null) 0 else button.width + gap

            // If even the first is too long, it's cut off
            val count = ends.count { it <= available }.coerceAtLeast(1)
            val shown = pills.take(count).map { it.measure(Constraints(maxWidth = available)) }
            shownCount = count

            // Those with a second line may be taller
            val height = (shown + listOfNotNull(button)).maxOf { it.height }
            layout(constraints.maxWidth, height) {
                var x = 0
                for (pill in shown) {
                    pill.placeRelative(x, (height - pill.height) / 2)
                    x += pill.width + gap
                }
                button?.placeRelative(constraints.maxWidth - button.width, (height - button.height) / 2)
            }
        }
    }
}

@Composable
private fun <T> ChoicesMenu(
    all: List<T>,
    name: (T) -> String,
    project: (T) -> Project?,
    isSelected: (T) -> Boolean,
    toggle: (T) -> Unit,
    canSelectSeveral: Boolean,
    hidesSelected: Boolean,
    isEnabled: Boolean,
    openLists: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    var isOpen by remember { mutableStateOf(false) }
    Box {
        FilledIconButton(
            onClick = {
                focusManager.clearFocus()
                isOpen = true
            },
            enabled = isEnabled,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (hidesSelected) colors.primaryContainer else colors.surfaceContainerHigh,
                contentColor = if (hidesSelected) colors.onPrimaryContainer else colors.onSurface
            ),
            modifier = Modifier.size(48.dp)
        ) {
            Icon(Icons.Default.ArrowDropDown, stringResource(R.string.show_all))
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            for (item in all) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(name(item))
                            ClientName(project(item))
                        }
                    },
                    leadingIcon = project(item)?.let { { ColoredDot(project = it) } },
                    trailingIcon = if (isSelected(item)) {
                        { Icon(Icons.Default.Check, stringResource(R.string.selected)) }
                    } else null,
                    onClick = {
                        toggle(item)
                        if (!canSelectSeveral) isOpen = false
                    }
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.edit_list)) },
                onClick = {
                    isOpen = false
                    openLists()
                }
            )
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

@Preview(name = "EditEntryPage Light")
@Preview(name = "EditEntryPage Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun EditEntryPage_Preview() {
    AppTheme {
        EditEntryPage(model = remember { mockModel }, presets = emptyList())
    }
}
