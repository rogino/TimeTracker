package com.rioogino.timetracker

import android.app.Application
import android.content.Context
import android.os.Looper
import com.rioogino.timetracker.FakeToggl.Failure
import com.rioogino.timetracker.model.Preset
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.toWholeSeconds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Instant
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
class TimeTrackerViewModelTest {
    private val toggl = FakeToggl()
    private val application: Application = RuntimeEnvironment.getApplication()
    private val now = Instant.now().toWholeSeconds()
    private val finished = toggl.add(
        TimeEntry(description = "Writing ", startTime = now.minusSeconds(3600), endTime = now.minusSeconds(600))
    )
    private lateinit var vm: TimeTrackerViewModel

    @Before
    fun setUp() {
        val preferences = PreferenceWrapper(application.getSharedPreferences("test", Context.MODE_PRIVATE))
        preferences.saveCredentials("token", 1)
        vm = TimeTrackerViewModel(application, preferences, ApiRequest(toggl.url))
        refresh()
        assertEquals(1, vm.model.timeEntries.size)
    }

    @After
    fun tearDown() {
        vm.logout()
        toggl.close()
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out. Requests: ${toggl.requests}" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
    }

    private fun waitUntilIdle() = waitUntil { !vm.isUpdatingEntry && !vm.isSaving && !vm.isRefreshing && !vm.isLoadingOlder }

    private fun refresh() {
        vm.refresh()
        waitUntilIdle()
    }

    /// Lose the replies to requests to create entries, and optionally refuse to look for them afterwards
    private fun loseCreateReplies(lookupFails: Boolean) {
        toggl.failure = {
            when {
                it.startsWith("POST") -> Failure.LOSE_REPLY
                lookupFails && it.startsWith("GET") -> Failure.REFUSE
                else -> null
            }
        }
    }

    private fun assertContinued() {
        val copy = toggl.entries.values.single()
        assertTrue(copy.isOngoing)
        assertEquals(finished.startTime, copy.startTime)
        assertEquals(listOf(copy.id), vm.model.timeEntries.map { it.id })
        assertNull(vm.undeletedOriginal)
    }

    @Test
    fun continuingFinishesWhenTheReplyIsLost() {
        loseCreateReplies(lookupFails = false)
        vm.continueEntry(finished)
        waitUntilIdle()
        assertContinued()
    }

    @Test
    fun asksToDeleteTheOriginalIfItsCopyTurnsUpLater() {
        loseCreateReplies(lookupFails = true)
        vm.continueEntry(finished)
        waitUntilIdle()
        assertEquals(2, toggl.entries.size)

        toggl.failure = { null }
        refresh()
        assertEquals(finished.id, vm.undeletedOriginal?.id)

        vm.deleteUndeletedOriginal()
        waitUntilIdle()
        assertContinued()
    }

    @Test
    fun asksToDeleteTheOriginalAfterLeavingTheEditPage() {
        loseCreateReplies(lookupFails = true)
        vm.startEditing(finished)
        vm.model.currentlyEditedEntry.endTime = null
        vm.saveEditedEntry()
        waitUntilIdle()
        assertFalse(vm.isEditFinished)

        // It may still be tried again, so refreshing doesn't resolve it yet
        toggl.failure = { null }
        refresh()
        assertNull(vm.undeletedOriginal)

        vm.stopEditing()
        waitUntil { vm.undeletedOriginal != null }
        assertEquals(finished.id, vm.undeletedOriginal?.id)
    }

    @Test
    fun asksToDeleteTheOriginalIfDeletingItFails() {
        toggl.failure = { if (it.startsWith("DELETE")) Failure.REFUSE else null }
        vm.continueEntry(finished)
        waitUntilIdle()
        assertEquals(2, toggl.entries.size)
        assertEquals(finished.id, vm.undeletedOriginal?.id)

        vm.deleteUndeletedOriginal()
        waitUntilIdle()
        assertNotNull(vm.undeletedOriginal)

        toggl.failure = { null }
        vm.deleteUndeletedOriginal()
        waitUntilIdle()
        assertContinued()
    }

