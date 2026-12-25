package com.rioogino.timetracker

import android.app.Application
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime

private const val KEY_DRAFT = "draft"
private const val KEY_DRAFT_ORIGINAL = "draft_original"
private const val KEY_UNCONFIRMED = "unconfirmed"
private const val KEY_UNCONFIRMED_KNOWN_IDS = "unconfirmed_known_ids"

private const val REFRESH_DAYS = 7L

/// Toggl allows 30 personal requests per hour, and each refresh uses at least one
private val STALE_AFTER = Duration.ofMinutes(3)
private val PROJECTS_STALE_AFTER = Duration.ofHours(1)

/// How far back to look for older entries before giving up, for when there are gaps between them
private val OLDER_ENTRIES_STEPS_DAYS = listOf(7L, 28L, 90L)

/// Toggl rejects requests that start over three months ago. The extra day is for differences in time zone
private fun oldestAvailable(): Instant = ZonedDateTime.now(ZoneOffset.UTC).minusMonths(3).plusDays(1).toInstant()

/// A new entry that may have been created, as the response hasn't arrived or was lost.
/// `knownIds` are the entries that existed before the request
private class UnconfirmedEntry(val entry: TimeEntry, val knownIds: Set<Long?>)

/// Changes that couldn't be saved, and the edit page was closed before that was known
private class FailedEdit(val session: Any, val entry: TimeEntry, val original: TimeEntry?)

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

    /// The first refresh is always made, as the app may have been closed before its last changes were cached
    private var hasRefreshed = false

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

    /// Identifies the entry open on the edit page, so that a slow request can't affect the next one.
    /// Null if the page is closed
    private var editSession by mutableStateOf<Any?>(null)

    /// By edit session, or by the entry being continued from the list
    private val unconfirmedEntries = mutableMapOf<Any, UnconfirmedEntry>()

    private val failedEdits = mutableStateListOf<FailedEdit>()
    val canReopenFailedEdit: Boolean get() = failedEdits.isNotEmpty() && editSession == null

    /// Changes should finish even if the activity is closed
    private val changeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun onLogin(me: Me) {
        preferences.saveCredentials(me.apiToken, me.defaultWorkspaceId)
        refresh(includeProjects = true)
    }

    fun logout() {
        viewModelScope.coroutineContext.cancelChildren()
        changeScope.coroutineContext.cancelChildren()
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
        hasRefreshed = false
        editSession = null
        unconfirmedEntries.clear()
        failedEdits.clear()
        isSaving = false
    }

    fun saveCache() {
        if (apiRequest.authenticated && model.lastUpdated != null) cache.write(model)
    }

    fun refreshIfStale() {
        viewModelScope.launch {
            restoringCache.join()
            if (!hasRefreshed || isOlderThan(model.lastUpdated, STALE_AFTER)) refresh()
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
                val oldest = oldestAvailable()
                for (days in OLDER_ENTRIES_STEPS_DAYS) {
                    val until = oldestFetched ?: model.timeEntries.lastOrNull()?.startTime ?: Instant.now()
                    if (until <= oldest) break
                    if (fetchEntries(maxOf(until.minusDays(days), oldest), until) > 0) return@attempt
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
        fetchEntries(maxOf(from, oldestAvailable()), now.plusDays(1))
        model.lastUpdated = now
        hasRefreshed = true
        // If they were created, they are now in the list
        unconfirmedEntries.keys.removeAll { it is TimeEntry }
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
        openEditSession(Any())
        model.startEditing(entry)
    }

    /// Return to changes that couldn't be saved after the edit page was closed
    fun reopenFailedEdit() {
        val failed = failedEdits.removeAt(0)
        openEditSession(failed.session)
        model.resumeEditing(failed.entry, failed.original)
    }

    private fun openEditSession(session: Any) {
        editSession = session
        isSaving = false
        isEditFinished = false
    }

    /// The edit page was closed. If a change is still being saved, it will finish in the background
    fun stopEditing() {
        val mayHaveCreated = !isSaving && editSession?.let(unconfirmedEntries::remove) != null
        editSession = null
        if (mayHaveCreated) refresh() else refreshIfStale()
    }

    fun saveDraft(outState: Bundle) {
        val session = editSession ?: return
        val entry = model.currentlyEditedEntry.toTimeEntry()
        outState.putString(KEY_DRAFT, TogglJson.entryToJson(entry).toJsonString())
        unconfirmedEntries[session]?.let {
            outState.putString(KEY_UNCONFIRMED, TogglJson.entryToJson(it.entry).toJsonString())
            outState.putLongArray(KEY_UNCONFIRMED_KNOWN_IDS, it.knownIds.filterNotNull().toLongArray())
        }
        model.currentlyEditedEntrySaveState?.let {
            outState.putString(KEY_DRAFT_ORIGINAL, TogglJson.entryToJson(it).toJsonString())
        }
    }

    /// Android can end the process while the app is in the background, but will still reopen the edit page
    fun restoreDraft(savedInstanceState: Bundle?) {
        if (savedInstanceState == null || editSession != null) return
        fun entry(key: String) = savedInstanceState.getString(key)?.let(TogglJson::parseEntry)

        val draft = entry(KEY_DRAFT) ?: return
        val session = Any()
        openEditSession(session)
        model.resumeEditing(draft, entry(KEY_DRAFT_ORIGINAL))
        entry(KEY_UNCONFIRMED)?.let {
            val knownIds = savedInstanceState.getLongArray(KEY_UNCONFIRMED_KNOWN_IDS)
            unconfirmedEntries[session] = UnconfirmedEntry(it, knownIds?.toSet().orEmpty())
        }
    }

    fun saveEditedEntry() = edit { entry, original, session ->
        when {
            original == null -> create(entry, session)
            entry.isOngoing && !original.isOngoing -> replaceWithRunningEntry(entry, session)
            else -> model.addOrUpdate(apiRequest.updateTimeEntry(entry, original))
        }
    }

    /// Save the entry being edited, ending it now
    fun stopEditedEntry() = edit { entry, original, session ->
        val stopped = entry.copy(endTime = Instant.now().toWholeSeconds())
        when {
            original == null -> create(stopped, session)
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
    fun continueEditedEntry() = edit { entry, _, session -> replaceWithRunningEntry(entry, session) }

    fun deleteEditedEntry() = edit { _, original, _ -> original?.let { delete(it) } }

    fun stopEntry(entry: TimeEntry) = updateFromList { model.addOrUpdate(apiRequest.stopTimeEntry(entry)) }

    fun continueEntry(entry: TimeEntry) = updateFromList { replaceWithRunningEntry(entry, entry) }

    private fun edit(action: suspend (entry: TimeEntry, original: TimeEntry?, session: Any) -> Unit) {
        val session = editSession
        if (isSaving || session == null) return
        val entry = model.currentlyEditedEntry.toTimeEntry()
        val original = model.currentlyEditedEntrySaveState
        isSaving = true
        changeScope.launch {
            val error = attempt { action(entry, original, session) }
            if (error != null) showError(error)
            if (session === editSession) {
                isSaving = false
                isEditFinished = error == null
            } else if (error != null) {
                failedEdits.add(FailedEdit(session, entry, original))
            }
        }
    }

    private fun updateFromList(action: suspend () -> Unit) {
        if (isUpdatingEntry) return
        isUpdatingEntry = true
        changeScope.launch {
            val error = attempt(action)
            isUpdatingEntry = false
            if (error != null) {
                showError(error)
                if ((error as? TogglApiException)?.mayHaveSucceeded == true) refresh()
            }
        }
    }

    /// `attemptKey` must be the same when trying again to create an entry, and different for all other entries
    private suspend fun create(entry: TimeEntry, attemptKey: Any) {
        val existing = unconfirmedEntries[attemptKey]?.let { apiRequest.findCreatedEntry(it.entry, it.knownIds) }
        val created = if (existing != null) {
            val changed = entry.copy(
                id = existing.id,
                workspaceId = existing.workspaceId,
                endTime = entry.endTime ?: existing.endTime
            )
            apiRequest.updateTimeEntry(changed, existing)
        } else {
            // Set before the request, as the app could be closed before there is a response
            unconfirmedEntries[attemptKey] = UnconfirmedEntry(entry, model.timeEntries.mapTo(HashSet()) { it.id })
            try {
                apiRequest.newTimeEntry(entry)
            } catch (err: TogglApiException) {
                if (!err.mayHaveSucceeded) unconfirmedEntries.remove(attemptKey)
                throw err
            }
        }
        unconfirmedEntries.remove(attemptKey)
        model.addOrUpdate(created)
        // Toggl stops the running entry when another is started
        if (model.timeEntries.count { it.isOngoing } > 1) refresh()
    }

    /// Toggl can't make a finished entry run again, so replace it with a copy that is running
    private suspend fun replaceWithRunningEntry(entry: TimeEntry, attemptKey: Any) {
        create(entry.copy(id = null, endTime = null), attemptKey)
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
