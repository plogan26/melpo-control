package com.arcflicker.flicker

import com.arcflicker.ble.Target
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RepeatSenderTest {
    @Test fun eachCommandGoesOutThreeTimesInSeparateRounds() = runTest {
        val cmds = (1..5).map { Target.Light(it) to Fastcon.lightOff() }
        val sent = mutableListOf<Pair<Long, Target>>()
        val round = RepeatSender.roundMs(cmds.size, parallel = 3, holdMs = 150)
        assertEquals(400L, round) // 5 lights, 3 at a time = 2 batches of 150 ms, plus margin
        RepeatSender.send(cmds, RepeatSender.ROUTINE_REPEATS, round) { t, _ -> sent += currentTime to t }
        (1..5).forEach { id -> assertEquals(3, sent.count { it.second == Target.Light(id) }) }
        assertEquals(listOf(0L, 400L, 800L), sent.map { it.first }.distinct())
        assertEquals(1200L, currentTime) // returns only after the last round has had time to go out
    }

    @Test fun nothingToSend() = runTest {
        RepeatSender.send(emptyList(), 3, 400) { _, _ -> error("should not send") }
        assertEquals(0L, currentTime)
    }
}
