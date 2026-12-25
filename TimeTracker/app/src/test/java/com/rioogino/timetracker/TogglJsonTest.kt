package com.rioogino.timetracker

import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TogglJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TogglJsonTest {
    private val start = Instant.parse("2026-12-25T10:00:00Z")
    private val finished = TimeEntry(
        id = 1, description = "a", startTime = start, endTime = start.plusSeconds(60),
        projectId = 5, tagNames = listOf("x"), workspaceId = 7
    )

    private fun fields(json: String) = TogglJson.parseObject(json)!!

    @Test
    fun readsEntryWithNullsAndOffsets() {
        val entry = TogglJson.parseEntry(
            """{"id":4100000322,"description":null,"start":"2026-12-25T23:00:00+13:00","stop":null,
               "tags":null,"project_id":null,"duration":-1,"workspace_id":7,"at":"2026-12-25T10:00:01.5Z"}"""
        )!!
        assertEquals(4100000322, entry.id)
        assertEquals("", entry.description)
        assertEquals(start, entry.startTime)
        assertTrue(entry.isOngoing)
        assertEquals(7, entry.workspaceId)
    }

    @Test
    fun entryWithDurationButNoStopIsFinished() {
        val entry = TogglJson.parseEntry("""{"id":1,"start":"2026-12-25T10:00:00Z","stop":null,"duration":90}""")!!
        assertEquals(start.plusSeconds(90), entry.endTime)
    }

    @Test
    fun clientIsShownIfAnotherProjectHasTheSameName() {
        val json = """[{"id":1,"name":"isg","client_name":"A"},{"id":2,"name":"isg","client_name":null},
            {"id":3,"name":"Other","client_name":"A"},{"id":4,"name":"Other","client_name":"B","active":false}]"""
        val projects = TogglJson.parseProjects(json).associateBy { it.id }
        assertEquals(listOf("isg · A", "isg", "Other", "Other · B"), projects.values.map { it.nameAmong(projects) })
        assertEquals(projects[1], TogglJson.parseProject(TogglJson.projectToJson(projects[1]!!).toJsonString()))
    }

    @Test
    fun oneBadRecordDoesNotHideTheOthers() {
        val entries = TogglJson.parseEntries(
            """[{"id":1,"start":"2026-12-25T10:00:00Z"},{"id":2},{"id":3,"start":5},{"id":4,"start":"2026-12-25T11:00:00Z","wid":9}]"""
        )
        assertEquals(listOf(1L, 4L), entries.map { it.id })
        assertEquals(9, entries.last().workspaceId)
    }

    @Test
    fun nullInsteadOfListIsEmpty() {
        assertTrue(TogglJson.parseEntries("null").isEmpty())
        assertTrue(TogglJson.parseTags("null").isEmpty())
        assertNull(TogglJson.parseEntry("null"))
    }

    @Test
    fun startStopAndDurationAlwaysAgree() {
        // The stop's milliseconds are lower than the start's, so 0.711 seconds pass but the second changes
        val payload = fields(
            TogglJson.createPayload(
                TimeEntry(
                    startTime = Instant.parse("2026-12-25T10:00:07.800Z"),
                    endTime = Instant.parse("2026-12-25T10:00:08.511Z")
                ), 7
            )
        )
        assertEquals("2026-12-25T10:00:07Z", payload["start"])
        assertEquals("2026-12-25T10:00:08Z", payload["stop"])
        assertEquals(1, payload["duration"])
    }

    @Test
    fun runningEntryHasNegativeDurationAndNoStop() {
        val payload = fields(TogglJson.createPayload(finished.copy(endTime = null), 7))
        assertEquals(-1, payload["duration"])
        assertTrue("stop" !in payload)
        assertEquals(7, payload["workspace_id"])
    }

    @Test
    fun updateContainsOnlyChanges() {
        assertNull(TogglJson.updatePayload(finished, finished))
        assertEquals(
            setOf("description"),
            fields(TogglJson.updatePayload(finished.copy(description = "b"), finished)!!).keys
        )
        assertEquals(
            setOf("start", "stop", "duration"),
            fields(TogglJson.updatePayload(finished.copy(endTime = start.plusSeconds(5)), finished)!!).keys
        )
        val removals = fields(TogglJson.updatePayload(finished.copy(projectId = null, tagNames = emptyList()), finished)!!)
        assertEquals(setOf("project_id", "tags"), removals.keys)
        assertNull(removals["project_id"])
    }

    @Test
    fun specialCharactersSurviveARoundTrip() {
        val entry = finished.copy(description = "\"quotes\" \\ 日本語 \n 🎉", billable = true, taskId = 3)
        assertEquals(entry, TogglJson.parseEntry(TogglJson.entryToJson(entry).toJsonString()))
    }
}
