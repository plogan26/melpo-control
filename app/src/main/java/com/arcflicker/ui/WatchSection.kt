package com.arcflicker.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arcflicker.ArcApp

/** Routines tab: pick which routines appear on the Galaxy Watch, in order. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WatchSection(app: ArcApp) {
    val routines by app.store.routines.collectAsStateWithLifecycle()
    val picked by app.store.watchRoutines.collectAsStateWithLifecycle()
    val existing = picked.filter { id -> routines.any { it.id == id } }

    Text("Watch", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
    Text("Pick routines for the Melpo Control app on your Galaxy Watch. The first 3 also go on the watch tile for one-touch use. " +
        "The watch asks this phone to run them, so keep the phone nearby.", style = MaterialTheme.typography.bodySmall)
    if (routines.isEmpty()) { Text("Make a routine first.", style = MaterialTheme.typography.bodySmall); return }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        routines.forEach { r ->
            val pos = existing.indexOf(r.id)
            FilterChip(
                selected = pos >= 0,
                onClick = { app.store.setWatchRoutines(if (pos >= 0) existing - r.id else existing + r.id) },
                label = { Text(if (pos >= 0) "${pos + 1}. ${r.name}" else r.name) },
            )
        }
    }
    Text(
        if (existing.isEmpty()) "Nothing on the watch yet. Tap routines above, in the order you want them."
        else "On the watch: " + existing.mapNotNull { id -> routines.firstOrNull { it.id == id }?.name }.joinToString(", ") +
            ". Tap one to remove it; tap again to add it at the end.",
        style = MaterialTheme.typography.bodySmall,
    )
}
