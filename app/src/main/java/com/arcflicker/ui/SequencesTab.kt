package com.arcflicker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arcflicker.ArcApp
import com.arcflicker.data.LightColor
import com.arcflicker.data.SeqBlock
import com.arcflicker.data.SeqRow
import com.arcflicker.data.Sequence
import com.arcflicker.flicker.EffectService
import java.util.UUID
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Saved sequences (play / stop / edit) and the timeline editor. */
@Composable
fun SequencesTab(app: ArcApp) {
    var editing by remember { mutableStateOf<Sequence?>(null) }
    val draft = editing
    if (draft != null) {
        SequenceEditor(app, draft, onDone = { editing = null })
    } else {
        SequenceList(app, onEdit = { editing = it }, onNew = { editing = Sequence(UUID.randomUUID().toString(), "") })
    }
}

@Composable
private fun SequenceList(app: ArcApp, onEdit: (Sequence) -> Unit, onNew: () -> Unit) {
    val ctx = LocalContext.current
    val sequences by app.store.sequences.collectAsStateWithLifecycle()
    val runningId by EffectService.runningSequence.collectAsStateWithLifecycle()
    val pos by EffectService.position.collectAsStateWithLifecycle()
    val lights by app.store.lights.collectAsStateWithLifecycle()
    val names = lights.associate { it.id to it.name }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("A sequence is a timeline of when each light is on, half a second per square.", style = MaterialTheme.typography.bodySmall)
        if (sequences.isEmpty()) Text("No sequences yet.", style = MaterialTheme.typography.bodyMedium)
        sequences.forEach { s ->
            val running = s.id == runningId
            Card(
                Modifier.fillMaxWidth(),
                colors = if (running) CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors(),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(summary(s, names), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (running) Text("▶ Playing · ${timeLabel(pos ?: 0)} of ${s.lengthSec} s", style = MaterialTheme.typography.labelMedium)
                    }
                    PlayStopButton(running, enabled = s.rows.isNotEmpty(), onPlay = { EffectService.startSequence(ctx, s) }, onStop = { EffectService.stop(ctx) })
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = { onEdit(s) }) { Text("Edit") }
                }
            }
        }
        OutlinedButton(onClick = onNew) { Text("+ New sequence") }
    }
}

private fun summary(s: Sequence, names: Map<Int, String>): String {
    val who = s.rows.mapNotNull { names[it.lightId] }.let { if (it.size > 3) "${it.size} lights" else it.joinToString(", ") }.ifEmpty { "no lights" }
    return "${s.lengthSec} s · $who · ${if (s.loop) "loops" else "lights off at the end"}"
}

