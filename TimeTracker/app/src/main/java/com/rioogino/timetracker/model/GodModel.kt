package com.rioogino.timetracker.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rioogino.timetracker.QuotaUpdateListener
import com.rioogino.timetracker.minusDays
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class Quota(val remaining: Int, val resetTimestamp: Instant?)

/// Everything the app knows about the user's entries. Except for the quota, only change it on the main thread
class GodModel(
    projects: Collection<Project> = emptyList(),
    timeEntries: Collection<TimeEntry> = emptyList(),
    tags: Collection<String> = emptyList()
) : QuotaUpdateListener {
    val projects = mutableStateMapOf<Long, Project>()
    val tags = mutableStateListOf<String>()

    /// Most recently started first
    val timeEntries = mutableStateListOf<TimeEntry>()

    /// Entries deleted by the app, which responses to earlier requests may still contain
    private val deletedIds = mutableSetOf<Long>()

    /// When entries were last fetched
    var lastUpdated by mutableStateOf<Instant?>(null)

    /// When projects and tags were last fetched
    var projectsLastUpdated: Instant? = null

    private var personalQuota by mutableStateOf<Quota?>(null)
    private var workspaceQuota by mutableStateOf<Quota?>(null)

    /// The quota which will run out first
    val tightestQuota: Quota? get() = listOfNotNull(personalQuota, workspaceQuota).minByOrNull { it.remaining }

    /// The entry being edited as it was before editing. Null if it's a new entry
    var currentlyEditedEntrySaveState: TimeEntry? by mutableStateOf(null)
        private set
    var currentlyEditedEntry by mutableStateOf(TimeEntryObservable())
        private set

    init {
        setProjects(projects)
        setTags(tags)
        setEntries(timeEntries)
    }

    override fun onQuotaUpdated(isPersonal: Boolean, remaining: Int, resetTimestamp: Instant?) {
        val quota = Quota(remaining, resetTimestamp)
        if (isPersonal) personalQuota = quota else workspaceQuota = quota
    }

    val currentEntry: TimeEntry? get() = timeEntries.firstOrNull { it.isOngoing }

    val mostRecentEntry: TimeEntry? get() = timeEntries.firstOrNull()

    /// What a new entry was when it was opened. Null if it already had unsaved changes then
    private var unchangedNewEntry: TimeEntry? = null

    val hasUnsavedChanges: Boolean
        get() {
            val edited = currentlyEditedEntry.toTimeEntry()
            return if (currentlyEditedEntrySaveState == null) edited != unchangedNewEntry
                else TogglJson.updatePayload(edited, currentlyEditedEntrySaveState) != null
        }

    /// Edit an existing entry, or a new one if it has no ID
    fun startEditing(entry: TimeEntry) {
        currentlyEditedEntrySaveState = entry.takeIf { it.id != null }
        currentlyEditedEntry = entry.toObservable()
        unchangedNewEntry = currentlyEditedEntry.toTimeEntry()
    }

    /// Continue editing an entry with changes that haven't been saved
    fun resumeEditing(entry: TimeEntry, original: TimeEntry?) {
        currentlyEditedEntrySaveState = original
        currentlyEditedEntry = entry.toObservable()
        unchangedNewEntry = null
    }

    fun addOrUpdate(timeEntry: TimeEntry) {
        setEntries(timeEntries.filter { it.id != timeEntry.id } + timeEntry)
    }

    fun deleteEntry(id: Long) {
        deletedIds.add(id)
        timeEntries.removeAll { it.id == id }
    }

    /**
     * Merge entries from the server, which are all those that started from `from` until just before `until`.
     *
     * Entries in `removableIds` that the server did not return have been deleted elsewhere. It should not
     * contain entries added since the request was made
     */
    fun mergeEntries(fetched: List<TimeEntry>, from: Instant, until: Instant, removableIds: Set<Long?>) {
        val merged = timeEntries.associateBy { it.id }.toMutableMap()
        val fetchedIds = fetched.mapTo(HashSet()) { it.id }
        merged.values.removeAll {
            it.id in removableIds && it.id !in fetchedIds && it.startTime >= from && it.startTime < until
        }

        for (entry in fetched) {
            val changedAt = merged[entry.id]?.lastUpdated
            val isOutdated = changedAt != null && entry.lastUpdated?.isBefore(changedAt) == true
            if (!isOutdated && entry.id !in deletedIds) {
                merged[entry.id] = entry
            }
        }
        setEntries(merged.values)

        val original = currentlyEditedEntrySaveState
        val latest = original?.let { timeEntries.find { entry -> entry.id == it.id } }
        if (latest != null && latest != original && !hasUnsavedChanges) {
            startEditing(latest)
        }
    }

    fun setEntries(entries: Collection<TimeEntry>) {
        val sorted = entries.sortedByDescending { it.startTime }
        if (sorted != timeEntries.toList()) {
            timeEntries.clear()
            timeEntries.addAll(sorted)
        }
    }

    /// When the last entry before the one being edited stopped, if it was within the last day.
    /// Null if there are entries after the one being edited
    fun lastEntryStopTime(editedEntryId: Long? = null): Instant? {
        val edited = editedEntryId?.let { id -> timeEntries.find { it.id == id } }
        val others = timeEntries.filter { it.id != editedEntryId }
        if (edited != null && others.any { it.startTime > edited.startTime }) return null

        val now = Instant.now()
        return others.mapNotNull { it.endTime }.filter { it <= now }.maxOrNull()?.takeIf { it > now.minusDays(1) }
    }

    /// The time between the running entry and the one before it, or null if they're over a day apart.
    /// Its start and end are the same if there was no break
    fun gapBeforeCurrentEntry(): Pair<Instant, Instant>? {
        val end = currentEntry?.startTime ?: return null
        val start = timeEntries.mapNotNull { it.endTime }.filter { it <= end }.maxOrNull() ?: return null
        return if (start > end.minusDays(1)) start to end else null
    }

    fun setTags(tags: Collection<String>) {
        this.tags.clear()
        this.tags.addAll(tags)
    }

    fun setProjects(projects: Collection<Project>) {
        this.projects.clear()
        this.projects.putAll(projects.associateBy { it.id })
    }

    fun clear() {
        projects.clear()
        tags.clear()
        timeEntries.clear()
        deletedIds.clear()
        lastUpdated = null
        projectsLastUpdated = null
        personalQuota = null
        workspaceQuota = null
        currentlyEditedEntrySaveState = null
        currentlyEditedEntry = TimeEntryObservable()
    }
}

