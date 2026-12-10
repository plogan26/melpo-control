package com.arcflicker.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.content.Context
import android.os.SystemClock
import com.arcflicker.data.Store
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** Who a command is for. */
sealed interface Target {
    data class Light(val id: Int) : Target
    data class Group(val id: Int) : Target
    companion object { val ALL = Group(0) }
}

/**
 * Broadcasts light commands as BLE advertisements.
 *
 * Each queued command is broadcast for [com.arcflicker.data.TxSettings.holdMs] on one of several
 * parallel advertising sets, so several lights can change at the same moment. If a newer command
 * for the same light arrives before the old one went out, the old one is replaced: the light
 * always ends up in the most recent state, even if very fast flickers get merged.
 */
@SuppressLint("MissingPermission")
@OptIn(ExperimentalCoroutinesApi::class)
class Transmitter(context: Context, private val store: Store) {
    private val btManager = context.getSystemService(BluetoothManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val lock = Any()
    private val pending = LinkedHashMap<Target, Pair<IntArray, Long?>>()
    private var sequence = Random.nextInt(1, 255)
    private var slots = emptyList<Slot>()

    private val _error = MutableStateFlow<String?>(null)
    /** Last problem worth showing to the user, or null. */
    val error: StateFlow<String?> = _error

    private val _sent = MutableStateFlow(0)
    /** Number of commands handed to the Bluetooth stack. */
    val sent: StateFlow<Int> = _sent

    private val _workingAdvertisers = MutableStateFlow(0)
    val workingAdvertisers: StateFlow<Int> = _workingAdvertisers

    private enum class State { NONE, STARTING, READY, DEAD }

    private inner class Slot {
        var state = State.NONE
        var set: AdvertisingSet? = null
        var enabled = false
        var busyUntil = 0L
        /** How long the current command is to be broadcast. */
        var holdMs = 0L
        /** Whose command this broadcaster is currently repeating. */
        var target: Target? = null

        val callback = object : AdvertisingSetCallback() {
            override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
                scope.launch {
                    if (status == ADVERTISE_SUCCESS && set != null) {
                        this@Slot.set = set; state = State.READY; enabled = true
                        // Starting a broadcaster takes a moment; count the send time from when it is really on air.
                        busyUntil = SystemClock.elapsedRealtime() + holdMs
                        _error.value = null
                    } else {
                        state = State.DEAD
                        if (slots.none { it.state == State.READY || it.state == State.STARTING }) {
                            _error.value = "Could not start Bluetooth advertising (error $status)."
                        }
                    }
                    updateCount(); wake.trySend(Unit)
                }
            }

            override fun onAdvertisingDataSet(set: AdvertisingSet?, status: Int) {
                if (status != ADVERTISE_SUCCESS) _error.value = "Phone rejected the broadcast data (error $status)."
            }

            override fun onAdvertisingEnabled(set: AdvertisingSet?, enable: Boolean, status: Int) {
                if (status != ADVERTISE_SUCCESS) _error.value = "Phone could not ${if (enable) "start" else "stop"} broadcasting (error $status)."
            }

            override fun onAdvertisingSetStopped(set: AdvertisingSet?) {
                scope.launch {
                    if (this@Slot.set === set) { state = State.NONE; this@Slot.set = null; enabled = false }
                    updateCount()
                }
            }
        }
    }

    init {
        scope.launch { store.tx.drop(1).collect { resetSlots() } }
        scope.launch { loop() }
    }

    /**
     * Queue a light-state command (see [Fastcon.lightOn] / [Fastcon.lightOff]).
     * @param minHoldMs broadcast it for at least this long, even if the send-time setting is shorter.
     * @param holdMs broadcast it for exactly this long, ignoring the send-time setting (fade steps,
     *   which are replaced by the next step almost at once).
     */
    fun send(target: Target, lightData: IntArray, minHoldMs: Long? = null, holdMs: Long? = null) {
        synchronized(lock) { pending[target] = lightData to (holdMs?.let { -it } ?: minHoldMs) }
        wake.trySend(Unit)
    }

    private fun poll(): Pair<Target, Pair<IntArray, Long?>>? = synchronized(lock) {
        val it = pending.entries.iterator()
        if (!it.hasNext()) return null
        val e = it.next(); it.remove()
        e.key to e.value
    }

