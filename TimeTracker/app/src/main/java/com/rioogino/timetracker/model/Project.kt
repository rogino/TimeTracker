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
    val active: Boolean = true
) {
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
