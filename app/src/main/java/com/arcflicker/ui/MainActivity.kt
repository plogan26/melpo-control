package com.arcflicker.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arcflicker.ArcApp
import com.arcflicker.ble.Target
import com.arcflicker.data.FlickerParams
import com.arcflicker.data.Light
import com.arcflicker.data.LightCollection
import com.arcflicker.data.LightColor
import com.arcflicker.data.Presets
import com.arcflicker.flicker.Effect
import com.arcflicker.flicker.EffectService
import com.arcflicker.data.FadeMode
import com.arcflicker.data.FadeParams
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ArcApp
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Root(app) }
            }
        }
    }
}

private val neededPermissions: Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= 31) {
        add(Manifest.permission.BLUETOOTH_ADVERTISE)
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

@Composable
private fun Root(app: ArcApp) {
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(Unit) { permLauncher.launch(neededPermissions) }
    var tab by rememberSaveable { mutableIntStateOf(if (app.store.key.value == null) 3 else 0) }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TabRow(selectedTabIndex = tab) {
            listOf("Lights", "Flicker", "Fade", "Setup").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        StatusBanner(app)
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> LightsTab(app)
                1 -> FlickerTab(app)
                2 -> FadeTab(app)
                else -> SetupTab(app)
            }
        }
    }
}

@Composable
private fun StatusBanner(app: ArcApp) {
    val ctx = LocalContext.current
    val error by app.transmitter.error.collectAsStateWithLifecycle()
    val key by app.store.key.collectAsStateWithLifecycle()
    val btOn = remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            btOn.value = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
            delay(1500)
        }
    }
    val msg = when {
        !btOn.value -> "Bluetooth is off."
        key == null -> "No mesh key yet. Set it on the Setup tab."
        else -> error
    } ?: return
    Card(Modifier.fillMaxWidth().padding(8.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(msg, Modifier.weight(1f))
            if (!btOn.value) {
                TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                }) { Text("Turn on") }
            } else if (key != null) {
                TextButton(onClick = { app.transmitter.reset() }) { Text("Retry") }
            }
        }
    }
}

// ------------------------------------------------------------------ Lights tab

@Composable
private fun LightsTab(app: ArcApp) {
    val lights by app.store.lights.collectAsStateWithLifecycle()
    val tx = app.transmitter
    val sent by tx.sent.collectAsStateWithLifecycle()
    val working by tx.workingAdvertisers.collectAsStateWithLifecycle()
    val txs by app.store.tx.collectAsStateWithLifecycle()
    val key by app.store.key.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Diagnostics: commands sent $sent · broadcasters working $working · send time ${txs.holdMs} ms · key ${key?.let { Fastcon.keyToString(it) } ?: "none"}",
            style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
        )
        GroupCard(app, lights)
        if (lights.isEmpty()) Text("No lights added yet. Add them on the Setup tab.")
        lights.forEach { LightCard(app, it) }
    }
}

