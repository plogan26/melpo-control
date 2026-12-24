package com.arcflicker

import android.app.Application
import com.arcflicker.ble.KeySniffer
import com.arcflicker.ble.Transmitter
import com.arcflicker.data.Store
import com.arcflicker.flicker.FadeEngine
import com.arcflicker.flicker.FlickerEngine
import com.arcflicker.schedule.Scheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class ArcApp : Application() {
    lateinit var store: Store; private set
    lateinit var transmitter: Transmitter; private set
    lateinit var sniffer: KeySniffer; private set
    lateinit var engine: FlickerEngine; private set
    lateinit var fadeEngine: FadeEngine; private set

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        transmitter = Transmitter(this, store)
        sniffer = KeySniffer(this) { store.key.value }
        engine = FlickerEngine(store.params, transmitter::send)
        // Keep the schedule alarm up to date whenever schedules or routines change.
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            combine(store.schedules, store.routines) { _, _ -> }.collect { runCatching { Scheduler.sync(this@ArcApp) } }
        }
        // Keep the watch's routine list up to date.
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            combine(store.watchRoutines, store.routines) { _, _ -> }.collect { com.arcflicker.watch.WatchSync.push(this@ArcApp) }
        }
        fadeEngine = FadeEngine(store.fade, { store.tx.value.parallel }) { t, d, h -> transmitter.send(t, d, holdMs = h) }
    }
}