    private suspend fun loop() {
        while (true) {
            val hold = store.tx.value.holdMs.toLong()
            if (slots.isEmpty()) slots = List(store.tx.value.parallel) { Slot() }
            val now = SystemClock.elapsedRealtime()
            for (s in slots) {
                if (s.state == State.DEAD || now < s.busyUntil) continue
                if (s.state == State.STARTING) continue
                val cmd = poll()
                if (cmd != null) {
                    // Silence any other broadcaster still repeating an older command for the same
                    // light; otherwise the light hears old and new states alternately (choppy fades).
                    slots.filter { it !== s && it.enabled && it.target == cmd.first }.forEach { silence(it) }
                    val (data, minHold) = cmd.second
                    // A negative value is an exact hold time; otherwise it's a minimum.
                    val h = if (minHold != null && minHold < 0) -minHold else maxOf(hold, minHold ?: 0L)
                    if (transmit(s, cmd.first, data)) { s.holdMs = h; s.busyUntil = now + h; s.target = cmd.first }
                } else if (s.enabled) {
                    // Send time is over and nothing new: stop repeating the old command.
                    silence(s)
                }
            }
            val hasPending = synchronized(lock) { pending.isNotEmpty() }
            val wait = when {
                hasPending -> {
                    val next = slots.filter { it.state != State.DEAD }.minOfOrNull { it.busyUntil } ?: (now + 20)
                    (next - now).coerceIn(5, hold)
                }
                slots.any { it.enabled } -> (slots.filter { it.enabled }.minOf { it.busyUntil } - now).coerceIn(5, hold)
                else -> 60_000L
            }
            withTimeoutOrNull(wait) { wake.receive() }
        }
    }

    private fun transmit(slot: Slot, target: Target, lightData: IntArray): Boolean {
        val key = store.key.value ?: run { _error.value = "Set the mesh key first (Setup tab)."; return false }
        val advertiser = btManager?.adapter?.takeIf { it.isEnabled }?.bluetoothLeAdvertiser
            ?: run { _error.value = "Bluetooth is off."; return false }
        val seq = sequence
        sequence = if (sequence >= 254) 1 else sequence + 1
        val payload = when (target) {
            is Target.Light -> Fastcon.singleControl(key, seq, target.id, lightData)
            is Target.Group -> Fastcon.groupControl(key, seq, target.id, lightData)
        }
        val data = AdvertiseData.Builder()
            .addManufacturerData(Fastcon.MANUFACTURER_ID, payload)
            .setIncludeDeviceName(false).setIncludeTxPowerLevel(false)
            .build()
        return try {
            when (slot.state) {
                State.NONE -> {
                    slot.state = State.STARTING
                    advertiser.startAdvertisingSet(params(), data, AdvertiseData.Builder().build(), null, null, slot.callback)
                }
                State.READY -> {
                    slot.set?.setAdvertisingData(data)
                    if (!slot.enabled) { slot.set?.enableAdvertising(true, 0, 0); slot.enabled = true }
                }
                else -> return false
            }
            _sent.value++
            true
        } catch (e: SecurityException) {
            _error.value = "Bluetooth permission not granted."
            slot.state = State.NONE
            false
        }
    }

    /*
     * The lights' receivers don't run a real BLE stack: they look for raw bits at a fixed spot
     * in the over-the-air packet. The payload is pre-scrambled to cancel BLE's channel-37
     * whitening, which only lines up if it starts exactly 15 bytes into the PDU:
     * header(2) + address(6) + flags(3) + manufacturer header(4). Android only adds the
     * 3-byte flags field to connectable advertisements, so this must be connectable
     * (and legacy connectable advertising must also be scannable). Total = 31 bytes, the max.
     */
    private fun silence(s: Slot) {
        s.set?.enableAdvertising(false, 0, 0)
        s.enabled = false
        s.target = null
    }

    private fun params() = AdvertisingSetParameters.Builder()
        .setLegacyMode(true)
        .setConnectable(true)
        .setScannable(true)
        .setInterval(AdvertisingSetParameters.INTERVAL_MIN) // ~100 ms, the fastest Android allows
        .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
        .build()

    private fun resetSlots() {
        val advertiser = btManager?.adapter?.bluetoothLeAdvertiser
        slots.forEach { s -> runCatching { advertiser?.stopAdvertisingSet(s.callback) } }
        slots = emptyList()
        updateCount()
        wake.trySend(Unit)
    }

    /** Call after Bluetooth was turned back on, or to retry after an error. */
    fun reset() { _error.value = null; scope.launch { resetSlots() } }

    private fun updateCount() { _workingAdvertisers.value = slots.count { it.state == State.READY } }
}
