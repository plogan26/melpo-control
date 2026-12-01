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
import com.arcflicker.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Effect(val label: String) { FLICKER("Flicker"), FADE("Fade") }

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
        when (effect) {
            Effect.FLICKER -> {
                val ids = app.store.lights.value.filter { it.inFlicker }.map { it.id }
                job = app.engine.start(scope, ids)
                restore = { app.engine.restore(ids) }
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

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        restore?.invoke()
        wakeLock?.let { if (it.isHeld) it.release() }
        _running.value = null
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
            .setContentTitle("${effect.label} effect running")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "flicker"
        private const val ACTION_STOP = "stop"
        private const val EXTRA_EFFECT = "effect"
        private val _running = MutableStateFlow<Effect?>(null)
        /** The effect currently running, or null. */
        val running: StateFlow<Effect?> = _running

        /** All selected → one broadcast to the "All" group (perfect sync); otherwise each light. */
        fun fadeTargets(app: ArcApp): List<Target> {
            val all = app.store.lights.value.map { it.id }
            val sel = (app.store.fadeSelection.value ?: all.toSet()).filter { it in all }
            return if (sel.isNotEmpty() && sel.size == all.size) listOf(Target.ALL) else sel.sorted().map { Target.Light(it) }
        }

        /** Starts [effect], replacing any effect already running. */
        fun start(ctx: Context, effect: Effect) {
            val i = Intent(ctx, EffectService::class.java).putExtra(EXTRA_EFFECT, effect.name)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, EffectService::class.java))
    }
}