    @Test
    fun doesNotAskIfNothingWasCreated() {
        toggl.failure = { if (it.startsWith("POST")) Failure.REFUSE else null }
        vm.continueEntry(finished)
        waitUntilIdle()
        refresh()
        assertNull(vm.undeletedOriginal)
        assertEquals(listOf(finished.id), toggl.entries.keys.toList())
    }

    @Test
    fun savingAgainAfterALostReplyCreatesOneEntry() {
        loseCreateReplies(lookupFails = true)
        vm.startEditing(TimeEntry(description = "New", startTime = now.minusSeconds(60)))
        vm.saveEditedEntry()
        waitUntilIdle()
        assertFalse(vm.isEditFinished)

        toggl.failure = { null }
        vm.model.currentlyEditedEntry.description = "New, changed"
        vm.saveEditedEntry()
        waitUntilIdle()
        assertTrue(vm.isEditFinished)
        assertEquals("New, changed", toggl.running.single().description)
        assertEquals(2, toggl.entries.size)
    }

    @Test
    fun savingAnUnchangedEntryKeepsWhatIsInTheList() {
        val running = toggl.add(TimeEntry(startTime = now.minusSeconds(60)))
        refresh()
        vm.stopEntry(running)
        vm.startEditing(running)
        waitUntil { !vm.isUpdatingEntry }
        vm.saveEditedEntry()
        waitUntilIdle()
        assertTrue(vm.isEditFinished)
        assertNull(vm.model.currentEntry)
    }

    @Test
    fun stoppingAnEntryDeletedElsewhereRemovesIt() {
        val running = toggl.add(TimeEntry(startTime = now.minusSeconds(60)))
        refresh()
        toggl.entries.remove(running.id)
        // Recently saved entries are kept, as Toggl's list may not contain them yet
        vm.model.addOrUpdate(running.copy(lastUpdated = now.minusSeconds(120)))
        vm.stopEntry(running)
        waitUntilIdle()
        waitUntil { vm.model.currentEntry == null }
    }

    @Test
    fun recentlySavedEntryIsKeptIfTogglsListIsBehind() {
        vm.startEditing(TimeEntry(description = "New", startTime = now.minusSeconds(60)))
        vm.saveEditedEntry()
        waitUntilIdle()
        toggl.entries.remove(vm.model.currentEntry!!.id)
        refresh()
        assertEquals("New", vm.model.currentEntry?.description)
    }

    @Test
    fun refreshesAgainIfTheListBecameOutdatedDuringARefresh() {
        toggl.add(TimeEntry(description = "Old timer", startTime = now.minusSeconds(120)))
        refresh()

        // Start another entry while a refresh is waiting for a reply from before it was created
        val replied = CountDownLatch(1)
        val requested = CountDownLatch(1)
        toggl.beforeReply = {
            if (it.startsWith("GET me/time_entries") && requested.count > 0) {
                requested.countDown()
                replied.await()
            }
        }
        vm.refresh()
        waitUntil { requested.count == 0L }
        vm.startEditing(TimeEntry(description = "New timer", startTime = now))
        vm.saveEditedEntry()
        waitUntil { vm.isEditFinished }
        assertEquals(2, vm.model.timeEntries.count { it.isOngoing })

        replied.countDown()
        waitUntilIdle()
        assertEquals("New timer", vm.model.timeEntries.single { it.isOngoing }.description)
    }

    private val preset = Preset("Meeting", projectId = 5, tagNames = listOf("a", "b"))

    private fun undo() {
        vm.message!!.actions.first().run()
        waitUntilIdle()
    }

    /// Start something that has been running for ten minutes, as `finished` stopped then
    private fun startFromLastStop(): TimeEntry {
        vm.requestStart(Preset("Reading"), fromLastStop = true)
        waitUntilIdle()
        return toggl.running.single()
    }

