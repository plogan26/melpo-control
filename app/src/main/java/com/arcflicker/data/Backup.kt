package com.arcflicker.data

import com.arcflicker.protocol.Fastcon
import org.json.JSONArray
import org.json.JSONObject

/** Everything Melpo Control saves, for moving it to a new install. */
data class Backup(
    val key: IntArray?,
    val lights: List<Light>,
    val collections: List<LightCollection>,
    val savedColors: List<LightColor>,
    val flicker: FlickerParams,
    val fade: FadeParams,
    val routines: List<Routine>,
    val sequences: List<Sequence>,
    /** Absent in backups made before 2.8. */
    val schedules: List<Schedule> = emptyList(),
    /** Absent in backups made before 2.9. */
    val watchRoutines: List<String> = emptyList(),
    val tx: TxSettings,
    val groupSelection: Set<Int>?,
    val fadeSelection: Set<Int>?,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("app", APP).put("format", FORMAT)
        .put("key", key?.let { Fastcon.keyToString(it) } ?: JSONObject.NULL)
        .put("lights", lightsToJson(lights))
        .put("collections", collectionsToJson(collections))
        .put("savedColors", colorsToJson(savedColors))
        .put("flicker", flicker.toJson())
        .put("fade", fade.toJson())
        .put("routines", JSONArray().apply { routines.forEach { put(it.toJson()) } })
        .put("sequences", JSONArray().apply { sequences.forEach { put(it.toJson()) } })
        .put("schedules", JSONArray().apply { schedules.forEach { put(it.toJson()) } })
        .put("watchRoutines", JSONArray(watchRoutines))
        .put("tx", JSONObject().put("holdMs", tx.holdMs).put("parallel", tx.parallel))
        .put("groupSelection", groupSelection?.let { JSONArray(it.sorted()) } ?: JSONObject.NULL)
        .put("fadeSelection", fadeSelection?.let { JSONArray(it.sorted()) } ?: JSONObject.NULL)

    /** Short description for the "replace everything?" question. */
    fun summary(): String = listOf(
        "${lights.size} lights", "${routines.size} routines", "${sequences.size} sequences", "${schedules.size} schedules",
        "${savedColors.size} saved colours", "${collections.size} collections",
    ).joinToString(", ") + if (key != null) ", and the mesh key" else ""

    companion object {
        const val APP = "melpo-control"
        const val FORMAT = 1

        /** Reads a backup file's text. Throws [IllegalArgumentException] with a readable reason if it isn't one. */
        fun parse(text: String): Backup {
            val o = runCatching { JSONObject(text) }.getOrElse { throw IllegalArgumentException("This isn't a Melpo Control backup file.") }
            if (o.optString("app") != APP) throw IllegalArgumentException("This isn't a Melpo Control backup file.")
            if (o.optInt("format", 0) > FORMAT) throw IllegalArgumentException("This backup was made by a newer version of Melpo Control. Update the app first.")
            fun arr(k: String) = o.optJSONArray(k) ?: JSONArray()
            fun ids(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }
            return runCatching {
                val txo = o.optJSONObject("tx")
                Backup(
                    key = o.optString("key").takeIf { !o.isNull("key") }?.let { Fastcon.parseKey(it) },
                    lights = lightsFromJson(arr("lights")),
                    collections = collectionsFromJson(arr("collections")),
                    savedColors = colorsFromJson(arr("savedColors")),
                    flicker = flickerFromJson(o.optJSONObject("flicker")),
                    fade = fadeFromJson(o.optJSONObject("fade")),
                    routines = arr("routines").let { a -> (0 until a.length()).mapNotNull { routineFromJson(a.getJSONObject(it)) } },
                    sequences = arr("sequences").let { a -> (0 until a.length()).mapNotNull { sequenceFromJson(a.getJSONObject(it)) } },
                    watchRoutines = arr("watchRoutines").let { a -> (0 until a.length()).map { a.getString(it) } },
                    schedules = arr("schedules").let { a -> (0 until a.length()).mapNotNull { scheduleFromJson(a.getJSONObject(it)) } },
                    tx = TxSettings(txo?.optInt("holdMs", TxSettings().holdMs) ?: TxSettings().holdMs,
                        (txo?.optInt("parallel", TxSettings().parallel) ?: TxSettings().parallel).coerceIn(1, 4)),
                    groupSelection = ids("groupSelection"),
                    fadeSelection = ids("fadeSelection"),
                )
            }.getOrElse { throw IllegalArgumentException("This backup file is damaged and can't be read.") }
        }
    }
}
