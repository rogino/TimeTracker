package com.rioogino.timetracker.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.R
import com.rioogino.timetracker.model.Project

/// Choose which projects and tags are offered when editing an entry
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsAndTagsPage(
    projects: Map<Long, Project>,
    tags: List<String>,
    hiddenTags: Set<String>,
    updatingProjects: List<Long>,
    setProjectActive: (Project, Boolean) -> Unit,
    setTagHidden: (String, Boolean) -> Unit,
    goBack: () -> Unit
) {
    // Archived projects are last, but don't move them while the page is open
    val projectIds = remember(projects.keys.toSet()) {
        projects.values.sortedWith(compareBy({ !it.active }, { it.name.lowercase() }, { it.client })).map { it.id }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.projects_and_tags)) },
                navigationIcon = {
                    IconButton(onClick = goBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                }
            )
        }
    ) { scaffoldPadding ->
        LazyColumn(contentPadding = scaffoldPadding, modifier = Modifier.fillMaxSize()) {
            if (projectIds.isNotEmpty()) {
                item { Header(stringResource(R.string.projects), stringResource(R.string.projects_explanation)) }
            }
            items(projectIds, key = { it }) { id ->
                val project = projects[id] ?: return@items
                val isUpdating = id in updatingProjects
                SwitchRow(
                    text = project.name,
                    project = project,
                    // While updating, show what it's changing to
                    checked = project.active != isUpdating,
                    enabled = !isUpdating,
                    onChange = { setProjectActive(project, it) }
                )
            }
            if (tags.isNotEmpty()) {
                item { Header(stringResource(R.string.tags), stringResource(R.string.tags_explanation)) }
            }
            items(tags.sortedBy { it.lowercase() }, key = { it }) { tag ->
                SwitchRow(text = tag, checked = tag !in hiddenTags, onChange = { setTagHidden(tag, !it) })
            }
        }
    }
}

@Composable
private fun Header(title: String, explanation: String) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = explanation,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SwitchRow(
    text: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    project: Project? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp)
    ) {
        if (project != null) ColoredDot(project = project)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
            ClientName(project)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
