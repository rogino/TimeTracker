package com.rioogino.timetracker

import com.beust.klaxon.JsonArray
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TogglJson
import com.rioogino.timetracker.model.UnconfirmedEntry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.time.Instant
import java.util.Collections
import kotlin.concurrent.thread

class ApiRequestTest {
    private val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val server = ServerSocket(0)
    private val start = Instant.parse("2026-12-25T10:00:00Z")
    private val running = TimeEntry(id = 11, description = "a", startTime = start, workspaceId = 2)
    private val runningJson = """{"id":11,"description":"a","start":"2026-12-25T10:00:00Z","stop":null,"workspace_id":2}"""
    private val stoppedJson = """{"id":11,"description":"a","start":"2026-12-25T10:00:00Z","stop":"2026-12-25T11:00:00Z","workspace_id":2}"""

    private val api = ApiRequest("http://127.0.0.1:${server.localPort}/api/v9/".toHttpUrl()).apply {
        apiKey = "token"
        defaultWorkspaceId = 1
    }

    @After
    fun tearDown() = server.close()

    /// Reply to each request, then close its connection. `missingBytes` cuts the end off the body
    private fun serve(missingBytes: Int = 0, reply: (String) -> Pair<Int, String>) {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use {
                    val reader = it.getInputStream().bufferedReader()
                    val line = reader.readLine() ?: return@use
                    val headers = generateSequence { reader.readLine()?.ifEmpty { null } }.toList()
                    val length = headers.firstOrNull { h -> h.startsWith("Content-Length", true) }
                        ?.substringAfter(":")?.trim()?.toInt() ?: 0
                    repeat(length) { reader.read() }
                    val request = line.removeSuffix(" HTTP/1.1").replace("/api/v9/", "")
                    requests.add(request)
                    val (code, body) = reply(request)
                    val head = "HTTP/1.1 $code X\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n"
                    it.getOutputStream().write((head + body.dropLast(missingBytes)).toByteArray())
                }
            }
        }
    }

    private fun <T> call(block: suspend () -> T): T = runBlocking { withTimeout(5000) { block() } }

    @Test
    fun archivedProjectsAreIncluded() {
        serve { 200 to """[{"id":1,"name":"a","color":"#ff0000","active":true},{"id":2,"name":"b","color":"#00ff00","active":false}]""" }
        val projects = call { api.getProjects() }
        assertTrue("active=both" in requests.single())
        assertEquals(listOf(true, false), projects.map { it.active })
        // They are also kept in the cache
        assertEquals(projects, projects.map { TogglJson.projectToJson(it) }.let { TogglJson.projectsFrom(JsonArray(it)) })
    }

    @Test
    fun connectionLostInsideResponseIsReported() {
        serve(missingBytes = 10) { 200 to runningJson }
        assertThrows(ConnectionLostException::class.java) { call { api.newTimeEntry(running) } }
    }

    @Test
    fun creatingIsNotRepeatedWhenAReusedConnectionFails() {
        var posts = 0
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use {
                    val reader = it.getInputStream().bufferedReader()
                    while (true) {
                        val request = reader.readLine() ?: break
                        while (!reader.readLine().isNullOrEmpty()) Unit
                        if (request.startsWith("POST")) {
                            posts += 1
                            break
                        }
                        it.getOutputStream().write("HTTP/1.1 200 X\r\nContent-Length: 2\r\n\r\n[]".toByteArray())
                    }
                }
            }
        }
        call { api.getTimeEntries(start, start.plusSeconds(60)) }
        assertThrows(ConnectionLostException::class.java) { call { api.newTimeEntry(running) } }
        assertEquals(1, posts)
    }

    @Test
    fun lostEntryIsNotConfusedWithExistingOnes() {
        serve { 200 to "[${runningJson.replace("11", "10")}, $runningJson]" }
        assertEquals(11L, call { api.findCreatedEntry(UnconfirmedEntry(running, setOf(10L), replaces = null)) }?.id)
        assertEquals(null, call { api.findCreatedEntry(UnconfirmedEntry(running, setOf(10L, 11L), replaces = null)) })
    }

    @Test
    fun changesGoToTheWorkspaceOfTheEntry() {
        serve { 200 to runningJson }
        call { api.updateTimeEntry(running.copy(description = "b"), running) }
        call { api.deleteEntry(running) }
        assertEquals(listOf("PUT workspaces/2/time_entries/11", "DELETE workspaces/2/time_entries/11"), requests)
    }

    @Test
    fun nothingIsSentIfNothingChanged() {
        assertEquals(null, call { api.updateTimeEntry(running, running) })
        assertTrue(requests.isEmpty())
    }

    @Test
    fun stoppingKeepsAnEarlierStopTime() {
        serve { if (it.startsWith("PATCH")) 409 to "already stopped" else 200 to stoppedJson }
        val stopped = call { api.stopTimeEntry(running) }
        assertEquals(start.plusSeconds(3600), stopped.endTime)
        assertEquals(listOf("PATCH workspaces/2/time_entries/11/stop", "GET me/time_entries/11"), requests)
    }

    @Test
    fun deletingAMissingEntrySucceeds() {
        serve { 404 to "not found" }
        call { api.deleteEntry(running) }
    }

    @Test
    fun entriesAreRequestedByExactTime() {
        serve { 200 to "[$runningJson]" }
        assertEquals(1, call { api.getTimeEntries(start, start.plusSeconds(60)) }.size)
        assertEquals(
            "GET me/time_entries?start_date=2026-12-25T10%3A00%3A00Z&end_date=2026-12-25T10%3A01%3A00Z",
            requests.single()
        )
    }
}