    @Test
    fun startsAPresetNowOrFromTheLastStop() {
        vm.requestStart(preset)
        assertEquals("Meeting", vm.startingEntry?.description)
        waitUntilIdle()
        assertNull(vm.startingEntry)
        val started = toggl.running.single()
        assertEquals(preset, Preset(started).copy(workspaceId = null))
        assertTrue(started.startTime >= now)

        // The message offers the other time, and then the first one again
        vm.message!!.actions[1].run()
        waitUntilIdle()
        assertEquals(finished.endTime, toggl.running.single().startTime)
        vm.message!!.actions[1].run()
        waitUntilIdle()
        assertEquals(started.startTime, toggl.running.single().startTime)

        undo()
        assertEquals(listOf(finished.id), toggl.entries.keys.toList())
        assertEquals(listOf(finished.id), vm.model.timeEntries.map { it.id })
    }

    @Test
    fun aFailedStartIsOpenedWithItsStartTime() {
        toggl.failure = { if (it.startsWith("POST")) Failure.REFUSE else null }
        vm.requestStart(preset, fromLastStop = true)
        waitUntilIdle()
        assertTrue(vm.canReopenFailedEdit)

        vm.reopenFailedEdit()
        assertEquals("Meeting", vm.model.currentlyEditedEntry.description)
        assertEquals(finished.endTime, vm.model.currentlyEditedEntry.startTime)

        toggl.failure = { null }
        vm.saveEditedEntry()
        waitUntilIdle()
        assertTrue(vm.isEditFinished)
        assertEquals(finished.endTime, toggl.running.single().startTime)
    }

    @Test
    fun asksBeforeStartingWhileSomethingIsRunning() {
        startFromLastStop()
        val requests = toggl.requests.size
        vm.requestStart(preset)
        assertEquals(preset, vm.switchingTo)
        vm.cancelSwitching()
        assertNull(vm.switchingTo)
        assertEquals(requests, toggl.requests.size)
    }

    @Test
    fun switchingEarlierDoesNotCountTheTimeTwice() {
        val running = startFromLastStop()
        val switchTime = now.minusSeconds(300)
        vm.switchTo(preset, switchTime)
        waitUntilIdle()
        assertEquals(switchTime, toggl.entries[running.id]?.endTime)
        assertEquals(switchTime, toggl.running.single().startTime)
        assertEquals("Meeting", toggl.running.single().description)
        assertEquals(3, vm.model.timeEntries.size)

        undo()
        assertEquals("Reading", toggl.running.single().description)
        assertEquals(running.startTime, toggl.running.single().startTime)
        assertEquals(2, toggl.entries.size)
        assertEquals(toggl.entries.keys, vm.model.timeEntries.map { it.id }.toSet())
    }

    @Test
    fun switchingChangesNothingIfStoppingFails() {
        val running = startFromLastStop()
        toggl.failure = { if (it.startsWith("PUT")) Failure.REFUSE else null }
        vm.switchTo(preset, now.minusSeconds(300))
        waitUntilIdle()
        assertEquals(running, toggl.running.single())
        assertFalse(vm.canReopenFailedEdit)
    }

    @Test
    fun aFailedSwitchKeepsWhatWasToBeStarted() {
        val running = startFromLastStop()
        toggl.failure = { if (it.startsWith("POST")) Failure.REFUSE else null }
        vm.switchTo(preset, now.minusSeconds(300))
        waitUntilIdle()
        assertEquals(now.minusSeconds(300), toggl.entries[running.id]?.endTime)
        assertTrue(vm.canReopenFailedEdit)
        vm.reopenFailedEdit()
        assertEquals("Meeting", vm.model.currentlyEditedEntry.description)
        assertEquals(now.minusSeconds(300), vm.model.currentlyEditedEntry.startTime)
    }

