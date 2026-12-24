package com.arcflicker.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arcflicker.ArcApp
import com.arcflicker.data.ActionType
import com.arcflicker.data.Light
import com.arcflicker.data.Routine
import com.arcflicker.data.RoutinePart
import com.arcflicker.flicker.EffectService
import java.util.UUID
import kotlin.math.roundToInt

/** Tiles for saved routines (tap to run, tap again to stop) and the routine editor. */
@Composable
fun RoutinesTab(app: ArcApp) {
    var editing by remember { mutableStateOf<Routine?>(null) }
    val draft = editing
    if (draft != null) {
        RoutineEditor(app, draft, onDone = { editing = null })
    } else {
        RoutineTiles(app, onEdit = { editing = it }, onNew = {
            editing = Routine(UUID.randomUUID().toString(), "", listOf(RoutinePart()))
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoutineTiles(app: ArcApp, onEdit: (Routine) -> Unit, onNew: () -> Unit) {
    val ctx = LocalContext.current
    val routines by app.store.routines.collectAsStateWithLifecycle()
    val runningId by EffectService.runningRoutine.collectAsStateWithLifecycle()
    val lights by app.store.lights.collectAsStateWithLifecycle()
    val names = lights.associate { it.id to it.name }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tap a routine to run it. Tap a running routine to stop it.", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
            routines.forEach { r ->
                val running = r.id == runningId
                Card(
                    onClick = { if (running) EffectService.stop(ctx) else EffectService.startRoutine(ctx, r.id) },
                    modifier = Modifier.weight(1f).heightIn(min = 120.dp),
                    colors = if (running) CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(r.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(summary(r, names), style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.weight(1f, fill = false))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (running) "▶ Running · tap to stop" else "", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onEdit(r) }) { Text("Edit") }
                        }
                    }
                }
            }
            OutlinedCard(onClick = onNew, modifier = Modifier.weight(1f).heightIn(min = 120.dp)) {
                Box(Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 96.dp), contentAlignment = Alignment.Center) {
                    Text("+ New routine", style = MaterialTheme.typography.titleMedium)
                }
            }
            // keep the last tile half-width when the count is odd
            if ((routines.size + 1) % 2 == 1) Spacer(Modifier.weight(1f))
        }
        SchedulesSection(app)
        WatchSection(app)
        Spacer(Modifier.height(24.dp))
    }
}

