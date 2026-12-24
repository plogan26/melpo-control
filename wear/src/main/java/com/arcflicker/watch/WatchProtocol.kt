package com.arcflicker.watch

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the phone and the watch say to each other. Keep this copy the same as app/.../watch/WatchProtocol.kt.
 * The phone publishes the routines chosen for the watch; the watch asks the phone to run one
 * and gets back a short result.
 */
object WatchProtocol {
    /** Data item holding the routines for the watch. */
    const val PATH_ROUTINES = "/melpo/routines"
    const val KEY_JSON = "json"
    /** Message from the watch: run the routine whose id is the payload. */
    const val PATH_RUN = "/melpo/run"
    /** Message back to the watch: "ok|<routine name>" or "err|<reason>". */
    const val PATH_RESULT = "/melpo/result"

    data class Item(val id: String, val name: String)

    fun encode(items: List<Item>): String =
        JSONArray().apply { items.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } }.toString()

    fun decode(json: String?): List<Item> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it).let { o -> Item(o.getString("id"), o.getString("name")) } }
    }.getOrDefault(emptyList())

    fun ok(name: String) = "ok|$name"
    fun err(reason: String) = "err|$reason"

    /** (true, routine name) or (false, reason). */
    fun parseResult(payload: String): Pair<Boolean, String> =
        (payload.substringBefore('|') == "ok") to payload.substringAfter('|', "")
}
