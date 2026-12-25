package com.rioogino.timetracker.components

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.rioogino.timetracker.R
import com.rioogino.timetracker.model.GodModel
import com.rioogino.timetracker.model.Message
import com.rioogino.timetracker.model.Preset
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.mockModel
import com.rioogino.timetracker.recentTimeText
import com.rioogino.timetracker.shortDuration
import com.rioogino.timetracker.systemTimeFormatter
import com.rioogino.timetracker.ui.theme.AppTheme
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/// The entries started on a day
class TimeEntryPeriod(val date: LocalDate, val name: String, val entries: List<TimeEntry>) {
    val isOngoing: Boolean get() = entries.any { it.isOngoing }

    fun totalDuration(now: Instant): Duration =
        entries.fold(Duration.ZERO) { total, entry -> total + entry.duration(now) }
}

fun groupEntries(
    entries: List<TimeEntry>,
    zoneId: ZoneId,
    today: LocalDate,
    context: Context
): List<TimeEntryPeriod> {
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    return entries.groupBy { it.startTime.atZone(zoneId).toLocalDate() }.map { (date, entriesOnDate) ->
        val name = when (date) {
            today -> context.getString(R.string.today)
            today.minusDays(1) -> context.getString(R.string.yesterday)
            else -> date.format(formatter)
        }
        TimeEntryPeriod(date, name, entriesOnDate)
    }
}

/// Unlike `now`, this only changes at midnight. The policy is needed for other derived states that use it,
/// as they would otherwise be recalculated every second
@Composable
fun rememberToday(now: State<Instant>, zoneId: ZoneId): State<LocalDate> = remember(now, zoneId) {
    derivedStateOf(structuralEqualityPolicy()) { now.value.atZone(zoneId).toLocalDate() }
}

@Composable
fun OverflowMenu(content: @Composable (close: () -> Unit) -> Unit) {
    var showMenu by remember { mutableStateOf(false) }

    IconButton(onClick = {
        showMenu = !showMenu
    }) {
        Icon(
            imageVector = Icons.Outlined.MoreVert,
            contentDescription = stringResource(R.string.more)
        )
    }
    DropdownMenu(
        expanded = showMenu,
        onDismissRequest = { showMenu = false }
    ) {
        content { showMenu = false }
    }
}