    @Test
    fun changesWhatTheRunningEntryIsFor() {
        val running = startFromLastStop()
        vm.changeRunningEntryTo(preset)
        waitUntilIdle()
        val changed = toggl.running.single()
        assertEquals(running.id, changed.id)
        assertEquals(running.startTime, changed.startTime)
        assertEquals(preset, Preset(changed).copy(workspaceId = null))

        undo()
        assertEquals(Preset(running), Preset(toggl.running.single()))
    }

    @Test
    fun undoesStopping() {
        val running = startFromLastStop()
        vm.stopEntry(vm.model.currentEntry!!)
        waitUntilIdle()
        assertTrue(toggl.running.isEmpty())

        undo()
        assertEquals(running.startTime, toggl.running.single().startTime)
        assertEquals(2, toggl.entries.size)
    }

    @Test
    fun undoesDeletingFromTheEditPage() {
        vm.startEditing(finished)
        vm.deleteEditedEntry()
        waitUntilIdle()
        assertTrue(vm.isEditFinished)
        assertTrue(toggl.entries.isEmpty())

        vm.stopEditing()
        undo()
        val restored = toggl.entries.values.single()
        assertEquals(finished.copy(id = null, lastUpdated = null), restored.copy(id = null, lastUpdated = null))
    }

    @Test
    fun fillingInWhileSomethingRunsIsForTheBreakBeforeIt() {
        vm.requestStart(Preset("Reading"))
        waitUntilIdle()
        val filledIn = vm.newEntry(preset)
        assertEquals(finished.endTime, filledIn.startTime)
        assertEquals(toggl.running.single().startTime, filledIn.endTime)
    }

    @Test
    fun undoesContinuing() {
        vm.continueEntry(finished)
        waitUntilIdle()
        assertContinued()
        undo()
        assertEquals(finished.endTime, toggl.entries.values.single().endTime)
    }

    @Test
    fun archivesAndRestoresAProject() {
        val project = Project(50, "Thesis", "#ff0000", client = "University")
        toggl.projects[50] = project
        vm.refresh(includeProjects = true)
        waitUntilIdle()

        fun setActive(active: Boolean) {
            vm.setProjectActive(vm.model.projects[50]!!, active)
            waitUntil { vm.updatingProjects.isEmpty() }
        }
        setActive(false)
        assertEquals(project.copy(active = false), toggl.projects[50])
        assertEquals(project.copy(active = false), vm.model.projects[50])

        toggl.failure = { Failure.REFUSE }
        setActive(true)
        assertFalse(vm.model.projects[50]!!.active)
        toggl.failure = { null }
        setActive(true)
        assertTrue(vm.model.projects[50]!!.active)
    }

    @Test
    fun hiddenTagsAreRemembered() {
        vm.setTagHidden("old", true)
        vm.setTagHidden("older", true)
        vm.setTagHidden("old", false)
        val preferences = vm.preferences
        assertEquals(setOf("older"), preferences.getHiddenTags(1))
        assertEquals(setOf("older"), TimeTrackerViewModel(application, preferences, ApiRequest(toggl.url)).hiddenTags)
    }

    @Test
    fun presetsAreKeptAfterLoggingOut() {
        val others = listOf(Preset("One"), Preset("Two"))
        (others + preset).forEach { vm.addPreset(it) }
        vm.addPreset(preset.copy(tagNames = emptyList()))
        assertEquals(others + preset, vm.presets.toList())

        vm.movePreset(2, 0)
        vm.removePreset(others[0], offerUndo = true)
        assertEquals(listOf(preset, others[1]), vm.presets.toList())
        vm.message!!.actions.single().run()
        val expected = listOf(preset) + others
        assertEquals(expected, vm.presets.toList())

        vm.logout()
        assertTrue(vm.presets.isEmpty())
        vm.preferences.saveCredentials("token", 1)
        assertEquals(expected, vm.preferences.getPresets(1))
        assertTrue(vm.preferences.getPresets(2).isEmpty())
    }
}
