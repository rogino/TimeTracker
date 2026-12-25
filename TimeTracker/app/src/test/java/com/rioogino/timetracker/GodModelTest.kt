package com.rioogino.timetracker

import com.rioogino.timetracker.model.GodModel
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.toWholeSeconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class GodModelTest {
    private val now = Instant.now().toWholeSeconds()
    private fun hoursAgo(hours: Long) = now.minusSeconds(hours * 3600)

    /// An hour-long entry
    private fun entry(id: Long, startedHoursAgo: Long, description: String = "") = TimeEntry(
        id = id, description = description, startTime = hoursAgo(startedHoursAgo),
        endTime = hoursAgo(startedHoursAgo - 1), lastUpdated = hoursAgo(startedHoursAgo - 1)
    )

    private fun GodModel.merge(vararg fetched: TimeEntry, knownIds: Set<Long?> = timeEntries.map { it.id }.toSet()) =
        mergeEntries(fetched.toList(), hoursAgo(100), now, knownIds)

    private val GodModel.ids get() = timeEntries.map { it.id }

    @Test
    fun entriesDeletedElsewhereAreRemoved() {
        val model = GodModel(timeEntries = listOf(entry(1, 5), entry(2, 10), entry(3, 200)))
        model.merge(entry(1, 5))
        // 3 is outside the fetched range, so nothing is known about it
        assertEquals(listOf(1L, 3L), model.ids)
    }

    @Test
    fun changesMadeDuringARequestAreKept() {
        val model = GodModel(timeEntries = listOf(entry(1, 5), entry(2, 10)))
        val knownIds: Set<Long?> = model.ids.toSet()
        model.addOrUpdate(entry(3, 2))
        model.addOrUpdate(entry(1, 5, "new").copy(lastUpdated = now))
        model.deleteEntry(2)

        model.merge(entry(1, 5, "old"), entry(2, 10), knownIds = knownIds)
        assertEquals(listOf(3L, 1L), model.ids)
        assertEquals("new", model.timeEntries.last().description)
    }

    @Test
    fun runningEntryIsFoundEvenIfItDidNotStartLast() {
        val running = entry(1, 5).copy(endTime = null)
        assertEquals(running, GodModel(timeEntries = listOf(running, entry(2, 2))).currentEntry)
    }

    @Test
    fun refreshKeepsUnsavedChanges() {
        val model = GodModel(timeEntries = listOf(entry(1, 5)))
        model.startEditing(entry(1, 5))
        model.currentlyEditedEntry.description = "typing"
        model.merge(entry(1, 5, "from server").copy(lastUpdated = now))
        assertEquals("typing", model.currentlyEditedEntry.description)
    }

    @Test
    fun refreshUpdatesAnUntouchedForm() {
        val model = GodModel(timeEntries = listOf(entry(1, 5)))
        model.startEditing(entry(1, 5))
        model.merge(entry(1, 5, "from server").copy(lastUpdated = now))
        assertEquals("from server", model.currentlyEditedEntry.description)
    }

    @Test
    fun lastStopTime() {
        val model = GodModel(timeEntries = listOf(entry(1, 3), entry(2, 10)))
        assertEquals(hoursAgo(2), model.lastEntryStopTime())
        assertEquals(hoursAgo(9), model.lastEntryStopTime(1))
        assertNull(model.lastEntryStopTime(2))
        assertNull(GodModel(timeEntries = listOf(entry(1, 50))).lastEntryStopTime())
    }

    @Test
    fun onlyChangesMadeByTheUserAreUnsaved() {
        val model = GodModel()
        val draft = TimeEntry(description = "a", tagNames = listOf("z", "b"))
        for (entry in listOf(draft, draft.copy(id = 1), draft.copy(tagNames = null))) {
            model.startEditing(entry)
            assertEquals(false, model.hasUnsavedChanges)
            model.currentlyEditedEntry.description = "b"
            assertEquals(true, model.hasUnsavedChanges)
        }
        // Restored after the app was closed
        model.resumeEditing(draft, original = null)
        assertEquals(true, model.hasUnsavedChanges)
    }
}