// Helper function to format quota reset time
private fun formatQuotaResetTime(resetTimestamp: Instant?, now: Instant, context: Context, zoneId: ZoneId): String {
    if (resetTimestamp == null) {
        return context.getString(R.string.resets_unknown)
    }

    val durationUntilReset = Duration.between(now, resetTimestamp)

    if (durationUntilReset.isNegative || durationUntilReset.isZero) {
        return context.getString(R.string.quota_resets_now)
    }

    val totalSeconds = durationUntilReset.seconds

    return when {
        totalSeconds < 60 -> context.getString(R.string.quota_resets_in_seconds, totalSeconds)
        totalSeconds < 3600 -> { // Less than 1 hour
            val minutes = totalSeconds / 60
            context.getString(R.string.quota_resets_in_minutes, minutes)
        }
        totalSeconds < 6 * 3600 -> { // Less than 6 hours
            val hours = totalSeconds / 3600
            val remainingMinutes = (totalSeconds % 3600) / 60
            context.getString(R.string.quota_resets_in_hours_minutes, hours, remainingMinutes)
        }
        else -> {
            context.getString(R.string.quota_resets_at_time, systemTimeFormatter(context, zoneId).format(resetTimestamp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeEntryListPage(
    model: GodModel,
    presets: List<Preset>,
    modifier: Modifier = Modifier,
    zoneId: ZoneId = Clock.systemDefaultZone().zone,
    now: State<Instant> = remember { mutableStateOf(Instant.now()) },
    isRestoringCache: Boolean = false,
    isRefreshing: Boolean = false,
    isUpdatingEntry: Boolean = false,
    startingEntry: TimeEntry? = null,
    isLoadingOlder: Boolean = false,
    canLoadOlder: Boolean = false,
    loadingOlderFailed: Boolean = false,
    message: Message? = null,
    dismissMessage: (Message) -> Unit = {},
    refresh: () -> Unit = {},
    loadOlder: () -> Unit = {},
    editEntry: (TimeEntry) -> Unit = {},
    stopEntry: (TimeEntry) -> Unit = {},
    start: (preset: Preset, fromLastStop: Boolean) -> Unit = { _, _ -> },
    fillIn: (preset: Preset, fromLastStop: Boolean) -> Unit = { _, _ -> },
    continueEntry: (TimeEntry) -> Unit = {},
    arrangePresets: () -> Unit = {},
    openLists: () -> Unit = {},
    logout: () -> Unit = {},
    isDarkMode: Boolean? = null,
    setTheme: (Boolean?) -> Unit = {},
) {
    val localContext = LocalContext.current // Use LocalContext for composable-specific context needs
    val today by rememberToday(now, zoneId)
    var fromLastStop by remember { mutableStateOf(false) }
    // It could be a different day when the app is next opened
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { fromLastStop = false }

    fun startPreset(preset: Preset) {
        start(preset, fromLastStop)
        fromLastStop = false
    }

    fun fillInPreset(preset: Preset) {
        fillIn(preset, fromLastStop)
        fromLastStop = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val total by remember(zoneId) {
                        derivedStateOf {
                            val entries = model.timeEntries.filter { it.startTime.atZone(zoneId).toLocalDate() == today }
                            if (entries.isEmpty()) ""
                            else shortDuration(TimeEntryPeriod(today, "", entries).totalDuration(now.value))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.today), modifier = Modifier.alignByBaseline())
                        Text(
                            text = total,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.alignByBaseline()
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                actions = {
                    IconButton(onClick = arrangePresets) {
                        Icon(Icons.Outlined.Edit, stringResource(R.string.arrange_presets))
                    }
                    OverflowMenu { close ->
                        // Otherwise, there's a button for it in the bottom bar
                        if (model.currentEntry != null) {
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.create_time_entry)) },
                                onClick = {
                                    close()
                                    fillInPreset(Preset(""))
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(text = stringResource(R.string.projects_and_tags)) },
                            onClick = {
                                close()
                                openLists()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(text = stringResource(R.string.logout)) },
                            onClick = logout
                        )
                        if (isDarkMode != null) {
                             DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.use_system_theme)) },
                                onClick = {
                                    close()
                                    setTheme(null)
                                }
                            )
                        }
                        if (isDarkMode != true) {
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.use_dark_theme)) },
                                onClick = {
                                    close()
                                    setTheme(true)
                                }
                            )
                        }
                        if (isDarkMode != false) {
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.use_light_theme)) },
                                onClick = {
                                    close()
                                    setTheme(false)
                                }
                            )
                        }
                        HorizontalDivider()
                        val remaining = model.tightestQuota?.remaining
                        val resetTimestamp = model.tightestQuota?.resetTimestamp

                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (remaining != null) stringResource(R.string.quota_remaining_format, remaining)
                                           else stringResource(R.string.quota_unknown)
                                )
                            },
                            onClick = {},
                            enabled = false
                        )
                        DropdownMenuItem(
                            text = {
                                Text(text = formatQuotaResetTime(resetTimestamp, now.value, localContext, zoneId))
                            },
                            onClick = {},
                            enabled = false
                        )
                    }
                }
            )
        },
        snackbarHost = { MessageBar(message, dismissMessage) },
        bottomBar = {
            val running = startingEntry ?: model.currentEntry
            Column {
                PresetRow(
                    presets = presets,
                    projects = model.projects,
                    running = running?.let(::Preset),
                    enabled = !isUpdatingEntry,
                    start = ::startPreset,
                    fillIn = ::fillInPreset,
                    openRunning = { model.currentEntry?.let(editEntry) }
                )
                if (running != null) {
                    CurrentEntryBar(
                        entry = running,
                        projects = model.projects,
                        now = now,
                        zoneId = zoneId,
                        isUpdating = isUpdatingEntry,
                        onClick = { model.currentEntry?.let(editEntry) },
                        stop = { model.currentEntry?.let(stopEntry) }
                    )
                } else {
                    val lastStop = model.lastEntryStopTime()
                    StartBar(
                        lastStop = lastStop?.let { recentTimeText(localContext, it, zoneId) },
                        fromLastStop = fromLastStop && lastStop != null,
                        setFromLastStop = { fromLastStop = it },
                        createEntry = { fillInPreset(Preset("")) },
                        enabled = !isUpdatingEntry
                    )
                }
            }
        }
    ) { scaffoldPaddingValues ->
        PullToRefreshBox(
            isRefreshing = isRefreshing || (isLoadingOlder && model.timeEntries.isEmpty()),
            onRefresh = refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPaddingValues)
        ) {
            if (model.timeEntries.isNotEmpty()) {
                TimeEntryListView(
                    modifier = modifier,
                    entries = model.timeEntries,
                    projects = model.projects,
                    zoneId = zoneId,
                    now = now,
                    isLoadingOlder = isLoadingOlder,
                    canLoadOlder = canLoadOlder,
                    loadingOlderFailed = loadingOlderFailed,
                    loadOlder = loadOlder,
                    editEntry = editEntry,
                    entryMenu = { entry, close ->
                        EntryMenuItems(
                            entry = entry,
                            model = model,
                            zoneId = zoneId,
                            enabled = !isUpdatingEntry,
                            start = { fromLastStop -> start(Preset(entry), fromLastStop) },
                            continueEntry = { continueEntry(entry) },
                            fillIn = { fillInPreset(Preset(entry)) },
                            close = close
                        )
                    }
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (!isRestoringCache && !isRefreshing && !isLoadingOlder) {
                        Text(
                            text = stringResource(R.string.no_entries),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryMenuItems(
    entry: TimeEntry,
    model: GodModel,
    zoneId: ZoneId,
    enabled: Boolean,
    start: (fromLastStop: Boolean) -> Unit,
    continueEntry: () -> Unit,
    fillIn: () -> Unit,
    close: () -> Unit
) {
    @Composable
    fun Item(text: String, action: () -> Unit) = DropdownMenuItem(
        text = { Text(text) },
        enabled = enabled,
        onClick = {
            close()
            action()
        }
    )

    Item(stringResource(R.string.start_now)) { start(false) }
    if (model.currentEntry == null) {
        model.lastEntryStopTime()?.let {
            val time = recentTimeText(LocalContext.current, it, zoneId)
            Item(stringResource(R.string.start_at_last_stop, time)) { start(true) }
        }
        val stoppedRecently = entry.endTime?.isAfter(Instant.now().minusSeconds(60 * 60)) == true
        if (stoppedRecently && entry.id == model.mostRecentEntry?.id) {
            Item(stringResource(R.string.keep_running), continueEntry)
        }
    }
    Item(stringResource(R.string.new_entry_like_this), fillIn)
}

/// All entries, except for the running one. The total for today is in the top bar
@Composable
fun TimeEntryListView(
    modifier: Modifier = Modifier,
    entries: SnapshotStateList<TimeEntry>,
    projects: SnapshotStateMap<Long, Project>,
    zoneId: ZoneId = Clock.systemDefaultZone().zone,
    now: State<Instant> = remember { mutableStateOf(Instant.now()) },
    isLoadingOlder: Boolean = false,
    canLoadOlder: Boolean = false,
    loadingOlderFailed: Boolean = false,
    loadOlder: () -> Unit = {},
    editEntry: (TimeEntry) -> Unit = {},
    entryMenu: @Composable (entry: TimeEntry, close: () -> Unit) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val timeFormatter = remember(context, zoneId) { systemTimeFormatter(context, zoneId) }

    // `now` changes every second, but the groups only change with the entries or the date
    val today by rememberToday(now, zoneId)
    val groups by remember(entries, zoneId, context) {
        derivedStateOf { groupEntries(entries, zoneId, today, context) }
    }

    val listState: LazyListState = rememberLazyListState()
    // Once scrolled, start loading a little before the end. Don't when the app is opened, as requests are limited
    val isNearEnd by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val remaining = layout.totalItemsCount - 1 - (layout.visibleItemsInfo.lastOrNull()?.index ?: 0)
            // There are no items until the first layout
            layout.totalItemsCount > 0 &&
                (!listState.canScrollForward || (listState.firstVisibleItemIndex > 0 && remaining < 8))
        }
    }
    LaunchedEffect(isNearEnd, canLoadOlder) {
        if (isNearEnd && canLoadOlder) loadOlder()
    }

    LazyColumn(
        state = listState,
        modifier = modifier
    ) {
        groups.forEach { group ->
            if (group.date != today) stickyHeader(key = group.date.toString()) {
                Surface(tonalElevation = 1.dp, color = MaterialTheme.colorScheme.surfaceVariant) { 
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp, horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.titleMedium, 
                            modifier = Modifier.alignByBaseline()
                        )
                        GroupDurationText(
                            group = group,
                            now = now,
                            modifier = Modifier.alignByBaseline()
                        )
                    }
                }
            }

            items(items = group.entries.filter { !it.isOngoing }, key = { it.id ?: it.startTime.toString() }) { entry ->
                TimeEntryListItem(
                    timeEntry = entry,
                    projects = projects,
                    timeFormatter = timeFormatter,
                    edit = { editEntry(entry) },
                    menu = { close -> entryMenu(entry, close) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
            }
        }

        if (isLoadingOlder || loadingOlderFailed) {
            item(key = "load_older") {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                ) {
                    if (isLoadingOlder) {
                        CircularProgressIndicator()
                    } else {
                        TextButton(onClick = loadOlder) { Text(stringResource(R.string.load_older_entries)) }
                    }
                }
            }
        }
    }
}

@Composable
fun GroupDurationText(
    group: TimeEntryPeriod,
    now: State<Instant> = remember { mutableStateOf(Instant.now()) }, 
    modifier: Modifier = Modifier
) {
    // Finished entries don't depend on the current time, so don't update their groups every second
    val duration = group.totalDuration(if (group.isOngoing) now.value else Instant.EPOCH)
    Text(
        text = shortDuration(duration),
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier
    )
}

@Preview(name = "TimeEntryListPage Light")
@Preview(name = "TimeEntryListPage Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeEntryListPage_Preview() {
    AppTheme {
        TimeEntryListPage(model = mockModel, presets = mockModel.timeEntries.map(::Preset))
    }
}
