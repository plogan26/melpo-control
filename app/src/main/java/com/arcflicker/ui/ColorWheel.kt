package com.arcflicker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.arcflicker.ArcApp
import com.arcflicker.data.LightColor
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Preset colour chips plus a "Colour wheel…" chip that opens [ColorWheelDialog]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorChips(selected: LightColor, includeKeep: Boolean = true, onPick: (LightColor) -> Unit) {
    var showWheel by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LightColor.presets.filter { includeKeep || !it.keep }.forEach { c ->
            FilterChip(selected = c == selected, onClick = { onPick(c) }, label = { Text(c.label) },
                leadingIcon = if (c.keep) null else ({ Swatch(c, 14) }))
        }
        FilterChip(
            selected = selected.isCustom, onClick = { showWheel = true },
            label = { Text(if (selected.isCustom) "Custom…" else "Colour wheel…") },
            leadingIcon = if (selected.isCustom) ({ Swatch(selected, 14) }) else null,
        )
    }
    if (showWheel) {
        ColorWheelDialog(
            initial = if (selected.keep || selected == LightColor.WHITE) LightColor.custom(255, 0, 0) else selected,
            onChange = onPick,
            onDismiss = { showWheel = false },
        )
    }
}

@Composable
internal fun Swatch(c: LightColor, sizeDp: Int) {
    Box(Modifier.size(sizeDp.dp).clip(CircleShape).background(c.preview()).border(1.dp, Color.Gray, CircleShape))
}


internal fun LightColor.preview(): Color =
    if (r == 0 && g == 0 && b == 0 && (warm > 0 || cold > 0)) Color(0xFFFFF4E0) else Color(r, g, b)

/** Hue/saturation wheel. Changes are sent live while you drag; brightness stays on its own slider. */
@Composable
fun ColorWheelDialog(
    initial: LightColor,
    onChange: (LightColor) -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = "Done",
    onCancel: (() -> Unit)? = null,
) {
    val hsv = remember {
        FloatArray(3).also { android.graphics.Color.RGBToHSV(initial.r, initial.g, initial.b, it) }
    }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    val color = remember(hue, sat) {
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 1f))
        LightColor.custom((argb shr 16) and 0xff, (argb shr 8) and 0xff, argb and 0xff)
    }

    AlertDialog(
        onDismissRequest = onCancel ?: onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(confirmLabel) } },
        dismissButton = onCancel?.let { { TextButton(onClick = it) { Text("Cancel") } } },
        title = { Text("Pick a colour") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                var size by remember { mutableStateOf(IntSize.Zero) }
                fun pick(p: Offset) {
                    val cx = size.width / 2f; val cy = size.height / 2f
                    val radius = min(cx, cy)
                    if (radius <= 0f) return
                    val dx = p.x - cx; val dy = p.y - cy
                    hue = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 360.0) % 360.0).toFloat()
                    sat = (hypot(dx, dy) / radius).coerceIn(0f, 1f)
                    val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 1f))
                    onChange(LightColor.custom((argb shr 16) and 0xff, (argb shr 8) and 0xff, argb and 0xff))
                }
                Canvas(
                    Modifier.size(260.dp)
                        .pointerInput(Unit) { size = this.size; detectTapGestures { pick(it) } }
                        .pointerInput(Unit) { detectDragGestures(onDragStart = { pick(it) }) { change, _ -> pick(change.position) } }
                ) {
                    size = IntSize(this.size.width.toInt(), this.size.height.toInt())
                    val radius = this.size.minDimension / 2f
                    // Sweep gradient runs clockwise from 3 o'clock, matching atan2 in screen coordinates.
                    drawCircle(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)), radius)
                    drawCircle(Brush.radialGradient(listOf(Color.White, Color.Transparent), center, radius), radius)
                    val a = Math.toRadians(hue.toDouble())
                    val pos = Offset(center.x + (cos(a) * sat * radius).toFloat(), center.y + (sin(a) * sat * radius).toFloat())
                    drawCircle(Color.Black, 13.dp.toPx(), pos, style = Stroke(3.dp.toPx()))
                    drawCircle(Color.White, 10.dp.toPx(), pos, style = Stroke(2.dp.toPx()))
                }
                Spacer(Modifier.height(12.dp))
                SavedColorsRow(color) { c ->
                    val h = FloatArray(3).also { android.graphics.Color.RGBToHSV(c.r, c.g, c.b, it) }
                    hue = h[0]; sat = h[1]
                    onChange(LightColor.custom(c.r, c.g, c.b))
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp, 24.dp).background(Color(color.r, color.g, color.b), RoundedCornerShape(4.dp)))
                    Spacer(Modifier.width(8.dp))
                    Text("R ${color.r}  G ${color.g}  B ${color.b}")
                }
                Text("Centre = whitish, edge = full colour. Use the brightness slider for dimming.", style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}

/** Edits a list of colours: tap one to remove it, tap a preset or the wheel to add one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaletteEditor(colors: List<LightColor>, allowDuplicates: Boolean = false, onChange: (List<LightColor>) -> Unit) {
    var showWheel by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<LightColor?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (colors.isEmpty()) Text("None: flashes use the steady colour.", style = MaterialTheme.typography.bodySmall)
        colors.forEachIndexed { i, c ->
            InputChip(
                selected = true,
                onClick = { onChange(colors.filterIndexed { j, _ -> j != i }) },
                label = { Text(if (c.isCustom) "R${c.r} G${c.g} B${c.b}" else c.label) },
                leadingIcon = { Swatch(c, 14) },
                trailingIcon = { Text("✕") },
            )
        }
    }
    Text("Add a colour:", style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LightColor.presets.filter { !it.keep && (allowDuplicates || it !in colors) }.forEach { c ->
            AssistChip(onClick = { onChange(colors + c) }, label = { Text(c.label) }, leadingIcon = { Swatch(c, 14) })
        }
        AssistChip(onClick = { picked = null; showWheel = true }, label = { Text("Colour wheel…") })
    }
    if (showWheel) {
        ColorWheelDialog(
            initial = LightColor.custom(255, 0, 0),
            onChange = { picked = it },
            confirmLabel = "Add",
            onDismiss = { picked?.let { onChange(colors + it) }; showWheel = false },
            onCancel = { showWheel = false },
        )
    }
}

/** "Saved colours" drop-down plus a Save button for the colour currently on the wheel. */
@Composable
private fun SavedColorsRow(current: LightColor, onPick: (LightColor) -> Unit) {
    val store = (LocalContext.current.applicationContext as ArcApp).store
    val saved by store.savedColors.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            OutlinedButton(onClick = { open = true }, enabled = saved.isNotEmpty()) {
                Text(if (saved.isEmpty()) "No saved colours" else "Saved colours ▾")
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                saved.forEach { c ->
                    DropdownMenuItem(
                        text = { Text("${c.label}   R${c.r} G${c.g} B${c.b}") },
                        leadingIcon = { Swatch(c, 18) },
                        onClick = { open = false; note = null; onPick(c) },
                    )
                }
            }
        }
        Button(onClick = { note = "Saved as \"${store.saveColor(current).label}\"" }) { Text("Save") }
    }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
