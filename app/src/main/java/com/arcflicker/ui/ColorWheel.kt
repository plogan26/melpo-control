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
import com.arcflicker.data.LightColor
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Preset colour chips plus a "Colour wheel…" chip that opens [ColorWheelDialog]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorChips(selected: LightColor, onPick: (LightColor) -> Unit) {
    var showWheel by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LightColor.presets.forEach { c ->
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
private fun Swatch(c: LightColor, sizeDp: Int) {
    Box(Modifier.size(sizeDp.dp).clip(CircleShape).background(c.preview()).border(1.dp, Color.Gray, CircleShape))
}


private fun LightColor.preview(): Color =
    if (r == 0 && g == 0 && b == 0 && (warm > 0 || cold > 0)) Color(0xFFFFF4E0) else Color(r, g, b)

/** Hue/saturation wheel. Changes are sent live while you drag; brightness stays on its own slider. */
@Composable
fun ColorWheelDialog(initial: LightColor, onChange: (LightColor) -> Unit, onDismiss: () -> Unit) {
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
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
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
