package com.rioogino.timetracker

import com.rioogino.timetracker.model.Preset
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TogglJson
import com.rioogino.timetracker.model.suggestPresets
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class PresetTest {
    private fun entry(description: String, projectId: Long? = null, tag: String = "") =
        TimeEntry(description = description, startTime = Instant.EPOCH, projectId = projectId, tagNames = listOf(tag))

    @Test
    fun suggestsWhatIsUsedMostOften() {
        val entries = listOf(
            entry("Once"), entry("Twice"), entry("Often", tag = "newest"), entry("Often"), entry("Twice "),
            entry("Often"), entry(""), entry(""), entry("Saved"), entry("Saved"), entry("Twice", projectId = 1)
        )
        val suggestions = suggestPresets(entries, presets = listOf(Preset("Saved")))
        assertEquals(listOf("Often", "Twice"), suggestions.map { it.description })
        assertEquals(listOf("newest"), suggestions.first().tagNames)
        assertEquals(1, suggestPresets(entries, emptyList(), count = 1).size)
    }

    @Test
    fun surviveARoundTrip() {
        val presets = listOf(Preset("\"a\" 日本語", 5, listOf("x", "y"), true, 3, 7), Preset("b"))
        assertEquals(presets, TogglJson.parsePresets(TogglJson.presetsToJson(presets)))
    }
}
