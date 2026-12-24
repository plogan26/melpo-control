package com.arcflicker.data

import org.json.JSONArray
import org.json.JSONObject

/** JSON conversion for everything the app saves. */

fun colorsToJson(list: List<LightColor>) = JSONArray().apply { list.forEach { put(it.toJson()) } }

fun colorsFromJson(a: JSONArray?): List<LightColor> =
    if (a == null) emptyList()
    else (0 until a.length()).mapNotNull { i -> LightColor.fromJson(a.optJSONObject(i), LightColor.KEEP).takeIf { !it.keep } }

private fun JSONObject.f(k: String, def: Float) = optDouble(k, def.toDouble()).toFloat()

fun FlickerParams.toJson(): JSONObject = JSONObject()
    .put("baseColor", baseColor.toJson()).put("baseBrightness", baseBrightness.toDouble())
    .put("calmMinSec", calmMinSec.toDouble()).put("calmMaxSec", calmMaxSec.toDouble())
    .put("burstMin", burstMin).put("burstMax", burstMax)
    .put("stepMinMs", stepMinMs).put("stepMaxMs", stepMaxMs)
    .put("dimLevel", dimLevel.toDouble()).put("flashChance", flashChance.toDouble())
    .put("flashColors", colorsToJson(flashColors)).put("blackoutChance", blackoutChance.toDouble())
    .put("blackoutMaxSec", blackoutMaxSec.toDouble()).put("surgeEverySec", surgeEverySec.toDouble())

fun flickerFromJson(o: JSONObject?): FlickerParams {
    val d = FlickerParams()
    if (o == null) return d
    return runCatching {
        FlickerParams(
            baseColor = LightColor.fromJson(o.optJSONObject("baseColor"), d.baseColor),
            baseBrightness = o.f("baseBrightness", d.baseBrightness),
            calmMinSec = o.f("calmMinSec", d.calmMinSec), calmMaxSec = o.f("calmMaxSec", d.calmMaxSec),
            burstMin = o.optInt("burstMin", d.burstMin), burstMax = o.optInt("burstMax", d.burstMax),
            stepMinMs = o.optInt("stepMinMs", d.stepMinMs), stepMaxMs = o.optInt("stepMaxMs", d.stepMaxMs),
            dimLevel = o.f("dimLevel", d.dimLevel), flashChance = o.f("flashChance", d.flashChance),
            flashColors = o.optJSONArray("flashColors")?.let { colorsFromJson(it) }
                ?: o.optJSONObject("flashColor")?.let { listOf(LightColor.fromJson(it, LightColor.ARC)) } ?: d.flashColors,
            blackoutChance = o.f("blackoutChance", d.blackoutChance),
            blackoutMaxSec = o.f("blackoutMaxSec", d.blackoutMaxSec), surgeEverySec = o.f("surgeEverySec", d.surgeEverySec),
        )
    }.getOrDefault(d)
}

fun FadeParams.toJson(): JSONObject = JSONObject().put("mode", mode.name).put("colors", colorsToJson(colors))
    .put("brightness", brightness.toDouble()).put("holdSec", holdSec.toDouble())
    .put("fadeSec", fadeSec.toDouble()).put("fadeOnSec", fadeOnSec.toDouble())
    .put("fadeOffSec", fadeOffSec.toDouble()).put("offSec", offSec.toDouble())

fun fadeFromJson(o: JSONObject?): FadeParams {
    val d = FadeParams()
    if (o == null) return d
    return runCatching {
        FadeParams(
            mode = runCatching { FadeMode.valueOf(o.getString("mode")) }.getOrDefault(d.mode),
            colors = colorsFromJson(o.optJSONArray("colors")),
            brightness = o.f("brightness", d.brightness), holdSec = o.f("holdSec", d.holdSec),
            fadeSec = o.f("fadeSec", d.fadeSec), fadeOnSec = o.f("fadeOnSec", d.fadeOnSec),
            fadeOffSec = o.f("fadeOffSec", d.fadeOffSec), offSec = o.f("offSec", d.offSec),
        )
    }.getOrDefault(d)
}

fun Routine.toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("parts", JSONArray().apply {
    parts.forEach { p ->
        put(JSONObject().put("ids", JSONArray(p.lightIds.sorted())).put("action", JSONObject()
            .put("type", p.action.type.name).put("color", p.action.color.toJson())
            .put("brightness", p.action.brightness.toDouble())
            .put("fade", p.action.fade.toJson()).put("flicker", p.action.flicker.toJson())))
    }
})

