package com.rioogino.timetracker.model

import java.time.Instant

/// Something that is tracked often, so that it can be started with one tap
data class Preset(
    val description: String,
    val projectId: Long? = null,
    val tagNames: List<String> = emptyList(),
    val billable: Boolean = false,
    val taskId: Long? = null,
    val workspaceId: Int? = null
) {
    constructor(entry: TimeEntry) : this(
        description = entry.description.trim(),
        projectId = entry.projectId,
        tagNames = entry.tagNames.orEmpty().sorted(),
        billable = entry.billable,
        taskId = entry.taskId,
        workspaceId = entry.workspaceId
    )

    fun toEntry(startTime: Instant, endTime: Instant? = null) = TimeEntry(
        description = description,
        startTime = startTime.toWholeSeconds(),
        endTime = endTime?.toWholeSeconds(),
        projectId = projectId,
        tagNames = tagNames,
        workspaceId = workspaceId,
        billable = billable,
        taskId = taskId
    )

    /// If it's for the same thing, even if details such as the tags are different
    fun matches(other: Preset) = description == other.description && projectId == other.projectId
}

/// What `entries` are most often for, except for what is already in `presets`.
/// The entries must be sorted by most recent first
fun suggestPresets(entries: List<TimeEntry>, presets: List<Preset>, count: Int = 5): List<Preset> =
    entries.filter { it.description.isNotBlank() }
        .map(::Preset)
        .filter { entry -> presets.none { it.matches(entry) } }
        .groupBy { it.description to it.projectId }.values
        .filter { it.size > 1 }
        .sortedByDescending { it.size }
        .take(count)
        .map { it.first() }
