package com.rioogino.timetracker.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rioogino.timetracker.model.Message
import kotlinx.coroutines.delay

private const val SHOWN_FOR_MILLIS = 8000L

/// Like a snackbar, but with room for several actions
@Composable
fun MessageBar(message: Message?, dismiss: (Message) -> Unit) {
    val accessibilityManager = LocalAccessibilityManager.current
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        delay(
            accessibilityManager?.calculateRecommendedTimeoutMillis(
                SHOWN_FOR_MILLIS, containsIcons = false, containsText = true, containsControls = true
            ) ?: SHOWN_FOR_MILLIS
        )
        dismiss(message)
    }
    if (message == null) return

    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = MaterialTheme.shapes.small,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .heightIn(min = 52.dp)
                .padding(start = 16.dp, end = 4.dp)
        ) {
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp)
            )
            for (action in message.actions) {
                TextButton(
                    onClick = action.run,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inversePrimary)
                ) { Text(action.label) }
            }
        }
    }
}
