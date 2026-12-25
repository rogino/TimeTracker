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

    /// Tags are what it's for if there is no description, and otherwise only a detail
    val subject get() = Triple(description, projectId, if (description.isEmpty()) tagNames else null)

    /// If it's for the same thing, even if details are different
    fun matches(other: Preset) = subject == other.subject

    /// The description, or otherwise its tags or project. Null if it has none of these
    fun title(projects: Map<Long, Project>): String? =
        description.ifBlank { tagNames.joinToString() }.ifBlank { projects[projectId]?.nameAmong(projects) }
}

/// What `entries` are most often for, except for what is already in `presets`.
/// The entries must be sorted by most recent first
fun suggestPresets(entries: List<TimeEntry>, presets: List<Preset>, count: Int = 5): List<Preset> =
    entries.map(::Preset)
        .filter { it.description.isNotEmpty() || it.tagNames.isNotEmpty() }
        .filter { entry -> presets.none { it.matches(entry) } }
        .groupBy { it.subject }.values
        .filter { it.size > 1 }
        .sortedByDescending { it.size }
        .take(count)
        .map { it.first() }
