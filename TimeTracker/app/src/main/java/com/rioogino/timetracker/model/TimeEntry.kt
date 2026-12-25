package com.rioogino.timetracker.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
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

    fun toObservable() = TimeEntryObservable(this)
}

/// If an entry stopped within the last hour. Continuing one also counts the time since it stopped
fun stoppedRecently(endTime: Instant?): Boolean = endTime != null && endTime > Instant.now().minusSeconds(60 * 60)

/// An entry that is being edited. `source` also has the properties that can't be edited
class TimeEntryObservable(private val source: TimeEntry = TimeEntry()) {
    val id: Long? get() = source.id
    var description: String by mutableStateOf(source.description)
    var startTime: Instant by mutableStateOf(source.startTime)
    var endTime: Instant? by mutableStateOf(source.endTime)
    var projectId: Long? by mutableStateOf(source.projectId)
    val tagNames: SnapshotStateList<String> = source.tagNames.orEmpty().toMutableStateList()

    val isOngoing get() = endTime == null

    fun toTimeEntry() = source.copy(
        description = description,
        startTime = startTime,
        endTime = endTime,
        projectId = projectId,
        tagNames = tagNames.toList().sorted(),
        // Tasks belong to a project
        taskId = if (projectId == source.projectId) source.taskId else null
    )
}

data class TogglTag(
    val id: Long,
    val name: String,
    val workspaceId: Int
)
