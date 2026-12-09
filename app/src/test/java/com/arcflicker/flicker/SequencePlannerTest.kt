package com.arcflicker.flicker

import com.arcflicker.ble.Target
import com.arcflicker.data.LightColor
import com.arcflicker.data.SeqBlock
import com.arcflicker.data.SeqRow
import com.arcflicker.data.Sequence
import com.arcflicker.data.sequenceFromJson
import com.arcflicker.data.toJson
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SequencePlannerTest {
    private val red = LightColor.presets.first { it.label == "Red" }
    private val seq = Sequence("s", "Test", lengthSec = 6, rows = listOf(
        SeqRow(1, listOf(SeqBlock(0, 2, red, 1f), SeqBlock(4, 6, LightColor.WHITE, 0.5f))),
        SeqRow(3, listOf(SeqBlock(1, 3, red, 1f))),
    ))

    @Test fun stateFollowsBlocks() {
        val off = Fastcon.lightOff()
        val s0 = SequencePlanner.stateAt(seq, 0, listOf(1, 3))
        assertArrayEquals(red.at(1f), s0[1])
        assertArrayEquals(off, s0[3])
        val s2 = SequencePlanner.stateAt(seq, 2, listOf(1, 3))
        assertArrayEquals(off, s2[1]) // block end is exclusive
        assertArrayEquals(red.at(1f), s2[3])
        val s4 = SequencePlanner.stateAt(seq, 4, listOf(1, 3))
        assertArrayEquals(LightColor.WHITE.at(0.5f), s4[1])
    }

    @Test fun unknownLightsAreSkipped() {
        assertEquals(setOf(1), SequencePlanner.stateAt(seq, 0, listOf(1)).keys)
    }

    @Test fun onlyChangesAreSent() {
        val k = listOf(1, 3)
        val s0 = SequencePlanner.stateAt(seq, 0, k)
        val s1 = SequencePlanner.stateAt(seq, 1, k)
        assertEquals(setOf(1, 3), SequencePlanner.changes(null, s0).keys)
        assertEquals(setOf(3), SequencePlanner.changes(s0, s1).keys)
        // a light removed from the sequence is switched off
        val gone = SequencePlanner.changes(s0, mapOf(3 to Fastcon.lightOff()))
        assertArrayEquals(Fastcon.lightOff(), gone[1])
    }

    @Test fun allLightsSameChangeUsesAllGroup() {
        val c = mapOf(1 to Fastcon.lightOff(), 3 to Fastcon.lightOff())
        assertEquals(listOf(Target.ALL), SequencePlanner.targets(c, listOf(1, 3)).map { it.first })
        assertEquals(listOf(Target.Light(1), Target.Light(3)), SequencePlanner.targets(c, listOf(1, 3, 5)).map { it.first })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun halfSecondBlockIsSentTwice() = runTest {
        // A chase: each light on for one half-second step, one after another.
        val chase = Sequence("c", "Chase", lengthSec = 2, loop = false, rows = (0 until 4).map { SeqRow(it + 1, listOf(SeqBlock(it, it + 1, red))) })
        val sent = mutableListOf<Pair<Target, IntArray>>()
        val engine = SequenceEngine({ listOf(1, 2, 3, 4, 5) }, { t, d -> sent += t to d }, { testScheduler.currentTime })
        engine.start(this, MutableStateFlow(chase), MutableStateFlow(null)) {}.join()
        (1..4).forEach { id ->
            val ons = sent.count { it.first == Target.Light(id) && it.second.contentEquals(red.at(1f)) }
            assertTrue("light $id was sent 'on' $ons times", ons >= 2)
        }
    }

    @Test fun jsonRoundTrip() {
        val back = sequenceFromJson(seq.copy(loop = false).toJson())
        assertEquals(seq.copy(loop = false), back)
    }

    @Test fun trimDropsBlocksPastTheEnd() {
        // lengths are in seconds, blocks in half-second steps
        val t = seq.copy(lengthSec = 2).trimmed()
        assertEquals(listOf(SeqBlock(0, 2, red, 1f)), t.rows[0].blocks)
        val u = seq.copy(lengthSec = 1).trimmed()
        assertEquals(listOf(SeqBlock(1, 2, red, 1f)), u.rows[1].blocks)
    }

    @Test fun oldWholeSecondSavesAreConverted() {
        val old = org.json.JSONObject(seq.toJson().toString()).apply { remove("stepMs") }
        val back = sequenceFromJson(old)!!
        assertEquals(listOf(SeqBlock(0, 4, red, 1f), SeqBlock(8, 12, LightColor.WHITE, 0.5f)), back.rows[0].blocks)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun playOnceThenOff() = runTest {
        val sent = mutableListOf<Pair<Target, IntArray>>()
        val engine = SequenceEngine({ listOf(1, 3) }, { t, d -> sent += t to d }, { testScheduler.currentTime })
        var finished = false
        val flow = MutableStateFlow<Sequence?>(seq.copy(loop = false, lengthSec = 2))
        val pos = MutableStateFlow<Int?>(null)
        val job = engine.start(this, flow, pos) { finished = true }
        advanceTimeBy(10_000)
        job.join()
        assertTrue(finished)
        assertNull(pos.value)
        // last commands turn both lights off
        val last = sent.takeLast(1)
        assertEquals(Target.ALL, last[0].first)
        assertArrayEquals(Fastcon.lightOff(), last[0].second)
        // Each step sends what changed plus a repeat of the previous step's changes.
        // step 0: 1 red, 3 off · step 1: both red (one "All") · step 2: 1 off, 3 red · step 3: both off · end: off twice.
        // Each step's changes go out at its start and again halfway through.
        val L1 = Target.Light(1); val L3 = Target.Light(3); val A = Target.ALL
        // (start of step 1 = light 3's change plus a repeat of light 1, both red, so one "All"; halfway = light 3 only)
        assertEquals(listOf(L1, L3, L1, L3, A, L3, L1, L3, L1, A, L3, A, A), sent.map { it.first })
    }
}
