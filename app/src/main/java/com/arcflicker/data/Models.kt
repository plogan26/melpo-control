package com.arcflicker.data

import com.arcflicker.protocol.Fastcon

/**
 * A colour as the lights understand it: RGB channels (0-255) plus warm/cold white LEDs.
 * The white channels appear to use 0-127: the only white command captured from the BRMesh
 * app is ...7f 7f, and 255 is ignored by the lights.
 */
enum class LightColor(val label: String, val r: Int, val g: Int, val b: Int, val warm: Int, val cold: Int) {
    /** Sends brightness only, so the light keeps whatever colour it already has. */
    KEEP("Keep current colour", -1, -1, -1, -1, -1),
    WARM("Warm white", 0, 0, 0, 127, 0),
    NEUTRAL("Neutral white", 0, 0, 0, 127, 127),
    COOL("Cool white", 0, 0, 0, 0, 127),
    ARC("Arc blue-white", 90, 130, 255, 0, 127),
    BLUE("Blue", 0, 0, 255, 0, 0),
    CYAN("Cyan", 0, 255, 255, 0, 0),
    PURPLE("Purple", 150, 0, 255, 0, 0),
    RED("Red", 255, 0, 0, 0, 0),
    ORANGE("Orange", 255, 70, 0, 0, 0),
    YELLOW("Yellow", 255, 170, 0, 0, 0),
    GREEN("Green", 0, 255, 0, 0, 0);

    fun at(brightness: Float): IntArray =
        if (this == KEEP) Fastcon.lightBrightness(brightness) else Fastcon.lightOn(brightness, r, g, b, warm, cold)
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
    /** Chance that a bright half of a flicker is an over-bright flash in flashColor. */
    val flashChance: Float = 0.35f,
    val flashColor: LightColor = LightColor.ARC,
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
            baseColor = LightColor.COOL, baseBrightness = 0.9f, calmMinSec = 0.5f, calmMaxSec = 4f,
            burstMin = 1, burstMax = 5, stepMinMs = 40, stepMaxMs = 160, dimLevel = 0f,
            flashChance = 0f, blackoutChance = 0.2f, blackoutMaxSec = 3f,
        ),
        "Dying bulb" to FlickerParams(
            baseColor = LightColor.WARM, baseBrightness = 0.7f, calmMinSec = 2f, calmMaxSec = 10f,
            burstMin = 1, burstMax = 3, stepMinMs = 150, stepMaxMs = 600, dimLevel = 0.15f,
            flashChance = 0f, blackoutChance = 0.05f, blackoutMaxSec = 1.5f,
        ),
        "Power surge" to FlickerParams(
            baseColor = LightColor.NEUTRAL, calmMinSec = 3f, calmMaxSec = 15f, burstMin = 2,
            burstMax = 6, flashChance = 0.5f, blackoutChance = 0.15f, surgeEverySec = 20f,
        ),
    )
}
