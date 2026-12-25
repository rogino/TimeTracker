package com.rioogino.timetracker

import android.app.Application
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rioogino.timetracker.model.GodModel
import com.rioogino.timetracker.model.Me
import com.rioogino.timetracker.model.Message
import com.rioogino.timetracker.model.MessageAction
import com.rioogino.timetracker.model.ModelCache
import com.rioogino.timetracker.model.Preset
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TogglJson
import com.rioogino.timetracker.model.UnconfirmedEntry
import com.rioogino.timetracker.model.toWholeSeconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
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

/// After a longer break, an entry which was just started probably didn't start when the last one stopped
private val LONGEST_LIKELY_GAP = Duration.ofHours(4)

/// How far back to look for older entries before giving up, for when there are gaps between them
private val OLDER_ENTRIES_STEPS_DAYS = listOf(7L, 28L, 90L)

/// Toggl rejects requests that start over three months ago. The extra day is for differences in time zone
private fun oldestAvailable(): Instant = ZonedDateTime.now(ZoneOffset.UTC).minusMonths(3).plusDays(1).toInstant()

/// Changes that couldn't be saved, and the edit page was closed before that was known
private class FailedEdit(val session: Any, val entry: TimeEntry, val original: TimeEntry?)

/// Holds the app's state and makes its requests, so that neither depend on which page is open
class TimeTrackerViewModel @JvmOverloads constructor(
    application: Application,
    val preferences: PreferenceWrapper = PreferenceWrapper(application),
    val apiRequest: ApiRequest = ApiRequest()
) : AndroidViewModel(application) {
    val model = GodModel()

    init {
        apiRequest.context = application
        apiRequest.quotaListener = model
        preferences.initApiRequest(apiRequest)
    }

    /// Presets in the order chosen by the user
    val presets = mutableStateListOf<Preset>()

    /// Tags which aren't offered when editing an entry. Toggl can't archive tags like it can projects
    var hiddenTags by mutableStateOf(emptySet<String>())
        private set

    /// Those being archived or restored
    val updatingProjects = mutableStateListOf<Long>()

    init {
        loadWorkspacePreferences()
    }

    private val cache = ModelCache(application)
    var isRestoringCache by mutableStateOf(true)
        private set
    private val restoringCache = viewModelScope.launch {
        if (apiRequest.authenticated) cache.readInto(model)
        isRestoringCache = false
    }

    var isRefreshing by mutableStateOf(false)
        private set
    var isLoadingOlder by mutableStateOf(false)
        private set
    var loadingOlderFailed by mutableStateOf(false)
        private set
    private var reachedOldest by mutableStateOf(false)

    /// If the list is known to differ from Toggl's. This may be the case when the app starts,
    /// as it could have been closed before its last changes were cached
    private var isOutdated = true

    /// Entries have been fetched back to this time
    private var oldestFetched: Instant? = null

    /// If more entries should be loaded when the end of the list is reached
    val canLoadOlder: Boolean
        get() = !isRefreshing && !isLoadingOlder && !loadingOlderFailed && !reachedOldest

    /// An entry is being started, stopped or changed from the list
    var isUpdatingEntry by mutableStateOf(false)
        private set

    /// An entry that Toggl hasn't confirmed the start of yet
    var startingEntry by mutableStateOf<TimeEntry?>(null)
        private set

    /// What the user wants to start while another entry is running, until they choose what to do with that one
    var switchingTo by mutableStateOf<Preset?>(null)
        private set

    var message by mutableStateOf<Message?>(null)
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

    /// An entry that was continued, but which still exists next to its running copy
    var undeletedOriginal by mutableStateOf<TimeEntry?>(null)
        private set

    /// Changes should finish even if the activity is closed
    private val changeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun onLogin(me: Me) {
        preferences.saveCredentials(me.apiToken, me.defaultWorkspaceId)
        loadWorkspacePreferences()
        refresh(includeProjects = true)
    }

    fun logout() {
        viewModelScope.coroutineContext.cancelChildren()
        changeScope.coroutineContext.cancelChildren()
        apiRequest.clearCredentials()
        preferences.clearCredentials()
        cache.clear()
        model.clear()
        presets.clear()
        hiddenTags = emptySet()
        updatingProjects.clear()
        oldestFetched = null
        reachedOldest = false
        loadingOlderFailed = false
        isRefreshing = false
        isLoadingOlder = false
        isUpdatingEntry = false
        startingEntry = null
        switchingTo = null
        message = null
        isOutdated = true
        undeletedOriginal = null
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
            // If it's already refreshing, that checks if the list is outdated when it finishes
            if (!isRefreshing && (isOutdated || isOlderThan(model.lastUpdated, STALE_AFTER))) refresh()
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
            if (errors.isEmpty() && isOutdated) refresh()
            else if (errors.isEmpty() && model.timeEntries.isEmpty()) loadOlder()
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
        isOutdated = false
        try {
            fetchEntries(maxOf(from, oldestAvailable()), now.plusDays(1))
        } catch (err: Exception) {
            isOutdated = true
            throw err
        }
        model.lastUpdated = now
        resolveUnconfirmedEntries()
    }

    /// After a refresh, entries that were created are in the list
    private fun resolveUnconfirmedEntries() {
        // These may be tried again
        val openSessions = failedEdits.map { it.session } + editSession
        if (changeScope.coroutineContext.job.children.any()) return

        for ((key, unconfirmed) in unconfirmedEntries.toMap()) {
            if (key in openSessions) continue
            unconfirmedEntries.remove(key)
            val original = model.timeEntries.find { it.id == unconfirmed.replaces?.id }
            if (original != null && unconfirmed.findIn(model.timeEntries) != null) undeletedOriginal = original
        }
    }

    /// Returns the number of entries in the period
    private suspend fun fetchEntries(from: Instant, until: Instant): Int {
        // Entries that were only just saved may not be in Toggl's list yet
        val oneMinuteAgo = Instant.now().minusSeconds(60)
        val removableIds = model.timeEntries.filter { it.lastUpdated == null || it.lastUpdated < oneMinuteAgo }
            .mapTo(HashSet()) { it.id }
        val entries = apiRequest.getTimeEntries(from, until)
        model.mergeEntries(entries, from, until, removableIds)
        oldestFetched = minOf(oldestFetched ?: from, from)
        return entries.size
    }

    fun startEditing(entry: TimeEntry) {
        message = null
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
        // Find out if it was created, now that it won't be tried again
        if (!isSaving && editSession in unconfirmedEntries) isOutdated = true
        editSession = null
        refreshIfStale()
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
        val original = entry(KEY_DRAFT_ORIGINAL)
        val session = Any()
        openEditSession(session)
        model.resumeEditing(draft, original)
        entry(KEY_UNCONFIRMED)?.let {
            val knownIds = savedInstanceState.getLongArray(KEY_UNCONFIRMED_KNOWN_IDS)
            unconfirmedEntries[session] = UnconfirmedEntry(it, knownIds?.toSet().orEmpty(), replaces = original)
        }
    }

    fun saveEditedEntry() = edit { entry, original, session ->
        when {
            original == null -> create(entry, session)
            entry.isOngoing && !original.isOngoing -> replaceWithRunningEntry(entry, session)
            else -> apiRequest.updateTimeEntry(entry, original)?.let(model::addOrUpdate)
        }
    }

    /// Save the entry being edited, ending it now
    fun stopEditedEntry() = edit { entry, original, session ->
        val stopped = entry.copy(endTime = Instant.now().toWholeSeconds())
        when {
            original == null -> create(stopped, session)
            // It was already stopped, and the end time was then cleared on the edit page
            !original.isOngoing -> apiRequest.updateTimeEntry(stopped, original)?.let(model::addOrUpdate)
            else -> {
                apiRequest.updateTimeEntry(entry, original)?.let(model::addOrUpdate)
                stop(entry)
            }
        }
    }

    fun deleteEditedEntry() = edit { _, original, _ ->
        if (original == null) return@edit
        delete(original)
        showMessage(text(R.string.message_deleted, nameOf(original)), undo { createOrKeep(original.copy(id = null)) })
    }

    fun stopEntry(entry: TimeEntry) = updateFromList { stop(entry) }

    private suspend fun stop(entry: TimeEntry) {
        val stopped = apiRequest.stopTimeEntry(entry)
        model.addOrUpdate(stopped)
        showMessage(
            text(R.string.message_stopped_at, timeText(stopped.endTime ?: Instant.now())),
            undo { replaceWithRunningEntry(stopped, stopped) }
        )
    }

    /// Keep a finished entry running, as if it was never stopped
    fun continueEntry(entry: TimeEntry) = updateFromList {
        val running = replaceWithRunningEntry(entry, entry)
        showMessage(
            text(R.string.message_continued, nameOf(running)),
            undo { latest(running).let { update(it.copy(endTime = entry.endTime), it) } }
        )
    }

    /// Start something, or ask what to do if another entry is running
    fun requestStart(preset: Preset, fromLastStop: Boolean = false) {
        if (isUpdatingEntry) return
        if (model.currentEntry != null) {
            message = null
            switchingTo = preset
        } else {
            val now = Instant.now().toWholeSeconds()
            val lastStop = model.lastEntryStopTime()
            start(preset.toEntry(lastStop?.takeIf { fromLastStop } ?: now), now, lastStop)
        }
    }

    private fun start(entry: TimeEntry, now: Instant, lastStop: Instant?) = updateFromList(starting = entry) {
        val likelyLastStop = lastStop?.takeIf { Duration.between(it, now) < LONGEST_LIKELY_GAP }
        val alternative = if (entry.startTime == now) likelyLastStop else now
        showStarted(createOrKeep(entry), alternative)
    }

    private fun showStarted(entry: TimeEntry, alternative: Instant?) {
        val useAlternative = alternative?.takeIf { timeText(it) != timeText(entry.startTime) }?.let { time ->
            MessageAction(text(R.string.use_time, timeText(time))) {
                updateFromList {
                    val current = latest(entry)
                    showStarted(update(current.copy(startTime = time), current), current.startTime)
                }
            }
        }
        showMessage(
            text(R.string.message_started_at, timeText(entry.startTime)),
            undo { delete(entry) },
            useAlternative
        )
    }

    fun cancelSwitching() {
        switchingTo = null
    }

    /// Stop the running entry at the given time and start another then
    fun switchTo(preset: Preset, time: Instant) {
        switchingTo = null
        val running = model.currentEntry ?: return requestStart(preset)
        val entry = preset.toEntry(time)
        updateFromList(starting = entry) {
            val stopped = update(running.copy(endTime = entry.startTime), running)
            val started = createOrKeep(entry)
            showMessage(
                text(R.string.message_switched, nameOf(stopped), nameOf(started)),
                undo {
                    delete(started)
                    val current = latest(stopped)
                    replaceWithRunningEntry(current, current)
                }
            )
        }
    }

    /// Change what the running entry is for, keeping its start time
    fun changeRunningEntryTo(preset: Preset) {
        switchingTo = null
        val running = model.currentEntry ?: return
        updateFromList {
            fun TimeEntry.withDetailsOf(other: Preset) =
                copy(description = other.description, projectId = other.projectId, tagNames = other.tagNames)

            val changed = update(running.withDetailsOf(preset), running)
            showMessage(
                text(R.string.message_changed_to, nameOf(changed)),
                undo { latest(changed).let { update(it.withDetailsOf(Preset(running)), it) } }
            )
        }
    }

    /// A new entry to finish filling in. While something is running, it's for the time before that
    fun newEntry(preset: Preset, fromLastStop: Boolean = false): TimeEntry {
        val running = model.currentEntry
            ?: return preset.toEntry(model.lastEntryStopTime()?.takeIf { fromLastStop } ?: Instant.now())
        val (start, end) = model.gapBeforeCurrentEntry() ?: (running.startTime to running.startTime)
        return preset.toEntry(start, end)
    }

    /// If creating the entry fails, open it on the edit page so that its start time isn't lost
    private suspend fun createOrKeep(entry: TimeEntry): TimeEntry {
        val session = Any()
        return try {
            create(entry, session)
        } catch (err: TogglApiException) {
            failedEdits.add(FailedEdit(session, entry, original = null))
            throw err
        }
    }

    private suspend fun update(entry: TimeEntry, original: TimeEntry): TimeEntry =
        apiRequest.updateTimeEntry(entry, original)?.also(model::addOrUpdate) ?: original

    /// The entry as it is now, as it may have been refreshed or replaced since
    private fun latest(entry: TimeEntry): TimeEntry = model.timeEntries.find { it.id == entry.id } ?: entry

    fun dismissMessage(message: Message) {
        if (this.message === message) this.message = null
    }

    private fun showMessage(text: String, vararg actions: MessageAction?) {
        message = Message(text, actions.filterNotNull())
    }

    private fun undo(action: suspend () -> Unit) = MessageAction(text(R.string.undo)) { updateFromList(action = action) }

    private fun text(@StringRes id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    private fun nameOf(entry: TimeEntry) = nameOf(Preset(entry))

    fun nameOf(preset: Preset): String = preset.description.ifBlank {
        model.projects[preset.projectId]?.nameAmong(model.projects) ?: text(R.string.no_description)
    }

    private fun timeText(time: Instant) = recentTimeText(getApplication(), time, ZoneId.systemDefault())

    private fun loadWorkspacePreferences() {
        val workspaceId = apiRequest.defaultWorkspaceId ?: return
        presets.clear()
        presets.addAll(preferences.getPresets(workspaceId))
        hiddenTags = preferences.getHiddenTags(workspaceId)
    }

    private fun savePresets() {
        apiRequest.defaultWorkspaceId?.let { preferences.setPresets(it, presets) }
    }

    fun addPreset(preset: Preset, index: Int = presets.size) {
        if (presets.any { it.matches(preset) }) return
        presets.add(index.coerceAtMost(presets.size), preset)
        savePresets()
    }

    fun removePreset(preset: Preset, offerUndo: Boolean = false) {
        val index = presets.indexOfFirst { it.matches(preset) }
        if (index == -1) return
        val removed = presets.removeAt(index)
        savePresets()
        if (offerUndo) {
            showMessage(
                text(R.string.message_removed, nameOf(removed)),
                MessageAction(text(R.string.undo)) {
                    message = null
                    addPreset(removed, index)
                }
            )
        }
    }

    fun movePreset(from: Int, to: Int) {
        presets.add(to, presets.removeAt(from))
        savePresets()
    }

    fun setTagHidden(tag: String, isHidden: Boolean) {
        hiddenTags = if (isHidden) hiddenTags + tag else hiddenTags - tag
        apiRequest.defaultWorkspaceId?.let { preferences.setHiddenTags(it, hiddenTags) }
    }

    fun setProjectActive(project: Project, active: Boolean) {
        if (project.id in updatingProjects) return
        updatingProjects.add(project.id)
        changeScope.launch {
            attempt {
                val updated = apiRequest.setProjectActive(project, active)
                model.projects[project.id] = project.copy(active = updated.active)
            }?.let(::showError)
            updatingProjects.remove(project.id)
        }
    }

    fun deleteUndeletedOriginal() = updateFromList {
        val original = undeletedOriginal
        undeletedOriginal = null
        if (original != null) deleteOriginal(original)
    }

    fun keepUndeletedOriginal() {
        undeletedOriginal = null
    }

    private fun edit(action: suspend (entry: TimeEntry, original: TimeEntry?, session: Any) -> Unit) {
        val session = editSession
        if (isSaving || session == null) return
        val entry = model.currentlyEditedEntry.toTimeEntry()
        val original = model.currentlyEditedEntrySaveState
        isSaving = true
        changeScope.launch {
            val error = attempt { action(entry, original, session) }
            if (error != null) {
                if (mayHaveChanged(error)) isOutdated = true
                showError(error)
            }
            if (session === editSession) {
                isSaving = false
                isEditFinished = error == null
            } else if (error != null) {
                failedEdits.add(FailedEdit(session, entry, original))
            }
        }
    }

    private fun updateFromList(starting: TimeEntry? = null, action: suspend () -> Unit) {
        if (isUpdatingEntry) return
        isUpdatingEntry = true
        startingEntry = starting
        message = null
        changeScope.launch {
            val error = attempt(action)
            isUpdatingEntry = false
            startingEntry = null
            if (error != null) {
                showError(error)
                if (mayHaveChanged(error)) {
                    isOutdated = true
                    refreshIfStale()
                }
            }
        }
    }

    /// If Toggl's entries may differ from the list after this error: either the change was made,
    /// or the entry was deleted elsewhere
    private fun mayHaveChanged(error: Exception) =
        error is TogglApiException && (error.mayHaveSucceeded || error.code == 404)

    /// `attemptKey` must be the same when trying again to create an entry, and different for all other entries
    private suspend fun create(entry: TimeEntry, attemptKey: Any, replaces: TimeEntry? = null): TimeEntry {
        val existing = unconfirmedEntries[attemptKey]?.let { apiRequest.findCreatedEntry(it) }
        val created = if (existing != null) {
            val changed = entry.copy(
                id = existing.id,
                workspaceId = existing.workspaceId,
                endTime = entry.endTime ?: existing.endTime
            )
            apiRequest.updateTimeEntry(changed, existing) ?: existing
        } else {
            // Set before the request, as the app could be closed before there is a response
            val unconfirmed = UnconfirmedEntry(entry, model.timeEntries.mapTo(HashSet()) { it.id }, replaces)
            unconfirmedEntries[attemptKey] = unconfirmed
            try {
                apiRequest.newTimeEntry(entry)
            } catch (err: TogglApiException) {
                if (!err.mayHaveSucceeded) {
                    unconfirmedEntries.remove(attemptKey)
                    throw err
                }
                // Often only the response is lost, in which case there is no need to try again
                val created = try {
                    apiRequest.findCreatedEntry(unconfirmed)
                } catch (_: TogglApiException) {
                    null
                }
                created ?: throw err
            }
        }
        unconfirmedEntries.remove(attemptKey)
        model.addOrUpdate(created)
        // Toggl stops the running entry when another is started
        if (model.timeEntries.count { it.isOngoing } > 1) {
            isOutdated = true
            refreshIfStale()
        }
        return created
    }

    /// Toggl can't make a finished entry run again, so replace it with a copy that is running
    private suspend fun replaceWithRunningEntry(entry: TimeEntry, attemptKey: Any): TimeEntry {
        val running = create(entry.copy(id = null, endTime = null), attemptKey, replaces = entry)
        deleteOriginal(entry)
        return running
    }

    private suspend fun deleteOriginal(entry: TimeEntry) {
        try {
            delete(entry)
        } catch (err: TogglApiException) {
            // Failing the whole change would invite another attempt, and so another copy
            showError(err)
            undeletedOriginal = entry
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
