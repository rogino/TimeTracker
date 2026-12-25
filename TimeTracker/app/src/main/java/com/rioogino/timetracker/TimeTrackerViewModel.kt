package com.rioogino.timetracker

import android.app.Application
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rioogino.timetracker.model.GodModel
import com.rioogino.timetracker.model.Me
import com.rioogino.timetracker.model.ModelCache
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TogglJson
import com.rioogino.timetracker.model.toWholeSeconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

private const val KEY_DRAFT = "draft"
private const val KEY_DRAFT_ORIGINAL = "draft_original"

private const val REFRESH_DAYS = 7L
private const val MAX_REFRESH_DAYS = 90L

/// Toggl allows 30 personal requests per hour, and each refresh uses at least one
private val STALE_AFTER = Duration.ofMinutes(3)
private val PROJECTS_STALE_AFTER = Duration.ofHours(1)

/// How far back to look for older entries before giving up, for when there are gaps between them
private val OLDER_ENTRIES_STEPS_DAYS = listOf(7L, 28L, 90L)

/// Holds the app's state and makes its requests, so that neither depend on which page is open
class TimeTrackerViewModel(application: Application) : AndroidViewModel(application) {
    val model = GodModel()
    val preferences = PreferenceWrapper(application)
    val apiRequest = ApiRequest().also {
        it.context = application
        it.quotaListener = model
        preferences.initApiRequest(it)
    }
    private val cache = ModelCache(application)
    private val restoringCache = viewModelScope.launch {
        if (apiRequest.authenticated) cache.readInto(model)
    }

    var isRefreshing by mutableStateOf(false)
        private set
    var isLoadingOlder by mutableStateOf(false)
        private set
    var loadingOlderFailed by mutableStateOf(false)
        private set
    private var reachedOldest by mutableStateOf(false)

    /// Entries have been fetched back to this time
    private var oldestFetched: Instant? = null

    /// If more entries should be loaded when the end of the list is reached
    val canLoadOlder: Boolean
        get() = !isRefreshing && !isLoadingOlder && !loadingOlderFailed && !reachedOldest

    /// An entry is being stopped or continued from the list
    var isUpdatingEntry by mutableStateOf(false)
        private set

    /// The entry on the edit page is being saved or deleted
    var isSaving by mutableStateOf(false)
        private set

    /// The entry on the edit page has been saved or deleted, so the page should close
    var isEditFinished by mutableStateOf(false)
        private set

    /// Changes with each entry that is opened, so that a slow request can't affect the next one
    private var editSession = 0

    /// A new entry which may have been created, although the response to the request was lost
    private var unconfirmedEntry: TimeEntry? = null

    fun onLogin(me: Me) {
        preferences.saveCredentials(me.apiToken, me.defaultWorkspaceId)
        refresh(includeProjects = true)
    }

    fun logout() {
        viewModelScope.coroutineContext.cancelChildren()
        apiRequest.clearCredentials()
        preferences.clearCredentials()
        cache.clear()
        model.clear()
        oldestFetched = null
        reachedOldest = false
        loadingOlderFailed = false
        isRefreshing = false
        isLoadingOlder = false
        isUpdatingEntry = false
        editSession += 1
        isSaving = false
    }

    fun saveCache() {
        if (apiRequest.authenticated && model.lastUpdated != null) cache.write(model)
    }

    fun refreshIfStale() {
        viewModelScope.launch {
            restoringCache.join()
            if (isOlderThan(model.lastUpdated, STALE_AFTER)) refresh()
        }
    }

    fun refresh(includeProjects: Boolean = false) {
        if (isRefreshing || !apiRequest.authenticated) return
        isRefreshing = true
        viewModelScope.launch {
            // One after another, as Toggl only allows about one request per second.
            // Each is independent, so that a failure does not discard the others
            val errors = listOfNotNull(
                attempt { fetchRecentEntries() },
                attempt {
                    if (includeProjects || isOlderThan(model.projectsLastUpdated, PROJECTS_STALE_AFTER)) {
                        model.setProjects(apiRequest.getProjects())
                        model.setTags(apiRequest.getStringTags())
                        model.projectsLastUpdated = Instant.now()
                    }
                }
            )
            isRefreshing = false
            errors.firstOrNull()?.let(::showError)
            // Don't automatically make more requests while they are failing
            loadingOlderFailed = errors.isNotEmpty()
            if (errors.isEmpty() && model.timeEntries.isEmpty()) loadOlder()
        }
    }

    fun loadOlder() {
        if (isRefreshing || isLoadingOlder || reachedOldest || !apiRequest.authenticated) return
        isLoadingOlder = true
        loadingOlderFailed = false
        viewModelScope.launch {
            val error = attempt {
                for (days in OLDER_ENTRIES_STEPS_DAYS) {
                    val until = oldestFetched ?: model.timeEntries.lastOrNull()?.startTime ?: Instant.now()
                    if (fetchEntries(until.minusDays(days), until) > 0) return@attempt
                }
                reachedOldest = true
            }
            isLoadingOlder = false
            if (error != null) {
                loadingOlderFailed = true
                showError(error)
            }
        }
    }

    private suspend fun fetchRecentEntries() {
        val now = Instant.now()
        // Go back to the last refresh if it was longer ago, so that there is no gap in the list
        val from = minOf(now.minusDays(REFRESH_DAYS), model.lastUpdated ?: now)
        fetchEntries(maxOf(from, now.minusDays(MAX_REFRESH_DAYS)), now.plusDays(1))
        model.lastUpdated = now
    }

