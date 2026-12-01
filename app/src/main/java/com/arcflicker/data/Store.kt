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

    private val _fadeSelection = MutableStateFlow(
        prefs.getString("fadeSel", null)?.split(",")?.mapNotNull { it.toIntOrNull() }?.toSet()
    )
    /** Light ids picked on the Fade tab; null = never chosen (treated as all). */
    val fadeSelection: StateFlow<Set<Int>?> = _fadeSelection

    fun setFadeSelection(ids: Set<Int>) {
        _fadeSelection.value = ids
        prefs.edit().putString("fadeSel", ids.sorted().joinToString(",")).apply()
    }

    private val _savedColors = MutableStateFlow(colorList(prefs.getString("savedColors", null)))
    /** Custom colours the user saved from the colour wheel. */
    val savedColors: StateFlow<List<LightColor>> = _savedColors

    /** Saves an RGB colour (ignored if already saved). Returns the saved entry. */
    fun saveColor(c: LightColor): LightColor {
        _savedColors.value.firstOrNull { it.r == c.r && it.g == c.g && it.b == c.b }?.let { return it }
        var n = _savedColors.value.size + 1
        while (_savedColors.value.any { it.label == "Saved $n" }) n++
        val entry = c.copy(label = "Saved $n")
        setSavedColors(_savedColors.value + entry)
        return entry
    }

    fun setSavedColors(list: List<LightColor>) {
        _savedColors.value = list
        prefs.edit().putString("savedColors", colorJson(list)).apply()
    }

    private val _fade = MutableStateFlow(loadFade())
    val fade: StateFlow<FadeParams> = _fade

    fun setFade(p: FadeParams) {
        _fade.value = p
        val o = JSONObject().put("mode", p.mode.name).put("colors", JSONArray(colorJson(p.colors)))
            .put("brightness", p.brightness.toDouble()).put("holdSec", p.holdSec.toDouble())
            .put("fadeSec", p.fadeSec.toDouble()).put("fadeOnSec", p.fadeOnSec.toDouble())
            .put("fadeOffSec", p.fadeOffSec.toDouble()).put("offSec", p.offSec.toDouble())
        prefs.edit().putString("fade", o.toString()).apply()
    }

    private fun loadFade(): FadeParams = runCatching {
        val o = JSONObject(prefs.getString("fade", null) ?: return FadeParams())
        val d = FadeParams()
        fun f(k: String, def: Float) = o.optDouble(k, def.toDouble()).toFloat()
        FadeParams(
            mode = runCatching { FadeMode.valueOf(o.getString("mode")) }.getOrDefault(d.mode),
            colors = colorList(o.optJSONArray("colors")?.toString()),
            brightness = f("brightness", d.brightness), holdSec = f("holdSec", d.holdSec),
            fadeSec = f("fadeSec", d.fadeSec), fadeOnSec = f("fadeOnSec", d.fadeOnSec),
            fadeOffSec = f("fadeOffSec", d.fadeOffSec), offSec = f("offSec", d.offSec),
        )
    }.getOrDefault(FadeParams())

    private fun colorJson(list: List<LightColor>) = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    private fun colorList(json: String?): List<LightColor> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).mapNotNull { i -> LightColor.fromJson(a.optJSONObject(i), LightColor.KEEP).takeIf { !it.keep } }
    }.getOrDefault(emptyList())

    private val _collections = MutableStateFlow(loadCollections())
    /** Named sets of lights, e.g. "Basement". */
    val collections: StateFlow<List<LightCollection>> = _collections

    fun setCollections(list: List<LightCollection>) {
        _collections.value = list
        val arr = JSONArray()
        list.forEach { c -> arr.put(JSONObject().put("name", c.name).put("ids", JSONArray(c.ids.sorted()))) }
        prefs.edit().putString("collections", arr.toString()).apply()
    }

    private fun loadCollections(): List<LightCollection> = runCatching {
        val arr = JSONArray(prefs.getString("collections", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val ids = o.getJSONArray("ids")
            LightCollection(o.getString("name"), (0 until ids.length()).map { ids.getInt(it) }.toSet())
        }
    }.getOrDefault(emptyList())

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
