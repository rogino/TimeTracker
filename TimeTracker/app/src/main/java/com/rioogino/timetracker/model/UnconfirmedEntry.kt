package com.rioogino.timetracker.model

/// A new entry that may have been created, as the response hasn't arrived or was lost.
/// `knownIds` are the entries that existed before the request, and `replaces` is the entry that it's a copy of
class UnconfirmedEntry(val entry: TimeEntry, val knownIds: Set<Long?>, val replaces: TimeEntry?) {
    fun findIn(entries: List<TimeEntry>): TimeEntry? = entries.find {
        it.id !in knownIds &&
            it.startTime == entry.startTime.toWholeSeconds() &&
            // In case Toggl removes spaces, which keyboards add after each suggested word
            it.description.trim() == entry.description.trim()
    }
}
