package com.arcflicker.flicker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.arcflicker.ArcApp
import com.arcflicker.ble.Target
import com.arcflicker.data.ActionType
import com.arcflicker.data.Routine
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.launch
import com.arcflicker.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Effect(val label: String) { FLICKER("Flicker"), FADE("Fade"), ROUTINE("Routine"), SEQUENCE("Sequence") }

/** Runs one light effect (flicker or fade) in the foreground so it keeps going with the screen off. */
class EffectService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var restore: (() -> Unit)? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val effect = intent?.getStringExtra(EXTRA_EFFECT)?.let { runCatching { Effect.valueOf(it) }.getOrNull() } ?: Effect.FLICKER
        ServiceCompat.startForeground(
            this, 1, notification(effect),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
        )
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ArcFlicker:effect").apply { acquire() }
        }
        val app = application as ArcApp
        job?.cancel()
        // Put the previous effect's lights back to steady before starting the new one.
        restore?.invoke(); restore = null
        _runningRoutine.value = null
        _runningSequence.value = null
        when (effect) {
            Effect.FLICKER -> {
                val known = app.store.lights.value.map { it.id }
                val ids = app.store.lights.value.filter { it.inFlicker }.map { it.id }
                job = app.engine.start(scope, ids, targetsFor(ids.toSet(), known))
                restore = { app.engine.restore(ids) }
            }
            Effect.ROUTINE -> {
                val routine = app.store.routines.value.firstOrNull { it.id == intent?.getStringExtra(EXTRA_ROUTINE) }
                if (routine == null) { stopSelf(); return START_NOT_STICKY }
                runRoutine(app, routine)
                if (!routine.isContinuous) {
                    // Only solid colours / off: stop once every copy has gone out.
                    val main = android.os.Handler(mainLooper)
                    val j = job
                    j?.invokeOnCompletion { main.post { if (job === j) stopSelf() } }
                }
                _runningRoutine.value = routine.id
            }
            Effect.SEQUENCE -> {
                val seq = _sequence.value
                if (seq == null) { stopSelf(); return START_NOT_STICKY }
                val engine = SequenceEngine({ app.store.lights.value.map { it.id } }, { t, d -> app.transmitter.send(t, d, SequenceEngine.HOLD_MS) })
                val main = android.os.Handler(mainLooper)
                job = engine.start(scope, _sequence, _position) { main.post { restore = null; stopSelf() } }
                restore = { engine.allOff() }
                _runningSequence.value = seq.id
            }
            Effect.FADE -> {
                val targets = fadeTargets(app)
                job = app.fadeEngine.start(scope, targets)
                restore = { app.fadeEngine.restore(targets) }
            }
        }
        _running.value = effect
        return START_NOT_STICKY
    }

    private fun runRoutine(app: ArcApp, routine: Routine) {
        val known = app.store.lights.value.map { it.id }
        val restores = mutableListOf<() -> Unit>()
        val send: (com.arcflicker.ble.Target, IntArray) -> Unit = { t, d -> app.transmitter.send(t, d) }
        job = scope.launch {
            val fixed = mutableListOf<Pair<com.arcflicker.ble.Target, IntArray>>()
            routine.parts.forEach { part ->
                val ids = part.lightIds.filter { it in known }
                if (ids.isEmpty()) return@forEach
                val targets = targetsFor(ids.toSet(), known)
                val a = part.action
                when (a.type) {
                    ActionType.SOLID -> targets.forEach { fixed += it to a.color.at(a.brightness) }
                    ActionType.OFF -> targets.forEach { fixed += it to Fastcon.lightOff() }
                    ActionType.FADE -> {
                        val engine = FadeEngine(MutableStateFlow(a.fade), { app.store.tx.value.parallel }) { t, d, h -> app.transmitter.send(t, d, holdMs = h) }
                        engine.start(this, targets)
                        restores += { engine.restore(targets) }
                    }
                    ActionType.FLICKER -> {
                        val engine = FlickerEngine(MutableStateFlow(a.flicker), send)
                        engine.start(this, ids, targets)
                        restores += { engine.restore(ids) }
                    }
                }
            }
            // Solid colours and off are sent several times so every light gets them.
            val tx = app.store.tx.value
            RepeatSender.send(fixed, RepeatSender.ROUTINE_REPEATS, RepeatSender.roundMs(fixed.size, tx.parallel, tx.holdMs.toLong()), send)
        }
        restore = { restores.forEach { it() } }
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        restore?.invoke()
        wakeLock?.let { if (it.isHeld) it.release() }
        _running.value = null
        _runningRoutine.value = null
        _runningSequence.value = null
        super.onDestroy()
    }

    private fun notification(effect: Effect): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Light effects", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, EffectService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(if (effect == Effect.ROUTINE || effect == Effect.SEQUENCE) "${effect.label} running" else "${effect.label} effect running")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "flicker"
        private const val ACTION_STOP = "stop"
        private const val EXTRA_EFFECT = "effect"
        private const val EXTRA_ROUTINE = "routine"
        private val _running = MutableStateFlow<Effect?>(null)
        /** The effect currently running, or null. */
        val running: StateFlow<Effect?> = _running
        private val _runningRoutine = MutableStateFlow<String?>(null)
        /** Id of the routine currently running, or null. */
        val runningRoutine: StateFlow<String?> = _runningRoutine

        private val _runningSequence = MutableStateFlow<String?>(null)
        /** Id of the sequence currently playing, or null. */
        val runningSequence: StateFlow<String?> = _runningSequence
        private val _sequence = MutableStateFlow<com.arcflicker.data.Sequence?>(null)
        private val _position = MutableStateFlow<Int?>(null)
        /** The second the playing sequence is on, or null. */
        val position: StateFlow<Int?> = _position

        /** Plays [seq] (which may be an unsaved draft), replacing any effect already running. */
        fun startSequence(ctx: Context, seq: com.arcflicker.data.Sequence) {
            _sequence.value = seq.trimmed()
            val i = Intent(ctx, EffectService::class.java).putExtra(EXTRA_EFFECT, Effect.SEQUENCE.name)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        /** If [seq] is the one playing, play its new version from the next second on. */
        fun updateSequence(seq: com.arcflicker.data.Sequence) {
            if (_runningSequence.value == seq.id) _sequence.value = seq.trimmed()
        }

        /** Every known light → one broadcast to the "All" group (perfect sync); otherwise each light. */
        fun targetsFor(ids: Set<Int>, known: List<Int>): List<Target> =
            if (ids.isNotEmpty() && known.isNotEmpty() && ids.containsAll(known)) listOf(Target.ALL) else ids.sorted().map { Target.Light(it) }

        /** Runs a saved routine, replacing any effect already running. */
        fun startRoutine(ctx: Context, routineId: String) {
            val i = Intent(ctx, EffectService::class.java).putExtra(EXTRA_EFFECT, Effect.ROUTINE.name).putExtra(EXTRA_ROUTINE, routineId)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        /** All selected → one broadcast to the "All" group (perfect sync); otherwise each light. */
        fun fadeTargets(app: ArcApp): List<Target> {
            val all = app.store.lights.value.map { it.id }
            val sel = (app.store.fadeSelection.value ?: all.toSet()).filter { it in all }.toSet()
            return targetsFor(sel, all)
        }

        /** Starts [effect], replacing any effect already running. */
        fun start(ctx: Context, effect: Effect) {
            val i = Intent(ctx, EffectService::class.java).putExtra(EXTRA_EFFECT, effect.name)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, EffectService::class.java))
    }
}
