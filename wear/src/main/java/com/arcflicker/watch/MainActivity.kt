package com.arcflicker.watch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface Status {
    data object Idle : Status
    data class Sending(val name: String) : Status
    data class Done(val name: String) : Status
    data class Failed(val reason: String) : Status
}

/**
 * The routine list. Opened from the tile with [EXTRA_RUN], it runs that routine straight away,
 * shows the result and closes.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runNow = intent?.getStringExtra(EXTRA_RUN)
        setContent { MaterialTheme { WatchApp(runNow, onFinish = { finish() }) } }
    }

    companion object { const val EXTRA_RUN = "run" }
}

@Composable
fun WatchApp(runNow: String?, onFinish: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var routines by remember { mutableStateOf(Phone.cached(ctx)) }
    var status by remember { mutableStateOf<Status>(Status.Idle) }

    fun run(item: WatchProtocol.Item, closeAfter: Boolean) {
        if (status is Status.Sending) return
        status = Status.Sending(item.name)
        scope.launch {
            val (ok, text) = Phone.run(ctx, item.id)
            status = if (ok) Status.Done(text.ifEmpty { item.name }) else Status.Failed(text)
            if (ok) { delay(if (closeAfter) 1500 else 2500); if (closeAfter) onFinish() else status = Status.Idle }
        }
    }

    LaunchedEffect(Unit) {
        routines = Phone.refresh(ctx)
        runNow?.let { id -> run(routines.firstOrNull { it.id == id } ?: WatchProtocol.Item(id, "routine"), closeAfter = true) }
    }

    Scaffold(timeText = { TimeText() }) {
        val s = status
        if (runNow != null || s !is Status.Idle) {
            StatusScreen(s) { if (runNow != null) onFinish() else status = Status.Idle }
        } else {
            ScalingLazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                item { ListHeader { Text("Melpo Control") } }
                if (routines.isEmpty()) item {
                    Text("No routines yet. On your phone, open Melpo Control → Routines → Watch and pick some.",
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.caption1, modifier = Modifier.padding(horizontal = 8.dp))
                }
                items(routines) { r ->
                    Chip(onClick = { run(r, closeAfter = false) }, label = { Text(r.name, maxLines = 2) },
                        colors = ChipDefaults.primaryChipColors(), modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun StatusScreen(s: Status, onDismiss: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).clickable(enabled = s is Status.Failed, onClick = onDismiss),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (s) {
            is Status.Sending, Status.Idle -> {
                CircularProgressIndicator()
                Spacer(Modifier.height(8.dp))
                Text(if (s is Status.Sending) s.name else "", textAlign = TextAlign.Center)
            }
            is Status.Done -> {
                Text("✓", style = MaterialTheme.typography.display1, color = MaterialTheme.colors.primary)
                Text(s.name, textAlign = TextAlign.Center)
            }
            is Status.Failed -> {
                Text("Didn't run", style = MaterialTheme.typography.title3, color = MaterialTheme.colors.error)
                Spacer(Modifier.height(4.dp))
                Text(s.reason, textAlign = TextAlign.Center, style = MaterialTheme.typography.caption1)
                Spacer(Modifier.height(4.dp))
                Text("Tap to go back", style = MaterialTheme.typography.caption2)
            }
        }
    }
}