fun routineFromJson(o: JSONObject): Routine? = runCatching {
    val parts = o.getJSONArray("parts")
    Routine(o.getString("id"), o.getString("name"), (0 until parts.length()).map { i ->
        val p = parts.getJSONObject(i)
        val ids = p.getJSONArray("ids")
        val a = p.getJSONObject("action")
        RoutinePart(
            (0 until ids.length()).map { ids.getInt(it) }.toSet(),
            RoutineAction(
                type = runCatching { ActionType.valueOf(a.getString("type")) }.getOrDefault(ActionType.SOLID),
                color = LightColor.fromJson(a.optJSONObject("color"), LightColor.WHITE),
                brightness = a.f("brightness", 1f),
                fade = fadeFromJson(a.optJSONObject("fade")),
                flicker = flickerFromJson(a.optJSONObject("flicker")),
            ),
        )
    })
}.getOrNull()

fun Sequence.toJson(): JSONObject = JSONObject().put("stepMs", Sequence.STEP_MS).put("id", id).put("name", name).put("length", lengthSec).put("loop", loop)
    .put("rows", JSONArray().apply {
        rows.forEach { r ->
            put(JSONObject().put("light", r.lightId).put("blocks", JSONArray().apply {
                r.blocks.forEach { b ->
                    put(JSONObject().put("start", b.start).put("end", b.end).put("color", b.color.toJson()).put("brightness", b.brightness.toDouble()))
                }
            }))
        }
    })

fun sequenceFromJson(o: JSONObject): Sequence? = runCatching {
    val rows = o.getJSONArray("rows")
    // Sequences saved by 2.1 counted whole seconds; convert them to half-second steps.
    val scale = if (o.has("stepMs")) 1 else Sequence.STEPS_PER_SEC
    Sequence(
        id = o.getString("id"), name = o.getString("name"),
        lengthSec = o.optInt("length", 30).coerceIn(1, Sequence.MAX_SEC), loop = o.optBoolean("loop", true),
        rows = (0 until rows.length()).map { i ->
            val r = rows.getJSONObject(i)
            val bs = r.getJSONArray("blocks")
            SeqRow(r.getInt("light"), (0 until bs.length()).map { j ->
                val b = bs.getJSONObject(j)
                SeqBlock(b.getInt("start") * scale, b.getInt("end") * scale, LightColor.fromJson(b.optJSONObject("color"), LightColor.WHITE), b.f("brightness", 1f))
            })
        },
    )
}.getOrNull()

fun lightsToJson(list: List<Light>) = JSONArray().apply {
    list.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("flicker", it.inFlicker)) }
}

fun lightsFromJson(a: JSONArray): List<Light> = (0 until a.length()).map {
    val o = a.getJSONObject(it)
    Light(o.getInt("id"), o.getString("name"), o.optBoolean("flicker", true))
}

fun collectionsToJson(list: List<LightCollection>) = JSONArray().apply {
    list.forEach { c -> put(JSONObject().put("name", c.name).put("ids", JSONArray(c.ids.sorted()))) }
}

fun collectionsFromJson(a: JSONArray): List<LightCollection> = (0 until a.length()).map { i ->
    val o = a.getJSONObject(i)
    val ids = o.getJSONArray("ids")
    LightCollection(o.getString("name"), (0 until ids.length()).map { ids.getInt(it) }.toSet())
}

fun Schedule.toJson(): JSONObject = JSONObject().put("id", id).put("routine", routineId)
    .put("hour", hour).put("minute", minute)
    .put("days", JSONArray(days.sortedBy { it.value }.map { it.name }))
    .put("date", date?.toString() ?: JSONObject.NULL).put("enabled", enabled)

fun scheduleFromJson(o: JSONObject): Schedule? = runCatching {
    val d = o.optJSONArray("days") ?: JSONArray()
    Schedule(
        id = o.getString("id"), routineId = o.getString("routine"),
        hour = o.getInt("hour").coerceIn(0, 23), minute = o.getInt("minute").coerceIn(0, 59),
        days = (0 until d.length()).mapNotNull { runCatching { java.time.DayOfWeek.valueOf(d.getString(it)) }.getOrNull() }.toSet(),
        date = if (o.isNull("date")) null else java.time.LocalDate.parse(o.getString("date")),
        enabled = o.optBoolean("enabled", true),
    )
}.getOrNull()
