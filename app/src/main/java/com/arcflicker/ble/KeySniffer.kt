package com.arcflicker.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Listens for BRMesh commands sent by another phone (or relayed by the lights) and recovers
 * the mesh key and light ids from them.
 */
@SuppressLint("MissingPermission")
class KeySniffer(context: Context, private val knownKey: () -> IntArray? = { null }) {
    private val btManager = context.getSystemService(BluetoothManager::class.java)

    data class Result(val key: String, val lightIds: Set<Int>, val packets: Int, val lastCommand: String, val groupIds: Set<Int> = emptySet())

    private val _result = MutableStateFlow<Result?>(null)
    val result: StateFlow<Result?> = _result
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, r: ScanResult) {
            val bytes = r.scanRecord?.getManufacturerSpecificData(Fastcon.MANUFACTURER_ID) ?: return
            val d = Fastcon.decode(bytes, knownKey()) ?: return
            val key = Fastcon.keyToString(d.key)
            val prev = _result.value?.takeIf { it.key == key }
            _result.value = Result(
                key,
                (prev?.lightIds ?: emptySet()) + listOfNotNull(d.lightId),
                (prev?.packets ?: 0) + 1,
                d.inner.joinToString(" ") { "%02x".format(it) },
                (prev?.groupIds ?: emptySet()) + listOfNotNull(d.groupId),
            )
        }
    }

    fun start(): String? {
        val scanner = btManager?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: return "Bluetooth is off."
        val filter = ScanFilter.Builder().setManufacturerData(Fastcon.MANUFACTURER_ID, ByteArray(0)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        return try {
            _result.value = null
            scanner.startScan(listOf(filter), settings, callback)
            _running.value = true
            null
        } catch (e: SecurityException) {
            "Bluetooth scan permission not granted."
        }
    }

    fun stop() {
        runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(callback) }
        _running.value = false
    }
}
