package com.rioogino.timetracker.components

import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import com.rioogino.timetracker.R
import com.rioogino.timetracker.durationFormatter
import com.rioogino.timetracker.model.GodModel
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.mockModel
import com.rioogino.timetracker.model.toWholeSeconds
import com.rioogino.timetracker.ui.theme.AppTheme
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class TimeEntryPeriod(
    val name: String,
    val entries: ArrayList<TimeEntry> = ArrayList<TimeEntry>()
) {
    val totalDuration: Duration
        get() {
            return entries.fold(Duration.ZERO) { total, entry: TimeEntry ->
                total + (entry.duration ?: Duration.ZERO)
            }
        }

    fun totalDuration(now: Instant): Duration {
        return entries.fold(Duration.ZERO) { total, entry: TimeEntry ->
            total + (entry.duration(now) ?: Duration.ZERO)
        }
    }

}

fun groupEntries(
    entries: List<TimeEntry>,
    zoneId: ZoneId,
    now: Instant,
    context: Context? = null
): List<TimeEntryPeriod> {
    val groups = ArrayList<TimeEntryPeriod>()
    val nowDate: LocalDate = ZonedDateTime.ofInstant(now, zoneId).toLocalDate()

    var previousDate: LocalDate? = null
    var currentPeriod: TimeEntryPeriod? = null

    entries.forEach { entry ->
        val date = entry.startTime.atZone(zoneId).toLocalDate()

        if (previousDate == null || !date.isEqual(previousDate)) {
            currentPeriod?.let {
                if (it.entries.isNotEmpty()) {
                    groups.add(it)
                }
            }

            var name: String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
            if (date.isEqual(nowDate)) {
                name = context?.getString(R.string.today) ?: "TODAY"
            } else if (date.isEqual(nowDate.minusDays(1))) {
                name = context?.getString(R.string.yesterday) ?: "YESTERDAY"
            }
            currentPeriod = TimeEntryPeriod(name)
        }

        currentPeriod?.entries?.add(entry)
        previousDate = date
    }
    currentPeriod?.let {
        if (it.entries.isNotEmpty()) {
            groups.add(it)
        }
    }

    return groups
}

