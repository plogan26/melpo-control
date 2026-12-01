package com.arcflicker.data

import android.content.Context
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Persists settings in SharedPreferences and exposes them as live StateFlows. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("arcflicker", Context.MODE_PRIVATE)

    private val _key = MutableStateFlow(prefs.getString("key", null)?.let { Fastcon.parseKey(it) })
    val key: StateFlow<IntArray?> = _key

    private val _lights = MutableStateFlow(loadLights())
    val lights: StateFlow<List<Light>> = _lights

    private val _params = MutableStateFlow(loadParams())
    val params: StateFlow<FlickerParams> = _params

    private val _tx = MutableStateFlow(
        TxSettings(prefs.getInt("holdMs", TxSettings().holdMs), prefs.getInt("parallel", TxSettings().parallel))
    )
    val tx: StateFlow<TxSettings> = _tx

    private val _groupSelection = MutableStateFlow(
        prefs.getString("groupSel", null)?.split(",")?.mapNotNull { it.toIntOrNull() }?.toSet()
    )
    /** Light ids picked in the "several lights" card; null = never chosen (treated as all). */
    val groupSelection: StateFlow<Set<Int>?> = _groupSelection

    fun setGroupSelection(ids: Set<Int>) {
        _groupSelection.value = ids
        prefs.edit().putString("groupSel", ids.sorted().joinToString(",")).apply()
    }

    fun setKey(key: IntArray) {
        _key.value = key
        prefs.edit().putString("key", Fastcon.keyToString(key)).apply()
    }

    fun setLights(list: List<Light>) {
        val sorted = list.distinctBy { it.id }.sortedBy { it.id }
        _lights.value = sorted
        val arr = JSONArray()
        sorted.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("flicker", it.inFlicker)) }
        prefs.edit().putString("lights", arr.toString()).apply()
    }

    fun setParams(p: FlickerParams) {
        _params.value = p
        val o = JSONObject()
            .put("baseColor", p.baseColor.toJson()).put("baseBrightness", p.baseBrightness.toDouble())
            .put("calmMinSec", p.calmMinSec.toDouble()).put("calmMaxSec", p.calmMaxSec.toDouble())
            .put("burstMin", p.burstMin).put("burstMax", p.burstMax)
            .put("stepMinMs", p.stepMinMs).put("stepMaxMs", p.stepMaxMs)
            .put("dimLevel", p.dimLevel.toDouble()).put("flashChance", p.flashChance.toDouble())
            .put("flashColors", JSONArray().apply { p.flashColors.forEach { put(it.toJson()) } }).put("blackoutChance", p.blackoutChance.toDouble())
            .put("blackoutMaxSec", p.blackoutMaxSec.toDouble()).put("surgeEverySec", p.surgeEverySec.toDouble())
        prefs.edit().putString("params", o.toString()).apply()
    }

    fun setTx(t: TxSettings) {
        _tx.value = t
        prefs.edit().putInt("holdMs", t.holdMs).putInt("parallel", t.parallel).apply()
    }

    private fun loadLights(): List<Light> = runCatching {
        val arr = JSONArray(prefs.getString("lights", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Light(o.getInt("id"), o.getString("name"), o.optBoolean("flicker", true))
        }
    }.getOrDefault(emptyList())

    private fun loadParams(): FlickerParams = runCatching {
        val o = JSONObject(prefs.getString("params", null) ?: return FlickerParams())
        val d = FlickerParams()
        fun f(k: String, def: Float) = o.optDouble(k, def.toDouble()).toFloat()
        fun c(k: String, def: LightColor) = LightColor.fromJson(o.optJSONObject(k), def)
        FlickerParams(
            baseColor = c("baseColor", d.baseColor), baseBrightness = f("baseBrightness", d.baseBrightness),
            calmMinSec = f("calmMinSec", d.calmMinSec), calmMaxSec = f("calmMaxSec", d.calmMaxSec),
            burstMin = o.optInt("burstMin", d.burstMin), burstMax = o.optInt("burstMax", d.burstMax),
            stepMinMs = o.optInt("stepMinMs", d.stepMinMs), stepMaxMs = o.optInt("stepMaxMs", d.stepMaxMs),
            dimLevel = f("dimLevel", d.dimLevel), flashChance = f("flashChance", d.flashChance),
            flashColors = o.optJSONArray("flashColors")?.let { a -> (0 until a.length()).mapNotNull { i -> LightColor.fromJson(a.optJSONObject(i), LightColor.KEEP).takeIf { !it.keep } } }
                ?: o.optJSONObject("flashColor")?.let { listOf(LightColor.fromJson(it, LightColor.ARC)) } ?: d.flashColors, blackoutChance = f("blackoutChance", d.blackoutChance),
            blackoutMaxSec = f("blackoutMaxSec", d.blackoutMaxSec), surgeEverySec = f("surgeEverySec", d.surgeEverySec),
        )
    }.getOrDefault(FlickerParams())
}
