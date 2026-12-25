package com.rioogino.timetracker.model

data class Me(
    val id: Long,
    val apiToken: String,
    val email: String,
    val fullName: String,
    val defaultWorkspaceId: Int
)
