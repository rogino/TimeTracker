package com.rioogino.timetracker.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

const val APP_IDENTIFIER = "com.rioogino.timetracker.timetracker"

// https://api.track.toggl.com/api/v9/me/time_entries/current
// https://api.track.toggl.com/api/v9/me/time_entries
data class TimeEntry(
    val id: Long? = null,
    val description: String = "",
    val startTime: Instant = Instant.now().toWholeSeconds(),
    /// Null while the entry is running
    val endTime: Instant? = null,
    val projectId: Long? = null,
    val tagNames: List<String>? = null,
    val lastUpdated: Instant? = null,
    val workspaceId: Int? = null,

    // Not shown in the app, but needed to make a faithful copy of an entry
    val billable: Boolean = false,
    val taskId: Long? = null
) {
    val duration: Duration?
        get() = endTime?.let { Duration.between(startTime, it) }

    fun duration(now: Instant): Duration = Duration.between(startTime, endTime ?: now)

    val isOngoing
        get() = endTime == null

    constructor(
        id: Long? = null,
        description: String = "",
        startTime: String,
        endTime: String? = null,
        lastUpdated: String? = null,
        projectId: Long? = null,
        tagNames: List<String> = emptyList(),
        workspaceId: Int? = null
    ) : this(
        id = id, description = description,
        startTime = OffsetDateTime.parse(startTime).toInstant(),
        endTime = if (endTime == null) null else OffsetDateTime.parse(endTime).toInstant(),
        lastUpdated = if (lastUpdated == null) null else OffsetDateTime.parse(lastUpdated).toInstant(),
        projectId = projectId, tagNames = tagNames,
        workspaceId = workspaceId
    )

    fun toObservable() = TimeEntryObservable().also { it.copyPropertiesFromEntry(this) }
}

/// An entry that is being edited
class TimeEntryObservable {
    var id: Long? by mutableStateOf(null)
    var description: String by mutableStateOf("")
    var startTime: Instant? by mutableStateOf(null)
    var endTime: Instant? by mutableStateOf(null)
    var projectId: Long? by mutableStateOf(null)
    val tagNames: SnapshotStateList<String> = mutableStateListOf()
    var workspaceId: Int? by mutableStateOf(null)

    /// The entry this was made from, for the properties that can't be edited
    private var source = TimeEntry()

    val isOngoing get() = endTime == null

    fun toTimeEntry(): TimeEntry? {
        return source.copy(
            id = id,
            description = description,
            startTime = startTime ?: return null,
            endTime = endTime,
            projectId = projectId,
            tagNames = tagNames.toList().sorted(),
            workspaceId = workspaceId,
            // Tasks belong to a project
            taskId = if (projectId == source.projectId) source.taskId else null
        )
    }

    fun copyPropertiesFromEntry(entry: TimeEntry) {
        source = entry
        id = entry.id
        description = entry.description
        startTime = entry.startTime
        endTime = entry.endTime
        projectId = entry.projectId
        tagNames.clear()
        tagNames.addAll(entry.tagNames ?: emptyList())
        workspaceId = entry.workspaceId
    }
}

data class TogglTag(
    val id: Long,
    val name: String,
    val workspaceId: Int
)
