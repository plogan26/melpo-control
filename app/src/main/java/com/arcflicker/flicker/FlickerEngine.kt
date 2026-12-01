package com.arcflicker.flicker

import com.arcflicker.ble.Target
import com.arcflicker.data.FlickerParams
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Drives each light independently: steady light, then at a random moment a burst of
 * random-length dark/bright flickers (sometimes with an over-bright arc flash) or a short
 * blackout. Every light has its own timing, so they never flicker in step, except during
 * an optional "surge" where they all flicker together.
 *
 * Parameters are read live from [params], so slider changes apply immediately.
 */
class FlickerEngine(
    private val params: StateFlow<FlickerParams>,
    private val send: (Target, IntArray) -> Unit,
    private val rnd: Random = Random.Default,
) {
    private val surging = MutableStateFlow(false)

    /** @param surgeTargets where surges are sent: the "All" group, or each light taking part. */
    fun start(scope: CoroutineScope, lightIds: List<Int>, surgeTargets: List<Target> = listOf(Target.ALL)): Job = scope.launch {
        lightIds.forEach { id -> launch { lightLoop(id) } }
        launch { surgeLoop(lightIds, surgeTargets) }
    }

    /** Puts every light back to its steady colour. */
    fun restore(lightIds: List<Int>) {
        val p = params.value
        lightIds.forEach { send(Target.Light(it), p.baseColor.at(p.baseBrightness)) }
    }

    private suspend fun out(id: Int, data: IntArray) {
        surging.first { !it } // per-light flickers pause while a surge drives all lights
        send(Target.Light(id), data)
    }

    private suspend fun lightLoop(id: Int) {
        var p = params.value
        out(id, p.baseColor.at(p.baseBrightness))
        delay(rnd.nextLong(0, (p.calmMaxSec * 1000).toLong().coerceAtLeast(1))) // stagger the start
        while (currentCoroutineContextActive()) {
            p = params.value
            delay(randMs(p.calmMinSec * 1000, p.calmMaxSec * 1000))
            p = params.value
            if (rnd.nextFloat() < p.blackoutChance) {
                out(id, Fastcon.lightOff())
                delay(randMs(p.stepMaxMs.toFloat(), p.blackoutMaxSec * 1000))
                // power often stutters back on
                burst(p) { out(id, it) }
            } else {
                burst(p) { out(id, it) }
            }
            out(id, params.value.let { it.baseColor.at(it.baseBrightness) })
        }
    }

    private suspend fun burst(p: FlickerParams, emit: suspend (IntArray) -> Unit) {
        val n = randInt(p.burstMin, p.burstMax)
        repeat(n) {
            emit(dark(p))
            delay(step(p))
            val flash = rnd.nextFloat() < p.flashChance
            emit(if (flash) (p.flashColors.randomOrNull(rnd) ?: p.baseColor).at(1f) else p.baseColor.at(p.baseBrightness * (0.6f + 0.4f * rnd.nextFloat())))
            delay(step(p))
        }
    }

    private suspend fun surgeLoop(lightIds: List<Int>, surgeTargets: List<Target>) {
        while (currentCoroutineContextActive()) {
            val every = params.value.surgeEverySec
            if (every <= 0f) { delay(1000); continue }
            // exponential wait: surges arrive at random, averaging `every` seconds apart
            delay((-ln(1.0 - rnd.nextDouble()) * every * 1000).toLong().coerceIn(1000, 600_000))
            if (params.value.surgeEverySec <= 0f) continue
            surging.value = true
            try {
                val p = params.value
                burst(p) { d -> surgeTargets.forEach { send(it, d) } }
                surgeTargets.forEach { send(it, p.baseColor.at(p.baseBrightness)) }
                delay(p.stepMaxMs.toLong())
            } finally {
                surging.value = false
            }
            restore(lightIds)
        }
    }

    private fun dark(p: FlickerParams) =
        if (p.dimLevel <= 0.01f) Fastcon.lightOff() else p.baseColor.at(p.dimLevel)

    private fun step(p: FlickerParams) = randMs(p.stepMinMs.toFloat(), p.stepMaxMs.toFloat())

    private fun randMs(a: Float, b: Float): Long {
        val lo = min(a, b).toLong().coerceAtLeast(1); val hi = max(a, b).toLong().coerceAtLeast(lo + 1)
        return rnd.nextLong(lo, hi + 1)
    }

    private fun randInt(a: Int, b: Int) = rnd.nextInt(min(a, b), max(a, b) + 1)

    private suspend fun currentCoroutineContextActive() = kotlin.coroutines.coroutineContext.isActive
}
