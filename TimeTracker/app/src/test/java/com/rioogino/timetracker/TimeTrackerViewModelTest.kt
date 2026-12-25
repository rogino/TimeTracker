package com.rioogino.timetracker

import android.app.Application
import android.content.Context
import android.os.Looper
import com.rioogino.timetracker.FakeToggl.Failure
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
        vm.continueEditedEntry()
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
}