val mockModel = GodModel(
    listOf(
        Project(1, "Project Name", "#FF0000"),
        Project(3, "SENG440", "#A3B081"),
    ),
    listOf(
        TimeEntry(
            10, "Entry description",
            "2022-07-23T07:54:35+00:00", "2022-07-23T08:10:02Z", null,
            1, listOf("Tag1", "Another Tag")
        ),

        TimeEntry(
            11, "Playing around with Jetpack Compose",
            "2022-08-03T20:30:10+00:00", "2022-08-03T21:30:00Z", null,
            3, listOf("Assignment", "Coding")
        ),

        TimeEntry(
            12,
            "Trying to figure out why accessing legends causes scene rendering to completely fail",
            "2022-08-04T22:31:51+12:00",
            "2022-08-04T23:04:45+12:00",
            null,
            1,
            emptyList()
        ),

        TimeEntry(
            13, "Android DateTime stuff",
            DateTimeFormatter.ISO_DATE_TIME.format(
                ZonedDateTime.ofInstant(
                    Instant.now().minusSeconds((60 * 60 + 12).toLong()),
                    ZoneOffset.UTC
                )
            ),
            null,
            null,
            3, listOf("Assignment", "Coding")
        )
    ),
    listOf("Tag1", "Another Tag", "Assignment", "Coding")
)