    /// Returns the number of entries in the period
    private suspend fun fetchEntries(from: Instant, until: Instant): Int {
        val knownIds: Set<Long?> = model.timeEntries.mapTo(HashSet()) { it.id }
        val entries = apiRequest.getTimeEntries(from, until)
        model.mergeEntries(entries, from, until, knownIds)
        oldestFetched = minOf(oldestFetched ?: from, from)
        return entries.size
    }

    fun startEditing(entry: TimeEntry) {
        editSession += 1
        isSaving = false
        isEditFinished = false
        unconfirmedEntry = null
        model.startEditing(entry)
    }

    /// The edit page was closed. Requests which are still running will finish in the background
    fun stopEditing() {
        editSession += 1
        refreshIfStale()
    }

    fun saveDraft(outState: Bundle) {
        val entry = model.currentlyEditedEntry.toTimeEntry() ?: return
        outState.putString(KEY_DRAFT, TogglJson.entryToJson(entry).toJsonString())
        model.currentlyEditedEntrySaveState?.let {
            outState.putString(KEY_DRAFT_ORIGINAL, TogglJson.entryToJson(it).toJsonString())
        }
    }

    /// Android can end the process while the app is in the background, but will still reopen the edit page
    fun restoreDraft(savedInstanceState: Bundle?) {
        if (model.currentlyEditedEntry.startTime != null) return
        model.resumeEditing(
            savedInstanceState?.getString(KEY_DRAFT)?.let(TogglJson::parseEntry) ?: TimeEntry(),
            savedInstanceState?.getString(KEY_DRAFT_ORIGINAL)?.let(TogglJson::parseEntry)
        )
    }

    fun saveEditedEntry() = edit { entry, original ->
        when {
            original == null -> create(entry)
            entry.isOngoing && !original.isOngoing -> replaceWithRunningEntry(entry)
            else -> model.addOrUpdate(apiRequest.updateTimeEntry(entry, original))
        }
    }

    /// Save the entry being edited, ending it now
    fun stopEditedEntry() = edit { entry, original ->
        val stopped = entry.copy(endTime = Instant.now().toWholeSeconds())
        when {
            original == null -> create(stopped)
            // It was already stopped, and the end time was then cleared on the edit page
            !original.isOngoing -> model.addOrUpdate(apiRequest.updateTimeEntry(stopped, original))
            else -> {
                val saved = apiRequest.updateTimeEntry(entry, original)
                model.addOrUpdate(saved)
                model.addOrUpdate(apiRequest.stopTimeEntry(saved))
            }
        }
    }

    /// Save the entry being edited, making it run again
    fun continueEditedEntry() = edit { entry, _ -> replaceWithRunningEntry(entry) }

    fun deleteEditedEntry() = edit { _, original -> original?.let { delete(it) } }

    fun stopEntry(entry: TimeEntry) = updateFromList { model.addOrUpdate(apiRequest.stopTimeEntry(entry)) }

    fun continueEntry(entry: TimeEntry) = updateFromList { replaceWithRunningEntry(entry) }

    private fun edit(action: suspend (entry: TimeEntry, original: TimeEntry?) -> Unit) {
        val entry = model.currentlyEditedEntry.toTimeEntry()
        if (isSaving || entry == null) return
        val session = editSession
        val original = model.currentlyEditedEntrySaveState
        isSaving = true
        viewModelScope.launch {
            val error = attempt { action(entry, original) }
            if (error != null) showError(error)
            if (session == editSession) {
                isSaving = false
                isEditFinished = error == null
            } else if (error is ConnectionLostException) {
                refresh()
            }
        }
    }

    private fun updateFromList(action: suspend () -> Unit) {
        if (isUpdatingEntry) return
        isUpdatingEntry = true
        viewModelScope.launch {
            val error = attempt(action)
            isUpdatingEntry = false
            if (error != null) {
                showError(error)
                if (error is ConnectionLostException) refresh()
            }
        }
    }

    private suspend fun create(entry: TimeEntry) {
        val existing = unconfirmedEntry?.let { apiRequest.findCreatedEntry(it) }
        val created = if (existing != null) {
            apiRequest.updateTimeEntry(entry.copy(id = existing.id, workspaceId = existing.workspaceId), existing)
        } else {
            try {
                apiRequest.newTimeEntry(entry)
            } catch (err: ConnectionLostException) {
                unconfirmedEntry = entry
                throw err
            }
        }
        unconfirmedEntry = null
        model.addOrUpdate(created)
        // Toggl stops the running entry when another is started
        if (model.timeEntries.count { it.isOngoing } > 1) refresh()
    }

    /// Toggl can't make a finished entry run again, so replace it with a copy that is running
    private suspend fun replaceWithRunningEntry(entry: TimeEntry) {
        create(entry.copy(id = null, endTime = null))
        try {
            delete(entry)
        } catch (err: TogglApiException) {
            // Failing here would invite another attempt, and so another copy
            showError(TogglApiException(getApplication<Application>().getString(R.string.error_original_not_deleted)))
        }
    }

    private suspend fun delete(entry: TimeEntry) {
        apiRequest.deleteEntry(entry)
        entry.id?.let(model::deleteEntry)
    }

    /// Returns the error if the action failed
    private suspend fun attempt(action: suspend () -> Unit): Exception? {
        return try {
            action()
            null
        } catch (err: CancellationException) {
            throw err
        } catch (err: Exception) {
            err
        }
    }

    private fun showError(error: Exception) = showErrorToast(getApplication(), error)

    private fun isOlderThan(time: Instant?, age: Duration): Boolean =
        time == null || time.plus(age).isBefore(Instant.now())
}
