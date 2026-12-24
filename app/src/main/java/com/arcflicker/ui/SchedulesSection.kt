package com.arcflicker.ui

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.arcflicker.ArcApp
import com.arcflicker.data.Routine
import com.arcflicker.data.Schedule
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

private val timeFmt = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val dateFmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
private val nextFmt = DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a")

internal fun daysLabel(days: Set<DayOfWeek>): String = when (days) {
    Schedule.EVERY_DAY -> "Every day"
    Schedule.WEEKDAYS -> "Weekdays"
    Schedule.WEEKEND -> "Weekends"
    emptySet<DayOfWeek>() -> "No days picked"
    else -> days.sortedBy { it.value }.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
}

private fun whenLabel(s: Schedule): String =
    s.date?.let { "Once, ${it.format(dateFmt)}" } ?: daysLabel(s.days)

/** Schedules list for the Routines tab: run a routine at a time of day, on chosen days or once. */
@Composable
internal fun SchedulesSection(app: ArcApp) {
    val schedules by app.store.schedules.collectAsStateWithLifecycle()
    val routines by app.store.routines.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Schedule?>(null) }
    val now = ZonedDateTime.now()

    Text("Schedules", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
    Text("Run a routine by itself at a set time, on chosen days or once. Your phone or tablet needs to be on, near the lights and with Bluetooth on.",
        style = MaterialTheme.typography.bodySmall)
    BackgroundCheck()
    if (schedules.isEmpty()) Text("No schedules yet.", style = MaterialTheme.typography.bodyMedium)
    schedules.sortedBy { it.hour * 60 + it.minute }.forEach { s ->
        val routine = routines.firstOrNull { it.id == s.routineId }
        val next = if (routine != null) s.nextRun(now) else null
        Card(Modifier.fillMaxWidth().clickable { editing = s }) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.time.format(timeFmt), style = MaterialTheme.typography.headlineSmall)
                    Text("${whenLabel(s)} · ${routine?.name ?: "(routine was deleted)"}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        when {
                            routine == null -> "Won't run: pick another routine."
                            !s.enabled -> if (s.isOnce) "Off (already ran, or turned off)" else "Off"
                            next == null -> "Won't run again."
                            else -> "Next: ${next.format(nextFmt)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = s.enabled, onCheckedChange = { on ->
                    app.store.setSchedules(app.store.schedules.value.map { if (it.id == s.id) it.copy(enabled = on) else it })
                })
            }
        }
    }
    OutlinedButton(onClick = {
        editing = Schedule(UUID.randomUUID().toString(), routines.firstOrNull()?.id ?: "")
    }, enabled = routines.isNotEmpty()) { Text("+ Add schedule") }
    if (routines.isEmpty()) Text("Make a routine first.", style = MaterialTheme.typography.bodySmall)

    editing?.let { s -> ScheduleEditor(app, s, routines) { editing = null } }
}

/** Samsung (and Android) may put the app to sleep, which can stop schedules. Offer to allow it to run. */
@Composable
private fun BackgroundCheck() {
    val ctx = LocalContext.current
    val pm = ctx.getSystemService(PowerManager::class.java)
    var allowed by remember { mutableStateOf(pm?.isIgnoringBatteryOptimizations(ctx.packageName) != false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { allowed = pm?.isIgnoringBatteryOptimizations(ctx.packageName) != false }
    }
    if (!allowed) {
        Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Battery saving may block schedules and the watch", fontWeight = FontWeight.Bold)
                Text("Let Melpo Control run in the background so schedules go off on time and the watch can start routines.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = {
                    runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
                    }
                }) { Text("Allow") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditor(app: ArcApp, initial: Schedule, routines: List<Routine>, onDone: () -> Unit) {
    var s by remember { mutableStateOf(initial) }
    val isNew = app.store.schedules.value.none { it.id == initial.id }
    var pickTime by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var routineMenu by remember { mutableStateOf(false) }
    val routine = routines.firstOrNull { it.id == s.routineId }

    fun save() {
        val clean = s.copy(enabled = true)
        val list = app.store.schedules.value
        app.store.setSchedules(if (isNew) list + clean else list.map { if (it.id == clean.id) clean else it })
        onDone()
    }

    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(0.92f)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (isNew) "New schedule" else "Edit schedule", style = MaterialTheme.typography.titleLarge)

                Text("Routine", fontWeight = FontWeight.Bold)
                Box {
                    OutlinedButton(onClick = { routineMenu = true }) { Text((routine?.name ?: "Pick a routine") + "  ▾") }
                    DropdownMenu(expanded = routineMenu, onDismissRequest = { routineMenu = false }) {
                        routines.forEach { r ->
                            DropdownMenuItem(text = { Text(r.name) }, onClick = { s = s.copy(routineId = r.id); routineMenu = false })
                        }
                    }
                }

                Text("Time", fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { pickTime = true }) { Text(s.time.format(timeFmt), style = MaterialTheme.typography.headlineSmall) }

                Text("When", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !s.isOnce, onClick = { s = s.copy(date = null, days = s.days.ifEmpty { Schedule.WEEKDAYS }) }, label = { Text("Repeat on days") })
                    FilterChip(selected = s.isOnce, onClick = {
                        if (!s.isOnce) s = s.copy(date = if (s.time.isAfter(java.time.LocalTime.now())) LocalDate.now() else LocalDate.now().plusDays(1))
                    }, label = { Text("Once") })
                }
                if (s.isOnce) {
                    OutlinedButton(onClick = { pickDate = true }) { Text(s.date!!.format(dateFmt)) }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DayOfWeek.entries.forEach { d ->
                            FilterChip(
                                selected = d in s.days,
                                onClick = { s = s.copy(days = if (d in s.days) s.days - d else s.days + d) },
                                label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Weekdays" to Schedule.WEEKDAYS, "Weekends" to Schedule.WEEKEND, "Every day" to Schedule.EVERY_DAY).forEach { (label, set) ->
                            AssistChip(onClick = { s = s.copy(days = set) }, label = { Text(label) })
                        }
                    }
                }
                val next = s.copy(enabled = true).nextRun(ZonedDateTime.now())
                Text(
                    when {
                        routine == null -> "Pick a routine."
                        !s.isOnce && s.days.isEmpty() -> "Pick at least one day."
                        next == null -> "That time has already passed."
                        else -> "Runs \"${routine.name}\" ${whenLabel(s).replaceFirstChar { it.lowercase() }} at ${s.time.format(timeFmt)}. Next: ${next.format(nextFmt)}."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isNew) TextButton(onClick = {
                        app.store.setSchedules(app.store.schedules.value.filter { it.id != s.id }); onDone()
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDone) { Text("Cancel") }
                    Button(onClick = { save() }, enabled = routine != null && next != null) { Text("Save") }
                }
            }
        }
    }

    if (pickTime) {
        val state = rememberTimePickerState(s.hour, s.minute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = { TextButton(onClick = { s = s.copy(hour = state.hour, minute = state.minute); pickTime = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
    if (pickDate) {
        val today = LocalDate.now()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (s.date ?: today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isBefore(today)
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { s = s.copy(date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}
