package com.rioogino.timetracker.model

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.beust.klaxon.JsonArray
import com.beust.klaxon.JsonObject
import com.rioogino.timetracker.minusDays
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant

private const val TAG = "ModelCache"
private const val MAX_ENTRY_AGE_DAYS = 14L

/// Copy of the model on disk, so that there is something to show before the first response or when offline
class ModelCache(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "model.json"))

    // Runs writes in order, and finishes them even if the app is being closed
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    suspend fun readInto(model: GodModel) {
        val root = withContext(Dispatchers.IO) {
            try {
                TogglJson.parseObject(file.readFully().decodeToString())
            } catch (err: IOException) {
                null // Nothing saved yet
            } catch (err: RuntimeException) {
                Log.e(TAG, "Could not parse the saved model", err)
                null
            }
        } ?: return
        if (model.timeEntries.isNotEmpty()) return

        model.setEntries(TogglJson.entriesFrom(root["entries"]))
        model.setProjects(TogglJson.projectsFrom(root["projects"]))
        model.setTags((root["tags"] as? JsonArray<*>).orEmpty().filterIsInstance<String>())
        model.lastUpdated = TogglJson.instantFrom(root["last_updated"] as? String)
        model.projectsLastUpdated = TogglJson.instantFrom(root["projects_last_updated"] as? String)
    }

    fun write(model: GodModel) {
        val oldest = Instant.now().minusDays(MAX_ENTRY_AGE_DAYS)
        val entries = model.timeEntries.filter { it.startTime > oldest || it.isOngoing }
        val projects = model.projects.values.toList()
        val tags = model.tags.toList()
        val lastUpdated = model.lastUpdated?.toString()
        val projectsLastUpdated = model.projectsLastUpdated?.toString()

        scope.launch {
            val json = JsonObject(
                mapOf(
                    "entries" to JsonArray(entries.map(TogglJson::entryToJson)),
                    "projects" to JsonArray(projects.map(TogglJson::projectToJson)),
                    "tags" to JsonArray(tags),
                    "last_updated" to lastUpdated,
                    "projects_last_updated" to projectsLastUpdated
                )
            ).toJsonString()
            try {
                val stream = file.startWrite()
                try {
                    stream.write(json.toByteArray())
                    file.finishWrite(stream)
                } catch (err: IOException) {
                    file.failWrite(stream)
                    throw err
                }
            } catch (err: IOException) {
                Log.e(TAG, "Could not save the model", err)
            }
        }
    }

    fun clear() {
        scope.launch { file.delete() }
    }
}
