package com.arcflicker

import android.app.Application
import com.arcflicker.ble.KeySniffer
import com.arcflicker.ble.Transmitter
import com.arcflicker.data.Store
import com.arcflicker.flicker.FadeEngine
import com.arcflicker.flicker.FlickerEngine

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
        fadeEngine = FadeEngine(store.fade, { store.tx.value.parallel }) { t, d, h -> transmitter.send(t, d, holdMs = h) }
    }
}