@Composable
fun OverflowMenu(content: @Composable () -> Unit) {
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
        content()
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
            val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(zoneId)
            context.getString(R.string.quota_resets_at_time, formatter.format(resetTimestamp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterialApi::class)
@Composable
fun TimeEntryListPage(
    model: GodModel,
    modifier: Modifier = Modifier,
    zoneId: ZoneId = Clock.systemDefaultZone().zone,
    now: State<Instant> = remember { mutableStateOf(Instant.now()) },
    isRefreshing: Boolean = false,
    isUpdatingEntry: Boolean = false,
    isLoadingOlder: Boolean = false,
    canLoadOlder: Boolean = false,
    loadingOlderFailed: Boolean = false,
    refresh: () -> Unit = {},
    loadOlder: () -> Unit = {},
    editEntry: (TimeEntry) -> Unit = {},
    stopEntry: (TimeEntry) -> Unit = {},
    continueEntry: (TimeEntry) -> Unit = {},
    logout: () -> Unit = {},
    isDarkMode: Boolean? = null,
    setTheme: (Boolean?) -> Unit = {},
) {
    val localContext = LocalContext.current // Use LocalContext for composable-specific context needs

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.time_entries)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                actions = {
                    OverflowMenu {
                        DropdownMenuItem(
                            text = { Text(text = stringResource(R.string.logout)) },
                            onClick = logout
                        )
                        if (isDarkMode != null) {
                             DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.use_system_theme)) },
                                onClick = { setTheme(null) }
                            )
                        }
                        if (isDarkMode != true) {
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.use_dark_theme)) },
                                onClick = { setTheme(true) }
                            )
                        }
                        if (isDarkMode != false) {
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.use_light_theme)) },
                                onClick = { setTheme(false) }
                            )
                        }
                        Divider()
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
        floatingActionButton = {
            val width = with(LocalDensity.current) { 100.dp.roundToPx() }
            AnimatedVisibility(visible = model.currentEntry == null,
                enter = slideInHorizontally { width } + fadeIn(),
                exit = slideOutHorizontally { width } + fadeOut()
            ) {
                FloatingActionButton(onClick = { editEntry(TimeEntry()) }) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = stringResource(R.string.create_time_entry)
                    )
                }
            }
        },
        bottomBar = {
            val height = with(LocalDensity.current) { 100.dp.roundToPx() }
            AnimatedVisibility(visible = model.currentEntry != null,
                enter = slideInVertically { height } + fadeIn(),
                exit = slideOutVertically { height } + fadeOut()
            ) {
                val bottomPaddingForCurrentEntry = max(
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    10.dp
                )
                var dropdownOpen by remember { mutableStateOf(false) }
                Column(modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { model.currentEntry?.let(editEntry) },
                        onLongPress = { dropdownOpen = true }
                    )
                }
                ) {
                    Divider(color = MaterialTheme.colorScheme.outline, thickness = 1.dp)
                    val entry = model.currentEntry ?: TimeEntry() 
                    TimeEntryListItem(
                        timeEntry = entry,
                        projects = model.projects,
                        now = now,
                        zoneId = zoneId,
                        modifier = Modifier
                            .padding(horizontal = 16.dp) 
                            .padding(bottom = bottomPaddingForCurrentEntry, top = 6.dp),
                    )
                    TimeEntryListItemDropdownMenu(
                        entry = entry,
                        lastEntryStopTime = { model.lastEntryStopTime() },
                        entryCurrentlyOngoing = entry.isOngoing,
                        isMostRecentEntry = true, 
                        expanded = dropdownOpen,
                        dismiss = { dropdownOpen = false },
                        editEntry = editEntry,
                        stopEntry = stopEntry,
                        continueEntry = continueEntry
                    )
                }
            }
        }
    ) { scaffoldPaddingValues ->
        val pullRefreshState = rememberPullRefreshState(isRefreshing, refresh)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPaddingValues)
                .pullRefresh(pullRefreshState)
        ) {
            if (model.timeEntries.isNotEmpty()) {
                TimeEntryListView(
                    modifier = modifier,
                    entries = model.timeEntries,
                    projects = model.projects,
                    entryCurrentlyOngoing = model.currentEntry != null,
                    lastEntryStopTime = { model.lastEntryStopTime() },
                    zoneId = zoneId,
                    now = now,
                    contentPaddingForList = scaffoldPaddingValues, 
                    isLoadingOlder = isLoadingOlder,
                    canLoadOlder = canLoadOlder,
                    loadingOlderFailed = loadingOlderFailed,
                    loadOlder = loadOlder,
                    editEntry = editEntry,
                    stopEntry = stopEntry,
                    continueEntry = continueEntry
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (!isRefreshing && !isLoadingOlder) {
                        Text(
                            text = stringResource(R.string.no_entries),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    }
                }
            }
            PullRefreshIndicator(isRefreshing || (isLoadingOlder && model.timeEntries.isEmpty()), pullRefreshState, Modifier.align(Alignment.TopCenter))
            if (isUpdatingEntry) {
                Box(modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)) 
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = { }
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TimeEntryListView(
    modifier: Modifier = Modifier,
    entries: SnapshotStateList<TimeEntry>,
    projects: SnapshotStateMap<Long, Project>,
    entryCurrentlyOngoing: Boolean,
    lastEntryStopTime: () -> Instant? = { null },
    zoneId: ZoneId = Clock.systemDefaultZone().zone,
    now: State<Instant> = remember { mutableStateOf(Instant.now()) }, 
    contentPaddingForList: PaddingValues = PaddingValues(),
    isLoadingOlder: Boolean = false,
    canLoadOlder: Boolean = false,
    loadingOlderFailed: Boolean = false,
    loadOlder: () -> Unit = {},
    editEntry: (TimeEntry) -> Unit = {},
    stopEntry: (TimeEntry) -> Unit = {},
    continueEntry: (TimeEntry) -> Unit = {}
) {
    val context = LocalContext.current
    val firstItemId = entries.firstOrNull()?.id

    val listState: LazyListState = rememberLazyListState()
    // Once scrolled, start loading a little before the end. Don't when the app is opened, as requests are limited
    val isNearEnd by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val remaining = layout.totalItemsCount - 1 - (layout.visibleItemsInfo.lastOrNull()?.index ?: 0)
            !listState.canScrollForward || (listState.firstVisibleItemIndex > 0 && remaining < 8)
        }
    }
    LaunchedEffect(isNearEnd, canLoadOlder) {
        if (isNearEnd && canLoadOlder) loadOlder()
    }

    LazyColumn(
        state = listState, 
        modifier = modifier,
        contentPadding = PaddingValues(bottom = contentPaddingForList.calculateBottomPadding()) 
    ) {
        groupEntries(entries, zoneId, now.value, context).forEachIndexed { i, group -> 
            stickyHeader { 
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

            items(items = group.entries, key = { it.id ?: java.util.UUID.randomUUID().toString() }) { entry -> 
                Divider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp) 
                Box(modifier = Modifier.padding(horizontal = 16.dp)) { 
                    var dropdownOpen by remember(entry.id) { mutableStateOf(false) }
                    TimeEntryListItem(
                        timeEntry = entry,
                        projects = projects,
                        zoneId = zoneId,
                        now = now,
                        modifier = Modifier.pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { editEntry(entry) },
                                onLongPress = { dropdownOpen = true }
                            )
                        }
                    )
                    TimeEntryListItemDropdownMenu(
                        entry = entry,
                        lastEntryStopTime = lastEntryStopTime,
                        entryCurrentlyOngoing = entryCurrentlyOngoing,
                        isMostRecentEntry = entry.id == firstItemId,
                        expanded = dropdownOpen,
                        dismiss = { dropdownOpen = false },
                        editEntry = editEntry,
                        stopEntry = stopEntry,
                        continueEntry = continueEntry,
                    )
                }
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
fun TimeEntryListItemDropdownMenu(
    entry: TimeEntry,
    lastEntryStopTime: () -> Instant? = { null },
    expanded: Boolean,
    entryCurrentlyOngoing: Boolean,
    isMostRecentEntry: Boolean,
    dismiss: () -> Unit,
    editEntry: (TimeEntry) -> Unit,
    stopEntry: (TimeEntry) -> Unit,
    continueEntry: (TimeEntry) -> Unit
) {
    fun editWithStartTime(startTime: Instant) {
        val copy = entry.copy(id = null, startTime = startTime.toWholeSeconds(), endTime = null)
        dismiss()
        editEntry(copy)
    }

    DropdownMenu(expanded = expanded, onDismissRequest = dismiss) {
        if (!entryCurrentlyOngoing) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.start_time_entry_now)) },
                onClick = { editWithStartTime(startTime = Instant.now()) }
            )
            lastEntryStopTime()?.let {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.start_time_entry_last_stop_time)) },
                    onClick = { editWithStartTime(startTime = it) }
                )
            }
            if (isMostRecentEntry && !entry.isOngoing &&
                entry.endTime?.isAfter(Instant.now().minusSeconds(60 * 60)) == true
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.continue_time_entry)) },
                    onClick = {
                        dismiss()
                        continueEntry(entry)
                    }
                )
            }
        }
        if (entry.isOngoing) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.stop_time_entry)) },
                onClick = {
                    dismiss()
                    stopEntry(entry)
                }
            )
        }
    }
}

