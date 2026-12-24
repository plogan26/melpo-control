package com.arcflicker.data

import com.arcflicker.protocol.Fastcon
import org.json.JSONObject

/**
 * A colour as the lights understand it: RGB channels (0-255) plus white LEDs.
 * On these lights only white = 7f/7f (both white channels at 127) has been seen to work.
 * [keep] sends brightness only, so the light keeps whatever colour it already has.
 */
data class LightColor(
    val label: String,
    val r: Int, val g: Int, val b: Int,
    val warm: Int = 0, val cold: Int = 0,
    val keep: Boolean = false,
) {
    fun at(brightness: Float): IntArray =
        if (keep) Fastcon.lightBrightness(brightness) else Fastcon.lightOn(brightness, r, g, b, warm, cold)

    val isCustom get() = label == CUSTOM

    fun toJson(): JSONObject = JSONObject().put("label", label).put("r", r).put("g", g).put("b", b)
        .put("warm", warm).put("cold", cold).put("keep", keep)

    companion object {
        const val CUSTOM = "Custom"
        val KEEP = LightColor("Keep current colour", 0, 0, 0, keep = true)
        val WHITE = LightColor("White", 0, 0, 0, 127, 127)
        val ARC = LightColor("Arc blue", 110, 150, 255)
        val presets = listOf(
            KEEP, WHITE, ARC,
            LightColor("Blue", 0, 0, 255),
            LightColor("Cyan", 0, 255, 255),
            LightColor("Purple", 150, 0, 255),
            LightColor("Red", 255, 0, 0),
            LightColor("Orange", 255, 70, 0),
            LightColor("Yellow", 255, 170, 0),
            LightColor("Green", 0, 255, 0),
        )

        fun custom(r: Int, g: Int, b: Int) = LightColor(CUSTOM, r, g, b)

        fun fromJson(o: JSONObject?, default: LightColor): LightColor = o?.let {
            runCatching {
                LightColor(it.getString("label"), it.getInt("r"), it.getInt("g"), it.getInt("b"),
                    it.optInt("warm"), it.optInt("cold"), it.optBoolean("keep"))
            }.getOrNull()
        } ?: default
    }
}

data class Light(val id: Int, val name: String, val inFlicker: Boolean = true)

data class FlickerParams(
    val baseColor: LightColor = LightColor.KEEP,
    val baseBrightness: Float = 0.85f,
    /** Quiet time between flicker events, per light (seconds). */
    val calmMinSec: Float = 1f,
    val calmMaxSec: Float = 6f,
    /** Number of dark/bright flickers in one event. */
    val burstMin: Int = 2,
    val burstMax: Int = 8,
    /** Length of each flicker step (milliseconds). */
    val stepMinMs: Int = 60,
    val stepMaxMs: Int = 250,
    /** Brightness during the "dark" half of a flicker; 0 = fully off. */
    val dimLevel: Float = 0f,
    /** Chance that a bright half of a flicker is a full-brightness flash in one of [flashColors]. */
    val flashChance: Float = 0.35f,
    /** Each flash picks one of these at random. Empty = flashes use the steady colour. */
    val flashColors: List<LightColor> = listOf(LightColor.ARC),
    /** Chance that an event is a longer blackout instead of a burst. */
    val blackoutChance: Float = 0.1f,
    val blackoutMaxSec: Float = 2.5f,
    /** Average seconds between "surges" where every light flickers together; 0 = never. */
    val surgeEverySec: Float = 0f,
)

data class TxSettings(
    /** How long each command is broadcast before the next one may use that advertiser (ms). */
    val holdMs: Int = 150,
    /** How many advertisers to run in parallel (phones support 1 to ~4). */
    val parallel: Int = 3,
)

object Presets {
    val all: List<Pair<String, FlickerParams>> = listOf(
        "Electrical arc" to FlickerParams(),
        "Failing fluorescent" to FlickerParams(
            baseColor = LightColor.WHITE, baseBrightness = 0.9f, calmMinSec = 0.5f, calmMaxSec = 4f,
            burstMin = 1, burstMax = 5, stepMinMs = 40, stepMaxMs = 160, dimLevel = 0f,
            flashChance = 0f, blackoutChance = 0.2f, blackoutMaxSec = 3f,
        ),
        "Dying bulb" to FlickerParams(
            baseColor = LightColor.KEEP, baseBrightness = 0.7f, calmMinSec = 2f, calmMaxSec = 10f,
            burstMin = 1, burstMax = 3, stepMinMs = 150, stepMaxMs = 600, dimLevel = 0.15f,
            flashChance = 0f, blackoutChance = 0.05f, blackoutMaxSec = 1.5f,
        ),
        "Power surge" to FlickerParams(
            baseColor = LightColor.WHITE, calmMinSec = 3f, calmMaxSec = 15f, burstMin = 2,
            burstMax = 6, flashChance = 0.5f, blackoutChance = 0.15f, surgeEverySec = 20f,
        ),
    )
}