private fun summary(r: Routine, names: Map<Int, String>): String =
    r.parts.filter { it.lightIds.isNotEmpty() }.joinToString(" · ") { p ->
        val who = p.lightIds.sorted().mapNotNull { names[it] }.let { if (it.size > 2) "${it.size} lights" else it.joinToString(", ") }
        val what = when (p.action.type) {
            ActionType.SOLID -> p.action.color.label.let { if (p.action.color.isCustom) "custom colour" else it.lowercase() }
            ActionType.OFF -> "off"
            ActionType.FADE -> "fade"
            ActionType.FLICKER -> "flicker"
        }
        "$who: $what"
    }.ifEmpty { "No lights yet" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoutineEditor(app: ArcApp, initial: Routine, onDone: () -> Unit) {
    val lights by app.store.lights.collectAsStateWithLifecycle()
    val collections by app.store.collections.collectAsStateWithLifecycle()
    val txs by app.store.tx.collectAsStateWithLifecycle()
    var r by remember { mutableStateOf(initial) }
    val isNew = app.store.routines.value.none { it.id == initial.id }
    val canSave = r.name.isNotBlank() && r.parts.any { it.lightIds.isNotEmpty() }

    fun updatePart(i: Int, f: (RoutinePart) -> RoutinePart) {
        r = r.copy(parts = r.parts.mapIndexed { j, p -> if (j == i) f(p) else p })
    }

    fun save() {
        val clean = r.copy(name = r.name.trim(), parts = r.parts.filter { it.lightIds.isNotEmpty() })
        val list = app.store.routines.value
        app.store.setRoutines(if (isNew) list + clean else list.map { if (it.id == clean.id) clean else it })
        onDone()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (isNew) "New routine" else "Edit routine", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onDone) { Text("Cancel") }
            Button(onClick = { save() }, enabled = canSave) { Text("Save") }
        }
        OutlinedTextField(r.name, { r = r.copy(name = it.take(40)) }, Modifier.fillMaxWidth(), label = { Text("Routine name") }, singleLine = true)
        Text("Split your lights into parts, and give each part something to do. Lights not in any part are left as they are.",
            style = MaterialTheme.typography.bodySmall)

        r.parts.forEachIndexed { i, part ->
            val usedElsewhere = r.parts.filterIndexed { j, _ -> j != i }.flatMap { it.lightIds }.toSet()
            val available = lights.filter { it.id !in usedElsewhere }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Part ${i + 1}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (r.parts.size > 1) TextButton(onClick = { r = r.copy(parts = r.parts.filterIndexed { j, _ -> j != i }) }) { Text("Remove part") }
                    }
                    Text("Lights", fontWeight = FontWeight.Bold)
                    PartLightPicker(lights, available, collections, part.lightIds) { ids -> updatePart(i) { it.copy(lightIds = ids) } }

                    Text("What they do", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionType.entries.forEach { t ->
                            FilterChip(selected = part.action.type == t, onClick = { updatePart(i) { it.copy(action = it.action.copy(type = t)) } }, label = { Text(t.label) })
                        }
                    }
                    val a = part.action
                    fun setAction(f: (com.arcflicker.data.RoutineAction) -> com.arcflicker.data.RoutineAction) = updatePart(i) { it.copy(action = f(it.action)) }
                    when (a.type) {
                        ActionType.SOLID -> {
                            ColorChips(a.color) { c -> setAction { it.copy(color = c) } }
                            LabeledSlider("Brightness", a.brightness, 0.01f..1f, { "${(it * 100).roundToInt()}%" }) { v -> setAction { it.copy(brightness = v) } }
                        }
                        ActionType.OFF -> Text("These lights switch off.", style = MaterialTheme.typography.bodySmall)
                        ActionType.FADE -> FadeControls(a.fade, txs.holdMs) { f -> setAction { it.copy(fade = f(it.fade)) } }
                        ActionType.FLICKER -> FlickerControls(a.flicker, txs.holdMs) { f -> setAction { it.copy(flicker = f(it.flicker)) } }
                    }
                }
            }
        }
        val unassigned = lights.filter { l -> r.parts.none { l.id in it.lightIds } }
        OutlinedButton(onClick = { r = r.copy(parts = r.parts + RoutinePart()) }, enabled = unassigned.isNotEmpty()) {
            Text("+ Add another part")
        }
        if (unassigned.isNotEmpty() && r.parts.any { it.lightIds.isNotEmpty() }) {
            Text("Not in this routine: ${unassigned.joinToString { it.name }}", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { save() }, enabled = canSave) { Text("Save routine") }
            if (!isNew) DangerButton("Delete routine", "Delete the routine \"${r.name}\"?") {
                app.store.setRoutines(app.store.routines.value.filter { it.id != r.id })
                onDone()
            }
        }
        if (!canSave) Text("Give the routine a name and pick at least one light to save it.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))
    }
}

/** Light chips for one routine part. Lights already used by another part are not offered. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartLightPicker(
    lights: List<Light>, available: List<Light>, collections: List<com.arcflicker.data.LightCollection>,
    selected: Set<Int>, onChange: (Set<Int>) -> Unit,
) {
    if (lights.isEmpty()) { Text("Add lights on the Setup tab first."); return }
    val availIds = available.map { it.id }.toSet()
    CollectionChips(collections, available, selected) { ids -> onChange(ids intersect availIds) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = availIds.isNotEmpty() && selected == availIds, onClick = { onChange(if (selected == availIds) emptySet() else availIds) },
            label = { Text("All remaining") })
        available.forEach { l ->
            FilterChip(selected = l.id in selected, onClick = { onChange(if (l.id in selected) selected - l.id else selected + l.id) }, label = { Text(l.name) })
        }
    }
    if (available.size < lights.size) Text("Lights used in other parts aren't shown here.", style = MaterialTheme.typography.bodySmall)
}