@Composable
private fun PlayStopButton(running: Boolean, enabled: Boolean, onPlay: () -> Unit, onStop: () -> Unit) {
    if (running) {
        Button(onClick = onStop, colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error)) { Text("■ Stop") }
    } else {
        Button(onClick = onPlay, enabled = enabled) { Text("▶ Play") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SequenceEditor(app: ArcApp, initial: Sequence, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val lights by app.store.lights.collectAsStateWithLifecycle()
    val runningId by EffectService.runningSequence.collectAsStateWithLifecycle()
    val pos by EffectService.position.collectAsStateWithLifecycle()
    var s by remember { mutableStateOf(initial) }
    val isNew = app.store.sequences.value.none { it.id == initial.id }
    val canSave = s.name.isNotBlank() && s.rows.isNotEmpty()
    val running = runningId == s.id
    val names = lights.associate { it.id to it.name }
    // New blocks take the colour and brightness last chosen.
    var lastColor by remember { mutableStateOf(LightColor.WHITE) }
    var lastBrightness by remember { mutableFloatStateOf(1f) }
    var editingBlock by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var confirmRemove by remember { mutableStateOf<Int?>(null) }

    // Edits made while this sequence plays are heard from the next step on.
    LaunchedEffect(s) { EffectService.updateSequence(s) }

    fun save() {
        val clean = s.copy(name = s.name.trim()).trimmed()
        val list = app.store.sequences.value
        app.store.setSequences(if (isNew) list + clean else list.map { if (it.id == clean.id) clean else it })
        onDone()
    }

    fun removeRow(id: Int) { s = s.copy(rows = s.rows.filter { it.lightId != id }) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (isNew) "New sequence" else "Edit sequence", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onDone) { Text("Cancel") }
            Button(onClick = { save() }, enabled = canSave) { Text("Save") }
        }
        OutlinedTextField(s.name, { s = s.copy(name = it.take(40)) }, Modifier.fillMaxWidth(), label = { Text("Sequence name") }, singleLine = true)

        Text("Lights", fontWeight = FontWeight.Bold)
        if (lights.isEmpty()) Text("Add lights on the Setup tab first.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            lights.forEach { l ->
                val row = s.rows.firstOrNull { it.lightId == l.id }
                FilterChip(
                    selected = row != null,
                    onClick = {
                        when {
                            row == null -> s = s.copy(rows = s.rows + SeqRow(l.id))
                            row.blocks.isEmpty() -> removeRow(l.id)
                            else -> confirmRemove = l.id
                        }
                    },
                    label = { Text(l.name) },
                )
            }
        }

        LabeledSlider("Length", s.lengthSec.toFloat(), 1f..Sequence.MAX_SEC.toFloat(), { "${it.roundToInt()} s" }, steps = Sequence.MAX_SEC - 2) {
            s = s.copy(lengthSec = it.roundToInt())
        }

        if (s.rows.isEmpty()) {
            Text("Pick one or more lights above to add them to the timeline.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text("Each square is half a second. Tap an empty square to turn a light on for it. Drag a block's ends to stretch it, or its middle to move it. Tap a block to change its colour or brightness, or to delete it. Gaps are off.",
                style = MaterialTheme.typography.bodySmall)
            Timeline(
                seq = s, names = names, playhead = if (running) pos else null,
                onChange = { s = it },
                newBlock = { step -> SeqBlock(step, step + 1, lastColor, lastBrightness) },
                onTapBlock = { r, b -> editingBlock = r to b },
            )
        }

        Text("At the end", fontWeight = FontWeight.Bold)
        Column(Modifier.fillMaxWidth()) {
            listOf(true to "Loop", false to "Turn the lights off").forEach { (loop, label) ->
                Row(
                    Modifier.fillMaxWidth().selectable(selected = s.loop == loop, role = Role.RadioButton) { s = s.copy(loop = loop) }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = s.loop == loop, onClick = null)
                    Spacer(Modifier.width(8.dp))
                    Text(label)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayStopButton(running, enabled = s.rows.isNotEmpty(), onPlay = { EffectService.startSequence(ctx, s) }, onStop = { EffectService.stop(ctx) })
            if (running) Text("${timeLabel(pos ?: 0)} of ${s.lengthSec} s. Changes are played as you make them.", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { save() }, enabled = canSave) { Text("Save sequence") }
            if (!isNew) DangerButton("Delete sequence", "Delete the sequence \"${s.name}\"?") {
                if (running) EffectService.stop(ctx)
                app.store.setSequences(app.store.sequences.value.filter { it.id != s.id })
                onDone()
            }
        }
        if (!canSave) Text("Give the sequence a name and pick at least one light to save it.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))
    }

    confirmRemove?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove ${names[id] ?: "this light"}?") },
            text = { Text("Its row and everything on it will be removed from the timeline.") },
            confirmButton = { TextButton(onClick = { removeRow(id); confirmRemove = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Keep") } },
        )
    }

    editingBlock?.let { (r, b) ->
        val block = s.rows.getOrNull(r)?.blocks?.getOrNull(b)
        if (block == null) { editingBlock = null; return@let }
        fun update(f: (SeqBlock) -> SeqBlock) {
            val nb = f(block)
            lastColor = nb.color; lastBrightness = nb.brightness
            s = s.copy(rows = s.rows.mapIndexed { i, row -> if (i != r) row else row.copy(blocks = row.blocks.mapIndexed { j, x -> if (j == b) nb else x }) })
        }
        AlertDialog(
            onDismissRequest = { editingBlock = null },
            title = { Text("${names[s.rows[r].lightId] ?: "Light"} · ${timeLabel(block.start)} to ${timeLabel(block.end)}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorChips(block.color, includeKeep = false) { c -> update { it.copy(color = c) } }
                    LabeledSlider("Brightness", block.brightness, 0.01f..1f, { "${(it * 100).roundToInt()}%" }) { v -> update { it.copy(brightness = v) } }
                }
            },
            confirmButton = { TextButton(onClick = { editingBlock = null }) { Text("Done") } },
            dismissButton = {
                TextButton(onClick = {
                    s = s.copy(rows = s.rows.mapIndexed { i, row -> if (i != r) row else row.copy(blocks = row.blocks.filterIndexed { j, _ -> j != b }) })
                    editingBlock = null
                }) { Text("Delete block", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
}

/** A step count as seconds, e.g. 25 → "12.5 s". */
private fun timeLabel(step: Int): String {
    val whole = step / Sequence.STEPS_PER_SEC
    return if (step % Sequence.STEPS_PER_SEC == 0) "$whole s" else "$whole.5 s"
}

private enum class Grip { LEFT, RIGHT, MOVE }

/**
 * The timeline: one row per light, one column per half second. Drags that start on a block edit it;
 * anything else scrolls the timeline sideways, and a plain tap on an empty square adds a block.
 */
@Composable
private fun Timeline(
    seq: Sequence,
    names: Map<Int, String>,
    playhead: Int?,
    onChange: (Sequence) -> Unit,
    newBlock: (Int) -> SeqBlock,
    onTapBlock: (row: Int, block: Int) -> Unit,
) {
    val density = LocalDensity.current
    val cellDp = 30.dp; val rowDp = 48.dp; val headerDp = 22.dp; val nameDp = 92.dp
    val cell = with(density) { cellDp.toPx() }
    val rowH = with(density) { rowDp.toPx() }
    val header = with(density) { headerDp.toPx() }
    val grip = with(density) { 14.dp.toPx() }
    val current by rememberUpdatedState(seq)
    val change by rememberUpdatedState(onChange)
    val add by rememberUpdatedState(newBlock)
    val tapBlock by rememberUpdatedState(onTapBlock)
    val measurer = rememberTextMeasurer()
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val strongLine = MaterialTheme.colorScheme.outline
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val stripe = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    val playColor = MaterialTheme.colorScheme.primary

    fun withBlocks(row: Int, blocks: List<SeqBlock>) =
        current.copy(rows = current.rows.mapIndexed { i, r -> if (i == row) r.copy(blocks = blocks.sortedBy { it.start }) else r })

    Row {
        Column(Modifier.width(nameDp)) {
            Spacer(Modifier.height(headerDp))
            seq.rows.forEach { r ->
                Box(Modifier.height(rowDp).fillMaxWidth().padding(end = 6.dp), contentAlignment = Alignment.CenterStart) {
                    Text(names[r.lightId] ?: "Light ${r.lightId}", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            Canvas(
                Modifier
                    .size(cellDp * seq.steps, headerDp + rowDp * seq.rows.size)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val q = current
                            val row = ((down.position.y - header) / rowH).toInt()
                            if (down.position.y < header || row !in q.rows.indices) return@awaitEachGesture
                            val sec = (down.position.x / cell).toInt().coerceIn(0, q.steps - 1)
                            val blocks = q.rows[row].blocks
                            val bi = blocks.indexOfFirst { down.position.x >= it.start * cell && down.position.x <= it.end * cell }
                            if (bi < 0) {
                                // Empty square: a tap adds a block; a drag belongs to the scroller.
                                var moved = false
                                while (true) {
                                    val c = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id } ?: break
                                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                                    if (!c.pressed) break
                                }
                                if (!moved && blocks.none { sec in it }) change(withBlocks(row, blocks + add(sec)))
                                return@awaitEachGesture
                            }
                            down.consume()
                            val b0 = blocks[bi]
                            val x0 = b0.start * cell; val x1 = b0.end * cell
                            val g = min(grip, (x1 - x0) / 3f)
                            val mode = when {
                                down.position.x < x0 + g -> Grip.LEFT
                                down.position.x > x1 - g -> Grip.RIGHT
                                else -> Grip.MOVE
                            }
                            val others = blocks.filterIndexed { j, _ -> j != bi }
                            val lo = others.filter { it.end <= b0.start }.maxOfOrNull { it.end } ?: 0
                            val hi = maxOf(others.filter { it.start >= b0.end }.minOfOrNull { it.start } ?: q.steps, b0.end)
                            var moved = false
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                val dx = c.position.x - down.position.x
                                if (abs(dx) > viewConfiguration.touchSlop) moved = true
                                if (moved) {
                                    val d = (dx / cell).roundToInt()
                                    val nb = when (mode) {
                                        Grip.LEFT -> b0.copy(start = (b0.start + d).coerceIn(lo, b0.end - 1))
                                        Grip.RIGHT -> b0.copy(end = (b0.end + d).coerceIn(b0.start + 1, hi))
                                        Grip.MOVE -> {
                                            val w = b0.end - b0.start
                                            val ns = (b0.start + d).coerceIn(lo, maxOf(lo, hi - w))
                                            b0.copy(start = ns, end = ns + w)
                                        }
                                    }
                                    val cur = current.rows.getOrNull(row)?.blocks ?: break
                                    if (cur.getOrNull(bi) != nb) change(withBlocks(row, cur.mapIndexed { j, x -> if (j == bi) nb else x }))
                                }
                                c.consume()
                            }
                            if (!moved) tapBlock(row, bi)
                        }
                    },
            ) {
                val h = size.height
                // row stripes
                seq.rows.indices.forEach { i ->
                    if (i % 2 == 0) drawRect(stripe, Offset(0f, header + i * rowH), Size(size.width, rowH))
                }
                playhead?.let { p -> drawRect(playColor.copy(alpha = 0.25f), Offset(p * cell, 0f), Size(cell, h)) }
                // step lines, second lines and labels every 5 s
                for (step in 0..seq.steps) {
                    val x = step * cell
                    val sec = step / Sequence.STEPS_PER_SEC
                    val whole = step % Sequence.STEPS_PER_SEC == 0
                    val major = whole && sec % 5 == 0
                    val color = when { major -> strongLine; whole -> lineColor; else -> lineColor.copy(alpha = 0.4f) }
                    drawLine(color, Offset(x, if (major) 0f else header * 0.6f), Offset(x, h), if (major) 1.5f * density.density else 1f)
                    if (major && step < seq.steps) {
                        drawText(measurer, "${sec}s", Offset(x + 3 * density.density, 0f), TextStyle(color = labelColor, fontSize = 11.sp))
                    }
                }
                // blocks
                val inset = 5 * density.density
                seq.rows.forEachIndexed { i, r ->
                    val top = header + i * rowH + inset
                    r.blocks.filter { it.start < seq.steps }.forEach { b ->
                        val x0 = b.start * cell + 1.5f * density.density
                        val x1 = min(b.end, seq.steps) * cell - 1.5f * density.density
                        val base = b.color.preview()
                        val fill = base.copy(alpha = 0.35f + 0.65f * b.brightness)
                        val radius = CornerRadius(6 * density.density)
                        drawRoundRect(fill, Offset(x0, top), Size(x1 - x0, rowH - 2 * inset), radius)
                        drawRoundRect(Color.Black.copy(alpha = 0.5f), Offset(x0, top), Size(x1 - x0, rowH - 2 * inset), radius, style = Stroke(1.5f * density.density))
                        // grips at both ends
                        val gx = 4 * density.density
                        val gy0 = top + (rowH - 2 * inset) * 0.3f; val gy1 = top + (rowH - 2 * inset) * 0.7f
                        drawLine(Color.Black.copy(alpha = 0.45f), Offset(x0 + gx, gy0), Offset(x0 + gx, gy1), 2 * density.density)
                        drawLine(Color.Black.copy(alpha = 0.45f), Offset(x1 - gx, gy0), Offset(x1 - gx, gy1), 2 * density.density)
                    }
                }
            }
        }
    }
}