enum class FadeMode(val label: String) { ON_OFF("Fade on / off"), COLOURS("Colour to colour") }

data class FadeParams(
    val mode: FadeMode = FadeMode.ON_OFF,
    /** Colours in order. On/off mode uses the next one each cycle; empty = keep the light's colour. */
    val colors: List<LightColor> = emptyList(),
    val brightness: Float = 1f,
    /** Time fully on (on/off mode) or time on each colour (colour mode), seconds. */
    val holdSec: Float = 2f,
    /** Colour mode: time to fade from one colour to the next, seconds. */
    val fadeSec: Float = 2f,
    /** On/off mode: fade-on time, fade-off time and time fully off, seconds. */
    val fadeOnSec: Float = 1.5f,
    val fadeOffSec: Float = 1.5f,
    val offSec: Float = 1f,
)

/** A named set of lights, e.g. "Basement". */
data class LightCollection(val name: String, val ids: Set<Int>)

enum class ActionType(val label: String) { SOLID("Solid"), OFF("Off"), FADE("Fade"), FLICKER("Flicker") }

/** What a group of lights does in a routine. Settings for every type are kept so switching type loses nothing. */
data class RoutineAction(
    val type: ActionType = ActionType.SOLID,
    val color: LightColor = LightColor.WHITE,
    val brightness: Float = 1f,
    val fade: FadeParams = FadeParams(),
    val flicker: FlickerParams = FlickerParams(),
) {
    val isContinuous get() = type == ActionType.FADE || type == ActionType.FLICKER
}

/** One part of a routine: these lights do this action. */
data class RoutinePart(val lightIds: Set<Int> = emptySet(), val action: RoutineAction = RoutineAction())

data class Routine(val id: String, val name: String, val parts: List<RoutinePart>) {
    val isContinuous get() = parts.any { it.action.isContinuous && it.lightIds.isNotEmpty() }
}

/** One "on" period on a sequence timeline, in half-second steps: from step [start] up to (not including) step [end]. */
data class SeqBlock(val start: Int, val end: Int, val color: LightColor = LightColor.WHITE, val brightness: Float = 1f) {
    operator fun contains(step: Int) = step in start until end
}

/** One light's row on a sequence timeline. Blocks never overlap; gaps mean off. */
data class SeqRow(val lightId: Int, val blocks: List<SeqBlock> = emptyList())

/** A timeline of on/off periods per light, in half-second steps. */
data class Sequence(
    val id: String,
    val name: String,
    val lengthSec: Int = 30,
    /** true = start again at the end; false = turn the sequence's lights off at the end. */
    val loop: Boolean = true,
    val rows: List<SeqRow> = emptyList(),
) {
    val lightIds get() = rows.map { it.lightId }
    val steps get() = lengthSec * STEPS_PER_SEC

    /** Drops blocks past the end and trims ones that run over it. */
    fun trimmed(): Sequence = copy(rows = rows.map { r ->
        r.copy(blocks = r.blocks.filter { it.start < steps }.map { it.copy(end = minOf(it.end, steps)) }.sortedBy { it.start })
    })

    companion object {
        const val MAX_SEC = 60
        const val STEPS_PER_SEC = 2
        const val STEP_MS = 1000L / STEPS_PER_SEC
    }
}

/**
 * Runs a routine at a time of day: on chosen [days] every week, or once on [date].
 * [date] set = a one-time schedule (turned off after it runs); otherwise it repeats on [days].
 */
data class Schedule(
    val id: String,
    val routineId: String,
    val hour: Int = 6,
    val minute: Int = 0,
    val days: Set<java.time.DayOfWeek> = WEEKDAYS,
    val date: java.time.LocalDate? = null,
    val enabled: Boolean = true,
) {
    val isOnce get() = date != null
    val time: java.time.LocalTime get() = java.time.LocalTime.of(hour, minute)

    /** The first time this schedule runs strictly after [after], or null if it never will. */
    fun nextRun(after: java.time.ZonedDateTime): java.time.ZonedDateTime? {
        if (!enabled) return null
        date?.let { d ->
            val t = java.time.ZonedDateTime.of(d, time, after.zone)
            return if (t.isAfter(after)) t else null
        }
        if (days.isEmpty()) return null
        val start = after.toLocalDate()
        for (i in 0..7) {
            val day = start.plusDays(i.toLong())
            if (day.dayOfWeek in days) {
                val t = java.time.ZonedDateTime.of(day, time, after.zone)
                if (t.isAfter(after)) return t
            }
        }
        return null
    }

    companion object {
        val WEEKDAYS = java.time.DayOfWeek.entries.take(5).toSet()
        val WEEKEND = setOf(java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY)
        val EVERY_DAY = java.time.DayOfWeek.entries.toSet()
    }
}
