package com.arcflicker.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.arcflicker.ArcApp
import com.arcflicker.data.Backup
import com.arcflicker.flicker.EffectService
import java.time.LocalDate

/** Setup-tab section: save everything to a file, or load it back on a new install. */
@Composable
internal fun BackupSection(app: ArcApp) {
    val ctx = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Backup?>(null) }

    fun report(text: String, error: Boolean = false) { message = text; isError = error }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(app.store.exportBackup().toString(2).toByteArray()) }
        }.onSuccess { report("Backup saved. Copy the file to the other tablet (or keep it somewhere safe) and use Import there.") }
            .onFailure { report("Couldn't save the backup: ${it.message}", true) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            Backup.parse(text)
        }.onSuccess { pending = it; message = null }
            .onFailure { report(if (it is IllegalArgumentException) it.message ?: "Couldn't read that file." else "Couldn't read that file: ${it.message}", true) }
    }

    Section("4. Backup")
    Text("Export saves your mesh key, lights, collections, saved colours, routines, sequences, and Flicker, Fade and sending settings to one file. Import on a new install to get everything back.",
        style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { exporter.launch("melpo-control-backup-${LocalDate.now()}.json") }) { Text("Export…") }
        OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")) }) { Text("Import…") }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }

    pending?.let { b ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Replace everything?") },
            text = { Text("This backup has ${b.summary()}.\n\nImporting replaces everything currently in this app, and stops any effect that's running.") },
            confirmButton = {
                TextButton(onClick = {
                    EffectService.stop(ctx)
                    app.store.restore(b)
                    pending = null
                    report("Imported ${b.summary()}.")
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}