/** Controls a chosen set of lights together: colour, brightness, on/off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupCard(app: ArcApp, lights: List<Light>) {
    val tx = app.transmitter
    val stored by app.store.groupSelection.collectAsStateWithLifecycle()
    val allIds = lights.map { it.id }
    // Nothing saved yet means "all lights"
    val selected = (stored ?: allIds.toSet()).filter { it in allIds }.toSet()
    val everyone = allIds.isNotEmpty() && selected.size == allIds.size
    var brightness by remember { mutableFloatStateOf(1f) }
    var color by remember { mutableStateOf(LightColor.KEEP) }

    fun send(data: IntArray) {
        when {
            selected.isEmpty() -> return
            // One broadcast for everybody, so they all change at the same instant
            everyone -> tx.send(Target.ALL, data)
            else -> selected.sorted().forEach { tx.send(Target.Light(it), data) }
        }
    }

    Card {
        Column(Modifier.padding(12.dp)) {
            Text("Several lights at once", style = MaterialTheme.typography.titleMedium)
            val collections by app.store.collections.collectAsStateWithLifecycle()
            LightSelector(lights, stored, collections, app.store::setGroupSelection)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { send(color.at(brightness)) }, enabled = selected.isNotEmpty()) { Text("On") }
                OutlinedButton(onClick = { send(Fastcon.lightOff()) }, enabled = selected.isNotEmpty()) { Text("Off") }
            }
            LabeledSlider("Brightness", brightness, 0.01f..1f, { "${(it * 100).roundToInt()}%" }) {
                brightness = it; send(color.at(it))
            }
            ColorChips(color) { color = it; send(it.at(brightness)) }
        }
    }
}

@Composable
private fun LightCard(app: ArcApp, light: Light) {
    val tx = app.transmitter
    val scope = rememberCoroutineScope()
    var brightness by remember { mutableFloatStateOf(1f) }
    var color by remember { mutableStateOf(LightColor.KEEP) }
    val target = Target.Light(light.id)
    Card {
        Column(Modifier.padding(12.dp)) {
            Text("${light.name}  (id ${light.id})", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { tx.send(target, color.at(brightness)) }) { Text("On") }
                OutlinedButton(onClick = { tx.send(target, Fastcon.lightOff()) }) { Text("Off") }
                OutlinedButton(onClick = {
                    scope.launch {
                        repeat(3) {
                            tx.send(target, Fastcon.lightOff()); delay(400)
                            tx.send(target, LightColor.ARC.at(1f)); delay(400)
                        }
                        tx.send(target, color.at(brightness))
                    }
                }) { Text("Identify") }
            }
            LabeledSlider("Brightness", brightness, 0.01f..1f, { "${(it * 100).roundToInt()}%" }) {
                brightness = it; tx.send(target, color.at(it))
            }
            ColorChips(color) { color = it; tx.send(target, it.at(brightness)) }
        }
    }
}

// ------------------------------------------------------------------ Flicker tab

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlickerTab(app: ArcApp) {
    val ctx = LocalContext.current
    val effect by EffectService.running.collectAsStateWithLifecycle()
    val running = effect == Effect.FLICKER
    val p by app.store.params.collectAsStateWithLifecycle()
    val lights by app.store.lights.collectAsStateWithLifecycle()
    val txs by app.store.tx.collectAsStateWithLifecycle()
    fun set(f: (FlickerParams) -> FlickerParams) = app.store.setParams(f(app.store.params.value))

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { if (running) EffectService.stop(ctx) else EffectService.start(ctx, Effect.FLICKER) },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            enabled = running || lights.any { it.inFlicker },
            colors = if (running) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
        ) { Text(if (running) "STOP FLICKER" else "START FLICKER", fontWeight = FontWeight.Bold) }
        if (running) Text("Changes below apply live. Changing which lights take part needs a stop and start.", style = MaterialTheme.typography.bodySmall)
        if (effect == Effect.FADE) Text("Fade is running. Starting Flicker will stop it.", style = MaterialTheme.typography.bodySmall)

        Section("Presets")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Presets.all.forEach { (name, preset) -> AssistChip(onClick = { app.store.setParams(preset) }, label = { Text(name) }) }
        }

        Section("Lights taking part")
        if (lights.isEmpty()) Text("Add lights on the Setup tab first.")
        val collections by app.store.collections.collectAsStateWithLifecycle()
        CollectionChips(collections, lights, lights.filter { it.inFlicker }.map { it.id }.toSet()) { ids ->
            app.store.setLights(app.store.lights.value.map { it.copy(inFlicker = it.id in ids) })
        }
        lights.forEach { l ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(l.inFlicker, onCheckedChange = { c ->
                    app.store.setLights(app.store.lights.value.map { if (it.id == l.id) it.copy(inFlicker = c) else it })
                })
                Text("${l.name} (id ${l.id})")
            }
        }

        Section("Steady light")
        ColorChips(p.baseColor) { c -> set { it.copy(baseColor = c) } }
        LabeledSlider("Brightness", p.baseBrightness, 0.05f..1f, { "${(it * 100).roundToInt()}%" }) { v -> set { it.copy(baseBrightness = v) } }

        Section("Timing")
        LabeledRange("Calm time between events", p.calmMinSec, p.calmMaxSec, 0.2f..30f, { "%.1f s".format(it) }) { a, b -> set { it.copy(calmMinSec = a, calmMaxSec = b) } }
        LabeledRange("Flickers per event", p.burstMin.toFloat(), p.burstMax.toFloat(), 1f..20f, { "${it.roundToInt()}" }, steps = 18) { a, b -> set { it.copy(burstMin = a.roundToInt(), burstMax = b.roundToInt()) } }
        LabeledRange("Flicker step length", p.stepMinMs.toFloat(), p.stepMaxMs.toFloat(), 20f..1000f, { "${it.roundToInt()} ms" }) { a, b -> set { it.copy(stepMinMs = a.roundToInt(), stepMaxMs = b.roundToInt()) } }
        if (p.stepMinMs < txs.holdMs) {
            Text("Steps shorter than the ${txs.holdMs} ms send time (Setup tab) get merged, so the shortest flickers are about ${txs.holdMs} ms.", style = MaterialTheme.typography.bodySmall)
        }

        Section("Character")
        LabeledSlider("Dark level during flicker", p.dimLevel, 0f..0.6f, { if (it <= 0.01f) "off" else "${(it * 100).roundToInt()}%" }) { v -> set { it.copy(dimLevel = v) } }
        LabeledSlider("Colour flash chance", p.flashChance, 0f..1f, { "${(it * 100).roundToInt()}%" }) { v -> set { it.copy(flashChance = v) } }
        Text("Flash colours (each flash picks one at random; tap a colour to remove it)", style = MaterialTheme.typography.bodyMedium)
        PaletteEditor(p.flashColors) { list -> set { it.copy(flashColors = list) } }
        LabeledSlider("Blackout chance", p.blackoutChance, 0f..1f, { "${(it * 100).roundToInt()}%" }) { v -> set { it.copy(blackoutChance = v) } }
        LabeledSlider("Longest blackout", p.blackoutMaxSec, 0.3f..10f, { "%.1f s".format(it) }) { v -> set { it.copy(blackoutMaxSec = v) } }
        LabeledSlider("All-lights surge, about every", p.surgeEverySec, 0f..120f, { if (it < 1f) "never" else "${it.roundToInt()} s" }) { v -> set { it.copy(surgeEverySec = if (v < 1f) 0f else v) } }
        Text("A surge makes every light in the BRMesh \"All\" group flicker together.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))
    }
}

// ------------------------------------------------------------------ Setup tab

@Composable
private fun SetupTab(app: ArcApp) {
    val key by app.store.key.collectAsStateWithLifecycle()
    val lights by app.store.lights.collectAsStateWithLifecycle()
    val tx by app.store.tx.collectAsStateWithLifecycle()
    val working by app.transmitter.workingAdvertisers.collectAsStateWithLifecycle()
    val sniffRunning by app.sniffer.running.collectAsStateWithLifecycle()
    val sniffed by app.sniffer.result.collectAsStateWithLifecycle()
    var keyText by remember(key) { mutableStateOf(key?.let { Fastcon.keyToString(it) } ?: "") }
    var sniffError by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { app.sniffer.stop() } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section("1. Mesh key")
        Text("Your BRMesh app created an 8-character key that every one of your lights listens for. This app needs the same key.", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(keyText, { keyText = it.trim() }, Modifier.weight(1f), label = { Text("Mesh key (8 hex digits)") },
                singleLine = true, isError = keyText.isNotEmpty() && Fastcon.parseKey(keyText) == null,
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace))
            Spacer(Modifier.width(8.dp))
            Button(onClick = { Fastcon.parseKey(keyText)?.let { app.store.setKey(it) } }, enabled = Fastcon.parseKey(keyText) != null) { Text("Save") }
        }
        if (key != null) Text("Saved key: ${Fastcon.keyToString(key!!)}", fontFamily = FontFamily.Monospace)

        Text("Option A: listen for it", fontWeight = FontWeight.Bold)
        Text("Start listening, then switch a light on and off with the BRMesh app on ANOTHER phone or tablet (a phone usually can't hear itself). The lights may also repeat commands, so it can work with one phone. Close this app's flicker effect first.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { if (sniffRunning) app.sniffer.stop() else sniffError = app.sniffer.start() }) {
                Text(if (sniffRunning) "Stop listening" else "Start listening")
            }
        }
        sniffError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (sniffRunning && sniffed == null) Text("Listening… nothing heard yet.")
        sniffed?.let { s ->
            Card {
                Column(Modifier.padding(12.dp)) {
                    Text("Heard key ${s.key} (${s.packets} packets)", fontFamily = FontFamily.Monospace)
                    if (s.lightIds.isNotEmpty()) Text("Light ids seen: ${s.lightIds.sorted().joinToString()}")
                    SelectionContainer { Text("Last command: ${s.lastCommand}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { Fastcon.parseKey(s.key)?.let { app.store.setKey(it) } }) { Text("Use this key") }
                        if (s.lightIds.isNotEmpty()) OutlinedButton(onClick = {
                            val have = app.store.lights.value
                            app.store.setLights(have + s.lightIds.filter { id -> have.none { it.id == id } }.map { Light(it, "Light $it") })
                        }) { Text("Add these lights") }
                    }
                }
            }
        }

        Text("Option B: read it with a computer (always works)", fontWeight = FontWeight.Bold)
        SelectionContainer {
            Text(
                "1. On the phone with BRMesh: Settings → About phone → tap Build number 7 times, then Developer options → USB debugging ON.\n" +
                    "2. Connect to a computer that has Android platform-tools (adb) installed.\n" +
                    "3. Run:  adb logcat | grep -i \"jyq_helper\"\n" +
                    "4. Toggle a light in BRMesh. A line containing  payload: …  key: XXXXXXXX  appears. The 8 characters after \"key:\" are the mesh key.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Section("2. Lights")
        Text("Lights are numbered 1, 2, 3… in the order you added them in BRMesh. Add them here, then use Identify on the Lights tab to see which is which.", style = MaterialTheme.typography.bodySmall)
        lights.forEach { l ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                var name by remember(l) { mutableStateOf(l.name) }
                Text("id ${l.id}", Modifier.width(52.dp))
                OutlinedTextField(name, { name = it }, Modifier.weight(1f), singleLine = true)
                TextButton(onClick = { app.store.setLights(lights.map { if (it.id == l.id) it.copy(name = name) else it }) }, enabled = name != l.name) { Text("Rename") }
                TextButton(onClick = { app.store.setLights(lights.filter { it.id != l.id }) }) { Text("Remove") }
            }
        }
        var newId by remember { mutableStateOf("") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(newId, { newId = it.filter(Char::isDigit).take(3) }, Modifier.width(120.dp), label = { Text("Light id") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Spacer(Modifier.width(8.dp))
            val id = newId.toIntOrNull()
            Button(onClick = { app.store.setLights(lights + Light(id!!, "Light $id")); newId = "" },
                enabled = id != null && id in 1..255 && lights.none { it.id == id }) { Text("Add") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = {
                val have = lights.map { it.id }.toSet()
                app.store.setLights(lights + (1..4).filter { it !in have }.map { Light(it, "Light $it") })
            }) { Text("Add 1–4") }
        }

        DangerButton("Remove all lights", "Remove all ${lights.size} lights from this app? (They stay paired in BRMesh.)", enabled = lights.isNotEmpty()) {
            app.store.setLights(emptyList())
        }

        CollectionsEditor(app, lights)

        Section("Saved colours")
        val saved by app.store.savedColors.collectAsStateWithLifecycle()
        Text(if (saved.isEmpty()) "No saved colours. Use Save in the colour wheel to add some." else "${saved.size} saved: " + saved.joinToString { it.label },
            style = MaterialTheme.typography.bodySmall)
        DangerButton("Remove all saved colours", "Delete all ${saved.size} saved custom colours?", enabled = saved.isNotEmpty()) {
            app.store.setSavedColors(emptyList())
        }

        Section("3. Sending")
        LabeledSlider("Send time per command", tx.holdMs.toFloat(), 60f..2000f, { "${it.roundToInt()} ms" }) { v ->
            app.store.setTx(tx.copy(holdMs = v.roundToInt()))
        }
        Text("How long each command is broadcast. Raise it if lights sometimes miss a command; lower it for snappier flicker.", style = MaterialTheme.typography.bodySmall)
        LabeledSlider("Parallel broadcasters", tx.parallel.toFloat(), 1f..4f, { "${it.roundToInt()}" }, steps = 2) { v ->
            if (v.roundToInt() != tx.parallel) app.store.setTx(tx.copy(parallel = v.roundToInt()))
        }
        Text("Lets several lights change at the same moment. Currently working: $working (they start on first use; some phones only allow 1).", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))
    }
}

// ------------------------------------------------------------------ widgets

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun LabeledSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String,
    steps: Int = 0, onChange: (Float) -> Unit,
) {
    Column {
        Row { Text(label, Modifier.weight(1f)); Text(format(value)) }
        Slider(value.coerceIn(range), onChange, valueRange = range, steps = steps)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LabeledRange(
    label: String, lo: Float, hi: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String,
    steps: Int = 0, onChange: (Float, Float) -> Unit,
) {
    Column {
        Row { Text(label, Modifier.weight(1f)); Text("${format(lo)} – ${format(hi)}") }
        RangeSlider(lo.coerceIn(range)..hi.coerceIn(range), { onChange(it.start, it.endInclusive) }, valueRange = range, steps = steps)
    }
}

/** Chips to choose lights: "All" plus one per light. [stored] null means never chosen (= all). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LightSelector(lights: List<Light>, stored: Set<Int>?, collections: List<LightCollection>, onChange: (Set<Int>) -> Unit) {
    val allIds = lights.map { it.id }
    val selected = (stored ?: allIds.toSet()).filter { it in allIds }.toSet()
    val everyone = allIds.isNotEmpty() && selected.size == allIds.size
    CollectionChips(collections, lights, selected, onChange)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = everyone, onClick = { onChange(if (everyone) emptySet() else allIds.toSet()) }, label = { Text("All") })
        lights.forEach { l ->
            FilterChip(selected = l.id in selected, onClick = {
                onChange(if (l.id in selected) selected - l.id else selected + l.id)
            }, label = { Text(l.name) })
        }
    }
    Text(
        when {
            lights.isEmpty() -> "Add lights on the Setup tab first."
            selected.isEmpty() -> "Tap lights above to choose which ones to control."
            everyone -> "All lights change together (sent to BRMesh's \"All\" group)."
            else -> "${selected.size} of ${allIds.size} lights selected."
        },
        style = MaterialTheme.typography.bodySmall,
    )
}

/** A red outlined button that asks for confirmation before doing something destructive. */
@Composable
private fun DangerButton(label: String, question: String, enabled: Boolean = true, action: () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { ask = true }, enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(label) }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        text = { Text(question) },
        confirmButton = { TextButton(onClick = { action(); ask = false }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } },
    )
}

