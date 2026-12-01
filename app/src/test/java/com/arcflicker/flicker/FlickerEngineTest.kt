package com.arcflicker.flicker

import com.arcflicker.ble.Target
import com.arcflicker.data.FlickerParams
import com.arcflicker.data.LightColor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class FlickerEngineTest {
    @Test fun lightsFlickerIndependently() = runTest {
        val sent = mutableListOf<Triple<Long, Target, IntArray>>()
        val engine = FlickerEngine(MutableStateFlow(FlickerParams()), { t, d -> sent += Triple(currentTime, t, d) }, Random(1))
        val job = engine.start(backgroundScope, listOf(1, 2, 3))
        advanceTimeBy(60_000)
        job.cancel()

        for (id in 1..3) {
            val mine = sent.filter { it.second == Target.Light(id) }
            val offs = mine.count { it.third.size == 1 && it.third[0] == 0 }
            println("light $id: ${mine.size} commands, $offs offs")
            assertTrue("light $id should flicker", offs > 5)
        }
        // staggered: the lights' off-moments should not line up
        val offTimes = (1..3).map { id -> sent.filter { it.second == Target.Light(id) && it.third[0] == 0 }.map { it.first }.toSet() }
        assertTrue(offTimes[0] != offTimes[1] && offTimes[1] != offTimes[2])
    }

    @Test fun surgeUsesAllGroup() = runTest {
        val sent = mutableListOf<Target>()
        val engine = FlickerEngine(MutableStateFlow(FlickerParams(surgeEverySec = 5f)), { t, _ -> sent += t }, Random(2))
        val job = engine.start(backgroundScope, listOf(1, 2))
        advanceTimeBy(120_000)
        job.cancel()
        assertTrue(sent.count { it == Target.ALL } > 5)
    }

    @Test fun flashesUseEveryPaletteColour() = runTest {
        val palette = listOf(LightColor.custom(255, 0, 0), LightColor.custom(0, 255, 0), LightColor.custom(0, 0, 255))
        val sent = mutableListOf<IntArray>()
        val engine = FlickerEngine(MutableStateFlow(FlickerParams(flashChance = 1f, flashColors = palette)), { _, d -> sent += d }, Random(3))
        val job = engine.start(backgroundScope, listOf(1))
        advanceTimeBy(60_000)
        job.cancel()
        for (c in palette) assertTrue("${c.r},${c.g},${c.b} used", sent.any { it.contentEquals(c.at(1f)) })
    }
}