@Composable
fun GroupDurationText(
    group: TimeEntryPeriod,
    now: State<Instant> = remember { mutableStateOf(Instant.now()) }, 
    modifier: Modifier = Modifier
) {
    val (totalDuration, numComponents) = if (group.entries.isNotEmpty() && group.entries.first().isOngoing) {
        Pair(group.totalDuration(now.value), 10)
    } else {
        Pair(group.totalDuration, 2)
    }
    Text(
        text = stringResource(
            id = R.string.total_group_duration,
            durationFormatter(totalDuration, numComponents = numComponents)
        ),
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier
    )
}


@Preview(showBackground = true, name = "TimeEntryListView Light")
@Composable
fun TimeEntryListView_Preview_Light() {
    AppTheme(useDarkTheme = false) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            TimeEntryListView(
                entries = mockModel.timeEntries,
                projects = mockModel.projects,
                entryCurrentlyOngoing = false,
                contentPaddingForList = PaddingValues(bottom = 56.dp) 
            )
        }
    }
}

@Preview(showBackground = true, name = "TimeEntryListView Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeEntryListView_Preview_Dark() {
    AppTheme(useDarkTheme = true) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            TimeEntryListView(
                entries = mockModel.timeEntries,
                projects = mockModel.projects,
                entryCurrentlyOngoing = false,
                contentPaddingForList = PaddingValues(bottom = 56.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "TimeEntryListPage Light")
@Composable
fun TimeEntryListPage_Preview_Light() {
    AppTheme(useDarkTheme = false) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            mockModel.onQuotaUpdated(true, 25, Instant.now().plusSeconds(3500L)) 
            TimeEntryListPage(
                model = mockModel,
            )
        }
    }
}

@Preview(showBackground = true, name = "TimeEntryListPage Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun TimeEntryListPage_Preview_Dark() {
    AppTheme(useDarkTheme = true) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            mockModel.onQuotaUpdated(true, 5, Instant.now().plusSeconds(120L))
            TimeEntryListPage(
                model = mockModel,
            )
        }
    }
}
