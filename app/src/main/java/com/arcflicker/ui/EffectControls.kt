package com.arcflicker.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.arcflicker.data.FadeMode
import com.arcflicker.data.FadeParams
import com.arcflicker.data.FlickerParams
import com.arcflicker.data.Presets
import kotlin.math.roundToInt

/** All flicker settings. Used by the Flicker tab and by routines. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlickerControls(p: FlickerParams, holdMs: Int, set: ((FlickerParams) -> FlickerParams) -> Unit) {
        Section("Presets")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Presets.all.forEach { (name, preset) -> AssistChip(onClick = { set { preset } }, label = { Text(name) }) }
        }

        Section("Steady light")
        ColorChips(p.baseColor) { c -> set { it.copy(baseColor = c) } }
        LabeledSlider("Brightness", p.baseBrightness, 0.05f..1f, { "${(it * 100).roundToInt()}%" }) { v -> set { it.copy(baseBrightness = v) } }

        Section("Timing")
        LabeledRange("Calm time between events", p.calmMinSec, p.calmMaxSec, 0.2f..30f, { "%.1f s".format(it) }) { a, b -> set { it.copy(calmMinSec = a, calmMaxSec = b) } }
        LabeledRange("Flickers per event", p.burstMin.toFloat(), p.burstMax.toFloat(), 1f..20f, { "${it.roundToInt()}" }, steps = 18) { a, b -> set { it.copy(burstMin = a.roundToInt(), burstMax = b.roundToInt()) } }
        LabeledRange("Flicker step length", p.stepMinMs.toFloat(), p.stepMaxMs.toFloat(), 20f..1000f, { "${it.roundToInt()} ms" }) { a, b -> set { it.copy(stepMinMs = a.roundToInt(), stepMaxMs = b.roundToInt()) } }
        if (p.stepMinMs < holdMs) {
            Text("Steps shorter than the ${holdMs} ms send time (Setup tab) get merged, so the shortest flickers are about ${holdMs} ms.", style = MaterialTheme.typography.bodySmall)
        }

        Section("Character")
        LabeledSlider("Dark level during flicker", p.dimLevel, 0f..0.6f, { if (it <= 0.01f) "off" else "${(it * 100).roundToInt()}%" }) { v -> set { it.copy(dimLevel = v) } }
        LabeledSlider("Colour flash chance", p.flashChance, 0f..1f, { "${(it * 100).roundToInt()}%" }) { v -> set { it.copy(flashChance = v) } }
        Text("Flash colours (each flash picks one at random; tap a colour to remove it)", style = MaterialTheme.typography.bodyMedium)
        PaletteEditor(p.flashColors) { list -> set { it.copy(flashColors = list) } }
        LabeledSlider("Blackout chance", p.blackoutChance, 0f..1f, { "${(it * 100).roundToInt()}%" }) { v -> set { it.copy(blackoutChance = v) } }
        LabeledSlider("Longest blackout", p.blackoutMaxSec, 0.3f..10f, { "%.1f s".format(it) }) { v -> set { it.copy(blackoutMaxSec = v) } }
        LabeledSlider("All-lights surge, about every", p.surgeEverySec, 0f..120f, { if (it < 1f) "never" else "${it.roundToInt()} s" }) { v -> set { it.copy(surgeEverySec = if (v < 1f) 0f else v) } }
        Text("A surge makes all the lights taking part flicker together.", style = MaterialTheme.typography.bodySmall)
}

/** All fade settings. Used by the Fade tab and by routines. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FadeControls(p: FadeParams, holdMs: Int, set: ((FadeParams) -> FadeParams) -> Unit) {
    val sec = { v: Float -> if (v < 10f) "%.1f s".format(v) else "${v.roundToInt()} s" }
        Section("Mode")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FadeMode.entries.forEach { m -> FilterChip(selected = p.mode == m, onClick = { set { it.copy(mode = m) } }, label = { Text(m.label) }) }
        }

        Section("Colours, in order")
        Text(
            if (p.mode == FadeMode.ON_OFF) "Each on/off cycle uses the next colour. Leave empty to keep the lights' current colour."
            else "Holds each colour, then fades to the next, looping back to the first. Add at least two. The same colour can appear more than once.",
            style = MaterialTheme.typography.bodySmall,
        )
        PaletteEditor(p.colors, allowDuplicates = true) { list -> set { it.copy(colors = list) } }
        LabeledSlider("Brightness", p.brightness, 0.05f..1f, { "${(it * 100).roundToInt()}%" }) { v -> set { it.copy(brightness = v) } }

        Section("Timing")
        if (p.mode == FadeMode.ON_OFF) {
            LabeledSlider("Fade on takes", p.fadeOnSec, 0f..30f, sec) { v -> set { it.copy(fadeOnSec = v) } }
            LabeledSlider("Stays on for", p.holdSec, 0f..60f, sec) { v -> set { it.copy(holdSec = v) } }
            LabeledSlider("Fade off takes", p.fadeOffSec, 0f..30f, sec) { v -> set { it.copy(fadeOffSec = v) } }
            LabeledSlider("Stays off for", p.offSec, 0f..60f, sec) { v -> set { it.copy(offSec = v) } }
        } else {
            LabeledSlider("Time on each colour", p.holdSec, 0f..60f, sec) { v -> set { it.copy(holdSec = v) } }
            LabeledSlider("Fade to next colour takes", p.fadeSec, 0f..30f, sec) { v -> set { it.copy(fadeSec = v) } }
            if (p.colors.size < 2) Text("Add at least two colours for colour fading.", color = MaterialTheme.colorScheme.error)
        }
        Text("Fades update about 10 times a second, whatever the send time on the Setup tab. Fading lights one by one (not all of them) updates a little less often when more lights are picked than the number of parallel broadcasts.",
            style = MaterialTheme.typography.bodySmall)
}
