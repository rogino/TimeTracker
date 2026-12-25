package com.rioogino.timetracker.model

import android.util.Log
import com.beust.klaxon.JsonArray
import com.beust.klaxon.JsonObject
import com.beust.klaxon.Parser
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

private const val TAG = "TogglJson"

/// Toggl works in whole seconds
fun Instant.toWholeSeconds(): Instant = truncatedTo(ChronoUnit.SECONDS)

/**
 * Hand-written mapping between Toggl's JSON and the model.
 *
 * Klaxon can bind objects by itself, but does so with kotlin-reflect, which took over 1.5 seconds
 * for 16 entries on a mid-range phone. It also rejects a whole response when one field is null.
 */
object TogglJson {
    fun parseEntries(json: String): List<TimeEntry> = parseList(json, ::entryFrom)
    fun parseProjects(json: String): List<Project> = parseList(json, ::projectFrom)
    fun parseTags(json: String): List<TogglTag> = parseList(json, ::tagFrom)

    fun parseEntry(json: String): TimeEntry? = parseObject(json)?.let(::entryFrom)
    fun parseProject(json: String): Project? = parseObject(json)?.let(::projectFrom)

    fun parseMe(json: String): Me? = parseObject(json)?.let {
        Me(
            id = it.number("id") ?: return null,
            apiToken = it.string("api_token") ?: return null,
            email = it.string("email").orEmpty(),
            fullName = it.string("fullname").orEmpty(),
            defaultWorkspaceId = it.number("default_workspace_id")?.toInt() ?: return null
        )
    }

    fun parseObject(json: String): JsonObject? = parse(json) as? JsonObject

    fun entriesFrom(array: Any?): List<TimeEntry> = listFrom(array, ::entryFrom)
    fun projectsFrom(array: Any?): List<Project> = listFrom(array, ::projectFrom)

    fun instantFrom(text: String?): Instant? {
        if (text.isNullOrEmpty()) return null
        return try {
            OffsetDateTime.parse(text).toInstant()
        } catch (err: DateTimeParseException) {
            Log.e(TAG, "Could not parse date time string '$text'", err)
            null
        }
    }

    /// Everything the app knows about an entry, using Toggl's field names
    fun entryToJson(entry: TimeEntry) = JsonObject(
        mapOf(
            "id" to entry.id,
            "description" to entry.description,
            "start" to entry.startTime.toString(),
            "stop" to entry.endTime?.toString(),
            "project_id" to entry.projectId,
            "tags" to entry.tagNames?.let { JsonArray(it) },
            "at" to entry.lastUpdated?.toString(),
            "workspace_id" to entry.workspaceId,
            "billable" to entry.billable,
            "task_id" to entry.taskId
        )
    )

    fun projectToJson(project: Project) = JsonObject(
        mapOf(
            "id" to project.id,
            "name" to project.name,
            "color" to project.color,
            "active" to project.active,
            "client_name" to project.client
        )
    )

    fun presetsToJson(presets: List<Preset>): String = JsonArray(
        presets.map {
            JsonObject(
                mapOf(
                    "description" to it.description,
                    "project_id" to it.projectId,
                    "tags" to JsonArray(it.tagNames),
                    "billable" to it.billable,
                    "task_id" to it.taskId,
                    "workspace_id" to it.workspaceId
                )
            )
        }
    ).toJsonString()

    fun parsePresets(json: String): List<Preset> = parseList(json) {
        Preset(
            description = it.string("description").orEmpty(),
            projectId = it.number("project_id"),
            tagNames = (it["tags"] as? JsonArray<*>).orEmpty().filterIsInstance<String>(),
            billable = it.boolean("billable") ?: false,
            taskId = it.number("task_id"),
            workspaceId = it.number("workspace_id")?.toInt()
        )
    }

