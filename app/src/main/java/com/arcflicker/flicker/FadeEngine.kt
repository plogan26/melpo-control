package com.arcflicker.flicker

import com.arcflicker.ble.Target
import com.arcflicker.data.FadeMode
import com.arcflicker.data.FadeParams
import com.arcflicker.data.LightColor
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Fades the chosen lights together, either on/off or from colour to colour.
 * Fades are sent as a series of small steps about every [STEP_MS], whatever the send-time setting,
 * so a fade is as smooth as the radio allows. In-between steps are broadcast only until the next one
 * ([send]'s third argument is that exact time); the final step of a fade uses the normal send time
 * (null) so the end state is sure to land. Parameters are read live from [params].
 */
class FadeEngine(
    private val params: StateFlow<FadeParams>,
    /** How many broadcasters run at once; more lights than this make each step a little longer. */
    private val parallel: () -> Int,
    private val send: (Target, IntArray, Long?) -> Unit,
) {
    fun start(scope: CoroutineScope, targets: List<Target>): Job = scope.launch {
        var i = 0
        var first = true
        while (coroutineContext.isActive) {
            val p = params.value
            val colors = p.colors.ifEmpty { listOf(LightColor.KEEP) }
            val cur = colors[i % colors.size]
            when (p.mode) {
                FadeMode.ON_OFF -> {
                    ramp(targets, p.fadeOnSec) { t -> state(cur, p.brightness * t * t) }
                    delay(ms(p.holdSec))
                    ramp(targets, params.value.fadeOffSec) { t -> state(cur, p.brightness * (1 - t) * (1 - t)) }
                    delay(ms(params.value.offSec))
                }
                FadeMode.COLOURS -> {
                    if (first) emit(targets, state(cur, p.brightness))
                    delay(ms(p.holdSec))
                    val next = colors[(i + 1) % colors.size]
                    val q = params.value
                    ramp(targets, q.fadeSec) { t -> state(mix(cur, next, t), q.brightness) }
                }
            }
            first = false
            i++
        }
    }

    /** Leaves the lights steady on the first colour. */
    fun restore(targets: List<Target>) {
        val p = params.value
        emit(targets, state(p.colors.firstOrNull() ?: LightColor.KEEP, p.brightness))
    }

    private suspend fun ramp(targets: List<Target>, seconds: Float, at: (Float) -> IntArray) {
        val total = ms(seconds)
        val step = stepFor(targets.size, parallel())
        val steps = (total / step).toInt().coerceAtLeast(1)
        for (k in 1..steps) {
            emit(targets, at(k.toFloat() / steps), if (k == steps) null else step)
            delay(total / steps)
        }
    }

    private fun emit(targets: List<Target>, data: IntArray, holdMs: Long? = null) = targets.forEach { send(it, data, holdMs) }

    // On/off ramps use t² because eyes are far more sensitive to changes at low brightness;
    // a linear ramp looks like it jumps on quickly and then crawls.
    private fun state(c: LightColor, brightness: Float): IntArray =
        if (brightness < 0.5f / 127f) Fastcon.lightOff() else c.at(brightness)

    private fun ms(sec: Float) = (sec * 1000).toLong().coerceAtLeast(0)

    companion object {
        /** About the fastest Android broadcasts can change (its minimum advertising interval). */
        const val STEP_MS = 100L

        /** Time per fade step: every light must get its update before the next step starts. */
        fun stepFor(targets: Int, parallel: Int): Long =
            STEP_MS * ((targets + parallel.coerceAtLeast(1) - 1) / parallel.coerceAtLeast(1)).coerceAtLeast(1)

        fun mix(a: LightColor, b: LightColor, t: Float): LightColor {
            fun l(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
            return LightColor.custom(l(a.r, b.r), l(a.g, b.g), l(a.b, b.b)).copy(warm = l(a.warm, b.warm), cold = l(a.cold, b.cold))
        }
    }
}
