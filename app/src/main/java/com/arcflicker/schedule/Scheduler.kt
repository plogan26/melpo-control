package com.arcflicker.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.arcflicker.ArcApp
import com.arcflicker.data.Schedule
import com.arcflicker.flicker.EffectService
import java.time.Instant
import java.time.ZonedDateTime

/**
 * Keeps one system alarm set for the soonest upcoming schedule. When it goes off,
 * [ScheduleReceiver] runs every schedule due at that moment and sets the next alarm.
 * One alarm (instead of one per schedule) means deleted schedules can never leave a stray alarm behind.
 */
object Scheduler {
    const val ACTION_FIRE = "com.arcflicker.SCHEDULE_FIRE"
    const val EXTRA_AT = "at"

    /** The soonest run after [now] among schedules whose routine still exists. */
    fun next(schedules: List<Schedule>, routineIds: Set<String>, now: ZonedDateTime): ZonedDateTime? =
        schedules.filter { it.routineId in routineIds }.mapNotNull { it.nextRun(now) }.minOrNull()

    /** Schedules due exactly at [at] (the time the alarm was set for). */
    fun dueAt(schedules: List<Schedule>, routineIds: Set<String>, at: ZonedDateTime): List<Schedule> =
        schedules.filter { it.routineId in routineIds && it.nextRun(at.minusSeconds(1)) == at }

    fun sync(ctx: Context) {
        val app = ctx.applicationContext as ArcApp
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val routineIds = app.store.routines.value.map { it.id }.toSet()
        val next = next(app.store.schedules.value, routineIds, ZonedDateTime.now())
        val intent = Intent(ctx, ScheduleReceiver::class.java).setAction(ACTION_FIRE)
        if (next == null) {
            PendingIntent.getBroadcast(ctx, 0, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { am.cancel(it) }
            return
        }
        val ms = next.toInstant().toEpochMilli()
        val pi = PendingIntent.getBroadcast(ctx, 0, intent.putExtra(EXTRA_AT, ms), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (canExact(am)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
    }

    fun canExact(am: AlarmManager) = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
}

/** Runs due routines when the alarm goes off; re-sets the alarm after a restart or a clock change. */
class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext as ArcApp
        if (intent.action == Scheduler.ACTION_FIRE) {
            val atMs = intent.getLongExtra(Scheduler.EXTRA_AT, 0L)
            if (atMs > 0) {
                val at = Instant.ofEpochMilli(atMs).atZone(java.time.ZoneId.systemDefault())
                val routineIds = app.store.routines.value.map { it.id }.toSet()
                val due = Scheduler.dueAt(app.store.schedules.value, routineIds, at)
                // Starting a routine replaces whatever runs, so if several are due only the last one stays.
                due.forEach { runCatching { EffectService.startRoutine(ctx, it.routineId) } }
                val onceIds = due.filter { it.isOnce }.map { it.id }.toSet()
                if (onceIds.isNotEmpty()) {
                    app.store.setSchedules(app.store.schedules.value.map { if (it.id in onceIds) it.copy(enabled = false) else it })
                }
            }
        }
        Scheduler.sync(ctx)
    }
}
