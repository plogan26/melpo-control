package com.arcflicker.watch

import android.content.Context
import android.os.PowerManager
import com.arcflicker.ArcApp
import com.arcflicker.flicker.EffectService
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService

/** Keeps the watch's list of routines up to date. */
object WatchSync {
    /** Routines picked for the watch, in order, skipping any that were deleted. */
    fun items(app: ArcApp): List<WatchProtocol.Item> {
        val byId = app.store.routines.value.associateBy { it.id }
        return app.store.watchRoutines.value.mapNotNull { id -> byId[id]?.let { WatchProtocol.Item(it.id, it.name) } }
    }

    fun push(ctx: Context) {
        val app = ctx.applicationContext as ArcApp
        val req = PutDataMapRequest.create(WatchProtocol.PATH_ROUTINES).apply {
            dataMap.putString(WatchProtocol.KEY_JSON, WatchProtocol.encode(items(app)))
        }.asPutDataRequest().setUrgent()
        // Fails quietly on phones without Google Play services or with no watch paired.
        runCatching { Wearable.getDataClient(ctx).putDataItem(req) }
    }
}

/** Runs a routine when the watch asks, and tells the watch how it went. */
class WatchListener : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WatchProtocol.PATH_RUN) return
        val app = application as ArcApp
        val id = String(event.data, Charsets.UTF_8)
        val routine = app.store.routines.value.firstOrNull { it.id == id }
        val reply = when {
            routine == null -> WatchProtocol.err("That routine was deleted on the phone.")
            app.store.key.value == null -> WatchProtocol.err("Set up Melpo Control on the phone first.")
            else -> runCatching { EffectService.startRoutine(this, id) }.fold(
                { WatchProtocol.ok(routine.name) },
                {
                    val pm = getSystemService(PowerManager::class.java)
                    if (pm?.isIgnoringBatteryOptimizations(packageName) == false)
                        WatchProtocol.err("Phone blocked it. In Melpo Control on the phone, tap Allow on the Routines tab.")
                    else WatchProtocol.err("Phone couldn't run it: ${it.message ?: "unknown error"}")
                },
            )
        }
        runCatching { Wearable.getMessageClient(this).sendMessage(event.sourceNodeId, WatchProtocol.PATH_RESULT, reply.toByteArray()) }
    }
}