    /// Body for creating an entry
    fun createPayload(entry: TimeEntry, workspaceId: Int): String {
        val payload = JsonObject(
            mapOf(
                "created_with" to APP_IDENTIFIER,
                "workspace_id" to workspaceId,
                "description" to entry.description,
                "project_id" to entry.projectId,
                "tags" to JsonArray(entry.tagNames.orEmpty())
            ) + times(entry)
        )
        // Toggl asks clients not to send fields which may not be part of the user's plan
        if (entry.billable) payload["billable"] = true
        if (entry.taskId != null) payload["task_id"] = entry.taskId
        return payload.toJsonString()
    }

    /// Body for updating an entry with only the fields that differ from `original`, so that changes made
    /// to other fields elsewhere are kept. Null if nothing changed
    fun updatePayload(entry: TimeEntry, original: TimeEntry?): String? {
        val changes = JsonObject()
        if (entry.description != original?.description) changes["description"] = entry.description
        if (original == null || entry.projectId != original.projectId) changes["project_id"] = entry.projectId
        if (entry.tagNames.orEmpty().toSet() != original?.tagNames.orEmpty().toSet()) {
            changes["tags"] = JsonArray(entry.tagNames.orEmpty())
        }
        if (entry.startTime != original?.startTime || entry.endTime != original?.endTime) {
            changes.putAll(times(entry))
        }
        return if (changes.isEmpty()) null else changes.toJsonString()
    }

    /// Toggl requires start + duration == stop, so work everything out from whole seconds.
    /// A negative duration marks a running entry
    private fun times(entry: TimeEntry): Map<String, Any?> {
        val start = entry.startTime.toWholeSeconds()
        val stop = entry.endTime?.toWholeSeconds()
            ?: return mapOf("start" to start.toString(), "duration" to -1)
        return mapOf(
            "start" to start.toString(),
            "stop" to stop.toString(),
            "duration" to Duration.between(start, stop).seconds
        )
    }

    private fun entryFrom(json: JsonObject): TimeEntry? {
        val start = instantFrom(json.string("start")) ?: return null
        val duration = json.number("duration")
        return TimeEntry(
            id = json.number("id"),
            description = json.string("description").orEmpty(),
            startTime = start,
            // An entry can be finished without having a stop time, in which case only its duration is set
            endTime = instantFrom(json.string("stop"))
                ?: duration?.takeIf { it >= 0 }?.let { start.plusSeconds(it) },
            projectId = json.number("project_id"),
            tagNames = (json["tags"] as? JsonArray<*>)?.filterIsInstance<String>(),
            lastUpdated = instantFrom(json.string("at")),
            // `wid` is the legacy name of `workspace_id`
            workspaceId = (json.number("workspace_id") ?: json.number("wid"))?.toInt(),
            billable = json.boolean("billable") ?: false,
            taskId = json.number("task_id")
        )
    }

    private fun projectFrom(json: JsonObject): Project? {
        return Project(
            id = json.number("id") ?: return null,
            name = json.string("name") ?: return null,
            color = json.string("color") ?: DEFAULT_PROJECT_COLOR,
            active = json.boolean("active") ?: true,
            client = json.string("client_name")?.ifBlank { null }
        )
    }

    private fun tagFrom(json: JsonObject): TogglTag? {
        return TogglTag(
            id = json.number("id") ?: return null,
            name = json.string("name") ?: return null,
            workspaceId = json.number("workspace_id")?.toInt() ?: return null
        )
    }

    private fun <T : Any> parseList(json: String, map: (JsonObject) -> T?): List<T> =
        listFrom(parse(json), map)

    /// Skip records that can't be read instead of rejecting all of them
    private fun <T : Any> listFrom(array: Any?, map: (JsonObject) -> T?): List<T> {
        return (array as? JsonArray<*>).orEmpty().mapNotNull { item ->
            try {
                (item as? JsonObject)?.let(map)
            } catch (err: ClassCastException) {
                Log.e(TAG, "Skipped a record with an unexpected field type", err)
                null
            }
        }
    }

    private fun parse(json: String): Any? {
        val text = json.trim()
        if (text.isEmpty() || text == "null") return null
        return Parser.default().parse(StringBuilder(text))
    }

    private fun JsonObject.number(key: String): Long? = (this[key] as? Number)?.toLong()
}
