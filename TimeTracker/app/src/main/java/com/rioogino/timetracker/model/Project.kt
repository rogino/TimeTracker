package com.rioogino.timetracker.model

import androidx.compose.ui.graphics.Color

const val DEFAULT_PROJECT_COLOR = "#525266"

// https://api.track.toggl.com/api/v9/workspaces/{workspace_id}/projects
data class Project(
    val id: Long,
    val name: String,

    /// Hex color code, with '#'
    val color: String,

    /// False if it's archived
    val active: Boolean = true,

    /// Name of the client it's for
    val client: String? = null
) {
    /// Toggl allows projects to have the same name if they are for different clients
    fun nameAmong(projects: Map<Long, Project>): String {
        val isAmbiguous = projects.values.any { it.id != id && it.active && it.name == name }
        return if (isAmbiguous && client != null) "$name · $client" else name
    }

    /// Compose color for the project
    val colorCompose: Color by lazy(LazyThreadSafetyMode.NONE) {
        val parsed = try {
            android.graphics.Color.parseColor(color)
        } catch (err: IllegalArgumentException) {
            android.graphics.Color.parseColor(DEFAULT_PROJECT_COLOR)
        }
        Color(parsed)
    }
}