// ------------------------------------------------------------------ Fade tab

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FadeTab(app: ArcApp) {
    val ctx = LocalContext.current
    val effect by EffectService.running.collectAsStateWithLifecycle()
    val running = effect == Effect.FADE
    val p by app.store.fade.collectAsStateWithLifecycle()
    val lights by app.store.lights.collectAsStateWithLifecycle()
    val sel by app.store.fadeSelection.collectAsStateWithLifecycle()
    val txs by app.store.tx.collectAsStateWithLifecycle()
    val anySelected = lights.any { it.id in (sel ?: lights.map { l -> l.id }.toSet()) }
    fun set(f: (FadeParams) -> FadeParams) = app.store.setFade(f(app.store.fade.value))
    val sec = { v: Float -> if (v < 10f) "%.1f s".format(v) else "${v.roundToInt()} s" }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { if (running) EffectService.stop(ctx) else EffectService.start(ctx, Effect.FADE) },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            enabled = running || anySelected,
            colors = if (running) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
        ) { Text(if (running) "STOP FADE" else "START FADE", fontWeight = FontWeight.Bold) }
        if (running) Text("Timing and colour changes apply live. Changing which lights take part needs a stop and start.", style = MaterialTheme.typography.bodySmall)
        if (effect == Effect.FLICKER) Text("Flicker is running. Starting Fade will stop it.", style = MaterialTheme.typography.bodySmall)

        Section("Lights")
        val collections by app.store.collections.collectAsStateWithLifecycle()
        LightSelector(lights, sel, collections, app.store::setFadeSelection)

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
        Text("Fades move in steps of about ${txs.holdMs} ms (the send time on the Setup tab). Lower it for smoother fades if your lights keep up.",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))
    }
}

