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
        prefs.edit().putString("fade", p.toJson().toString()).apply()
    }

    private fun loadFade(): FadeParams =
        fadeFromJson(prefs.getString("fade", null)?.let { runCatching { JSONObject(it) }.getOrNull() })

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
        prefs.edit().putString("collections", collectionsToJson(list).toString()).apply()
    }

    private fun loadCollections(): List<LightCollection> =
        runCatching { collectionsFromJson(JSONArray(prefs.getString("collections", "[]"))) }.getOrDefault(emptyList())

    fun setKey(key: IntArray) {
        _key.value = key
        prefs.edit().putString("key", Fastcon.keyToString(key)).apply()
    }

    fun setLights(list: List<Light>) {
        val sorted = list.distinctBy { it.id }.sortedBy { it.id }
        _lights.value = sorted
        prefs.edit().putString("lights", lightsToJson(sorted).toString()).apply()
    }

    fun setParams(p: FlickerParams) {
        _params.value = p
        prefs.edit().putString("params", p.toJson().toString()).apply()
    }

    private val _routines = MutableStateFlow(loadRoutines())
    val routines: StateFlow<List<Routine>> = _routines

    fun setRoutines(list: List<Routine>) {
        _routines.value = list
        prefs.edit().putString("routines", JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).apply()
    }

    private fun loadRoutines(): List<Routine> = runCatching {
        val a = JSONArray(prefs.getString("routines", "[]"))
        (0 until a.length()).mapNotNull { routineFromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private val _sequences = MutableStateFlow(loadSequences())
    val sequences: StateFlow<List<Sequence>> = _sequences

    fun setSequences(list: List<Sequence>) {
        _sequences.value = list
        prefs.edit().putString("sequences", JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).apply()
    }

    private fun loadSequences(): List<Sequence> = runCatching {
        val a = JSONArray(prefs.getString("sequences", "[]"))
        (0 until a.length()).mapNotNull { sequenceFromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private val _schedules = MutableStateFlow(loadSchedules())
    /** Times when routines run by themselves. */
    val schedules: StateFlow<List<Schedule>> = _schedules

    fun setSchedules(list: List<Schedule>) {
        _schedules.value = list
        prefs.edit().putString("schedules", JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).apply()
    }

    private fun loadSchedules(): List<Schedule> = runCatching {
        val a = JSONArray(prefs.getString("schedules", "[]"))
        (0 until a.length()).mapNotNull { scheduleFromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private val _watchRoutines = MutableStateFlow(
        prefs.getString("watchRoutines", null)?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
    )
    /** Routine ids shown on the watch, in order (the first 3 are on the watch tile). */
    val watchRoutines: StateFlow<List<String>> = _watchRoutines

    fun setWatchRoutines(ids: List<String>) {
        _watchRoutines.value = ids
        prefs.edit().putString("watchRoutines", ids.joinToString(",")).apply()
    }

    fun setTx(t: TxSettings) {
        _tx.value = t
        prefs.edit().putInt("holdMs", t.holdMs).putInt("parallel", t.parallel).apply()
    }

    private fun loadLights(): List<Light> =
        runCatching { lightsFromJson(JSONArray(prefs.getString("lights", "[]"))) }.getOrDefault(emptyList())

    // ------------------------------------------------------------ backup

    /** Everything the app has saved, as one JSON document (see [Backup]). */
    fun exportBackup(): JSONObject = Backup(
        key = _key.value, lights = _lights.value, collections = _collections.value, savedColors = _savedColors.value,
        flicker = _params.value, fade = _fade.value, routines = _routines.value, sequences = _sequences.value,
        schedules = _schedules.value, watchRoutines = _watchRoutines.value,
        tx = _tx.value, groupSelection = _groupSelection.value, fadeSelection = _fadeSelection.value,
    ).toJson()

    /** Replaces everything with [b]. */
    fun restore(b: Backup) {
        b.key?.let { setKey(it) }
        setLights(b.lights)
        setCollections(b.collections)
        setSavedColors(b.savedColors)
        setParams(b.flicker)
        setFade(b.fade)
        setRoutines(b.routines)
        setSequences(b.sequences)
        setSchedules(b.schedules)
        setWatchRoutines(b.watchRoutines)
        setTx(b.tx)
        b.groupSelection?.let { setGroupSelection(it) }
        b.fadeSelection?.let { setFadeSelection(it) }
    }

    private fun loadParams(): FlickerParams =
        flickerFromJson(prefs.getString("params", null)?.let { runCatching { JSONObject(it) }.getOrNull() })
}
