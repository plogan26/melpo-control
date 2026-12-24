package com.arcflicker.watch

import android.content.Context
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Talks to Melpo Control on the phone. */
object Phone {
    private const val PREFS = "watch"
    private const val KEY_ROUTINES = "routines"

    /** The last list of routines the phone sent (kept so the tile can show it straight away). */
    fun cached(ctx: Context): List<WatchProtocol.Item> =
        WatchProtocol.decode(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ROUTINES, null))

    fun save(ctx: Context, json: String?) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ROUTINES, json).apply()
        runCatching { TileService.getUpdater(ctx).requestUpdate(MelpoTile::class.java) }
    }

    /** Fetches the current list from the phone's data, updating the cache. */
    suspend fun refresh(ctx: Context): List<WatchProtocol.Item> {
        runCatching {
            val items = Wearable.getDataClient(ctx).dataItems.await()
            try {
                items.firstOrNull { it.uri.path == WatchProtocol.PATH_ROUTINES }?.let { item ->
                    save(ctx, DataMapItem.fromDataItem(item).dataMap.getString(WatchProtocol.KEY_JSON))
                }
            } finally { items.release() }
        }
        return cached(ctx)
    }

    /**
     * Asks the phone to run a routine. Returns (true, routine name) or (false, what went wrong).
     */
    suspend fun run(ctx: Context, routineId: String): Pair<Boolean, String> {
        val nodes = runCatching { Wearable.getNodeClient(ctx).connectedNodes.await() }.getOrNull().orEmpty()
        if (nodes.isEmpty()) return false to "Phone not connected. Check that Bluetooth is on and the phone is nearby."
        val messages = Wearable.getMessageClient(ctx)
        val answer = CompletableDeferred<String>()
        val listener = MessageClient.OnMessageReceivedListener { e ->
            if (e.path == WatchProtocol.PATH_RESULT) answer.complete(String(e.data, Charsets.UTF_8))
        }
        messages.addListener(listener).await()
        try {
            var sent = false
            for (n in nodes.sortedByDescending { it.isNearby }) {
                if (runCatching { messages.sendMessage(n.id, WatchProtocol.PATH_RUN, routineId.toByteArray()).await() }.isSuccess) sent = true
            }
            if (!sent) return false to "Couldn't reach the phone."
            val reply = withTimeoutOrNull(10_000) { answer.await() }
                ?: return false to "No answer from the phone. Is Melpo Control installed and up to date there?"
            return WatchProtocol.parseResult(reply)
        } finally {
            messages.removeListener(listener)
        }
    }
}

/** Saves the routine list whenever the phone changes it, even while the watch app is closed. */
class WatchDataListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        events.forEach { e ->
            if (e.dataItem.uri.path == WatchProtocol.PATH_ROUTINES) {
                Phone.save(this, DataMapItem.fromDataItem(e.dataItem).dataMap.getString(WatchProtocol.KEY_JSON))
            }
        }
    }
}
