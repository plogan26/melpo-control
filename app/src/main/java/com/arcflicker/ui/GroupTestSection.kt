package com.arcflicker.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arcflicker.ArcApp
import com.arcflicker.ble.Target
import com.arcflicker.data.LightColor
import com.arcflicker.protocol.Fastcon

/**
 * Experiment: send one command to a BRMesh group number and see which lights react.
 * If BRMesh groups work, collections could later be sent as a single broadcast.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupTestSection(app: ArcApp) {
    val sniffed by app.sniffer.result.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("1") }
    val group = text.toIntOrNull()?.takeIf { it in 0..255 }
    var last by remember { mutableStateOf<String?>(null) }

    fun send(label: String, data: IntArray) {
        val g = group ?: return
        app.transmitter.send(Target.Group(g), data, minHoldMs = 500)
        last = "Sent $label to group $g."
    }

    Section("Test: BRMesh groups")
    Text("Checks whether one broadcast can reach a group you made in the BRMesh app.", style = MaterialTheme.typography.bodySmall)
    Text("1. In the BRMesh app, make a group (room) with a few of your lights.\n" +
        "2. Above, tap Start listening, then switch that group on and off in BRMesh on another phone or tablet. " +
        "The group's number shows up as \"Group ids seen\".\n" +
        "3. Enter the number here and tap a colour. If only that group's lights change, together, groups work.",
        style = MaterialTheme.typography.bodySmall)
    sniffed?.groupIds?.takeIf { it.isNotEmpty() }?.let {
        Text("Heard so far: ${it.sorted().joinToString { g -> if (g == 0) "0 (All)" else "$g" }}", fontWeight = FontWeight.Bold)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(text, { text = it.filter(Char::isDigit).take(3) }, Modifier.width(140.dp), label = { Text("Group number") },
            singleLine = true, isError = group == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Spacer(Modifier.width(8.dp))
        Text(if (group == 0) "0 is BRMesh's \"All\" group." else "", style = MaterialTheme.typography.bodySmall)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val red = LightColor.presets.first { it.label == "Red" }
        val blue = LightColor.presets.first { it.label == "Blue" }
        Button(onClick = { send("red", red.at(1f)) }, enabled = group != null) { Text("Red") }
        Button(onClick = { send("blue", blue.at(1f)) }, enabled = group != null) { Text("Blue") }
        Button(onClick = { send("white", LightColor.WHITE.at(1f)) }, enabled = group != null) { Text("White") }
        OutlinedButton(onClick = { send("off", Fastcon.lightOff()) }, enabled = group != null) { Text("Off") }
    }
    last?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
