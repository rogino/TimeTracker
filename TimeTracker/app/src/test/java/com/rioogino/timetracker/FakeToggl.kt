package com.rioogino.timetracker

import com.beust.klaxon.JsonArray
import com.beust.klaxon.JsonObject
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TogglJson
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.ServerSocket
import java.time.Instant
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/// Keeps entries in memory and handles the same requests as Toggl
class FakeToggl : AutoCloseable {
    enum class Failure {
        /// The request is carried out, but the connection is closed instead of replying
        LOSE_REPLY,

        /// The request is not carried out
        REFUSE
    }

    private val server = ServerSocket(0)
    private var nextId = 100L

    val url: HttpUrl = "http://127.0.0.1:${server.localPort}/api/v9/".toHttpUrl()
    val entries = ConcurrentHashMap<Long, TimeEntry>()
    val projects = ConcurrentHashMap<Long, Project>()

    /// Such as `POST` or `GET me/time_entries`
    val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /// Called with each request before it is carried out
    @Volatile
    var failure: (String) -> Failure? = { null }

    @Volatile
    var beforeReply: (String) -> Unit = {}

    val running get() = entries.values.filter { it.isOngoing }

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use {
                        val reader = it.getInputStream().bufferedReader()
                        val (method, path) = (reader.readLine() ?: return@use).split(" ")
                        val headers = generateSequence { reader.readLine()?.ifEmpty { null } }.toList()
                        val length = headers.firstOrNull { h -> h.startsWith("Content-Length", true) }
                            ?.substringAfter(":")?.trim()?.toInt() ?: 0
                        val body = CharArray(length) { reader.read().toChar() }.concatToString()

                        val request = "$method ${path.removePrefix("/api/v9/")}"
                        requests.add(request)
                        val failure = failure(request)
                        val (code, reply) = if (failure == Failure.REFUSE) 400 to "refused"
                            else synchronized(this) { handle(method, url.resolve(path)!!, body) }
                        beforeReply(request)
                        if (failure == Failure.LOSE_REPLY) return@use
                        val bytes = reply.toByteArray()
                        val head = "HTTP/1.1 $code X\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(head.toByteArray() + bytes)
                    }
                }
            }
        }
    }

    override fun close() = server.close()

    fun add(entry: TimeEntry): TimeEntry {
        val saved = entry.copy(id = entry.id ?: nextId++, workspaceId = 1, tagNames = entry.tagNames.orEmpty(), lastUpdated = Instant.now())
        // Only one entry can be running
        if (saved.isOngoing) running.filter { it.id != saved.id }.forEach { entries[it.id!!] = it.copy(endTime = saved.startTime) }
        entries[saved.id!!] = saved
        return saved
    }

    private fun handle(method: String, url: HttpUrl, body: String): Pair<Int, String> {
        val id = url.pathSegments.firstNotNullOfOrNull { it.toLongOrNull()?.takeIf { id -> id >= 10 } }
        val entry = id?.let(entries::get)
        fun ok(entry: TimeEntry) = 200 to TogglJson.entryToJson(entry).toJsonString()

        if ("projects" in url.pathSegments) {
            if (method == "PUT") projects.computeIfPresent(id!!) { _, project ->
                project.copy(active = TogglJson.parseObject(body)!!.boolean("active")!!)
            }
            val found = projects.values.map(TogglJson::projectToJson)
            return 200 to if (id == null) JsonArray(found).toJsonString() else found.single { it["id"] == id }.toJsonString()
        }
        return when {
            method == "GET" && "time_entries" in url.pathSegments && id == null -> {
                val from = Instant.parse(url.queryParameter("start_date"))
                val until = Instant.parse(url.queryParameter("end_date"))
                val found = entries.values.filter { it.startTime >= from && it.startTime < until }
                200 to JsonArray(found.map(TogglJson::entryToJson)).toJsonString()
            }
            method == "GET" && id == null -> 200 to "[]"
            method == "POST" -> ok(add(TogglJson.parseEntry(JsonObject(TogglJson.parseObject(body)!! + ("id" to 0L)).toJsonString())!!.copy(id = null)))
            entry == null -> 404 to "not found"
            method == "GET" -> ok(entry)
            method == "DELETE" -> 200 to "".also { entries.remove(id) }
            method == "PATCH" -> if (entry.isOngoing) ok(add(entry.copy(endTime = Instant.now()))) else 409 to "already stopped"
            method == "PUT" -> {
                val changed = JsonObject(TogglJson.entryToJson(entry) + TogglJson.parseObject(body)!!)
                ok(add(TogglJson.parseEntry(changed.toJsonString())!!))
            }
            else -> 400 to "unknown request"
        }
    }
}