/** One chip per collection; tapping selects exactly that collection's lights. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollectionChips(collections: List<LightCollection>, lights: List<Light>, selected: Set<Int>, onChange: (Set<Int>) -> Unit) {
    val known = lights.map { it.id }.toSet()
    val usable = collections.map { it to (it.ids intersect known) }.filter { it.second.isNotEmpty() }
    if (usable.isEmpty()) return
    Text("Collections:", style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        usable.forEach { (c, ids) ->
            FilterChip(selected = selected == ids, onClick = { onChange(ids) }, label = { Text("${c.name} (${ids.size})") })
        }
    }
}

/** Setup-tab section to create collections, choose their lights, and delete them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollectionsEditor(app: ArcApp, lights: List<Light>) {
    val collections by app.store.collections.collectAsStateWithLifecycle()
    fun update(list: List<LightCollection>) = app.store.setCollections(list)

    Section("Collections")
    Text("Name a group of lights, such as Basement, then tap lights to add or remove them. Collections show up on the Lights, Flicker and Fade tabs.",
        style = MaterialTheme.typography.bodySmall)
    collections.forEachIndexed { i, c ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    DangerButton("Delete", "Delete the collection \"${c.name}\"? The lights themselves are kept.") {
                        update(collections.filterIndexed { j, _ -> j != i })
                    }
                }
                if (lights.isEmpty()) Text("Add lights first.", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    lights.forEach { l ->
                        val inIt = l.id in c.ids
                        FilterChip(selected = inIt, onClick = {
                            update(collections.mapIndexed { j, x -> if (j == i) x.copy(ids = if (inIt) x.ids - l.id else x.ids + l.id) else x })
                        }, label = { Text(l.name) })
                    }
                }
            }
        }
    }
    var newName by remember { mutableStateOf("") }
    val clean = newName.trim()
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(newName, { newName = it.take(30) }, Modifier.weight(1f), label = { Text("New collection name") }, singleLine = true)
        Spacer(Modifier.width(8.dp))
        Button(onClick = { update(collections + LightCollection(clean, emptySet())); newName = "" },
            enabled = clean.isNotEmpty() && collections.none { it.name.equals(clean, ignoreCase = true) }) { Text("Create") }
    }
    DangerButton("Remove all collections", "Delete all ${collections.size} collections? The lights themselves are kept.", enabled = collections.isNotEmpty()) {
        update(emptyList())
    }
}
