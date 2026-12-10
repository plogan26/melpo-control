package com.arcflicker.flicker

import com.arcflicker.ble.Target
import com.arcflicker.data.FadeMode
import com.arcflicker.data.FadeParams
import com.arcflicker.data.LightColor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FadeEngineTest {
    private val red = LightColor.custom(255, 0, 0)
    private val blue = LightColor.custom(0, 0, 255)

    @Test fun onOffRampsUpAndDownWithOffGap() = runTest {
        val sent = mutableListOf<Pair<Long, IntArray>>()
        val p = FadeParams(FadeMode.ON_OFF, listOf(red), 1f, holdSec = 2f, fadeOnSec = 1f, fadeOffSec = 1f, offSec = 3f)
        val job = FadeEngine(MutableStateFlow(p), { 3 }, { _, d, _ -> sent += currentTime to d }).start(backgroundScope, listOf(Target.ALL))
        advanceTimeBy(7_000) // one full cycle = 1 + 2 + 1 + 3
        job.cancel()
        val bri = sent.map { (t, d) -> t to (d[0] and 0x7f) }
        // rising during the first second, full (127) at the top, then an off command
        assertTrue(bri.filter { it.first < 1000 }.zipWithNext().all { (a, b) -> b.second >= a.second })
        assertEquals(127, bri.first { it.first >= 900 }.second)
        assertTrue(sent.any { it.second.size == 1 && it.second[0] == 0 })
        // nothing sent while it stays off (4 s .. 7 s)
        assertTrue(sent.none { it.first in 4_001..6_999 })
    }

    @Test fun stepsIgnoreSendTime() = runTest {
        // A 2 s fade-on is about 20 steps no matter how long the send time is.
        val holds = mutableListOf<Long?>()
        val p = FadeParams(FadeMode.ON_OFF, listOf(red), 1f, holdSec = 5f, fadeOnSec = 2f)
        val job = FadeEngine(MutableStateFlow(p), { 3 }, { _, _, h -> holds += h }).start(backgroundScope, listOf(Target.ALL))
        advanceTimeBy(2_050)
        job.cancel()
        assertEquals(20, holds.size)
        assertTrue(holds.dropLast(1).all { it == FadeEngine.STEP_MS })
        assertEquals(null, holds.last()) // the last step uses the normal send time so it lands
        assertEquals(100L, FadeEngine.stepFor(1, 3))
        assertEquals(200L, FadeEngine.stepFor(5, 3))
    }

    @Test fun colourModePassesThroughMix() = runTest {
        val sent = mutableListOf<IntArray>()
        val p = FadeParams(FadeMode.COLOURS, listOf(red, blue), 1f, holdSec = 1f, fadeSec = 2f)
        val job = FadeEngine(MutableStateFlow(p), { 3 }, { _, d, _ -> sent += d }).start(backgroundScope, listOf(Target.Light(1)))
        advanceTimeBy(8_000)
        job.cancel()
        // payload is [bri, B, R, G, ...]: find a step that's part red and part blue, and one fully blue
        assertTrue(sent.any { it.size == 6 && it[1] in 60..200 && it[2] in 60..200 })
        assertTrue(sent.any { it.size == 6 && it[1] == 255 && it[2] == 0 })
    }
}
