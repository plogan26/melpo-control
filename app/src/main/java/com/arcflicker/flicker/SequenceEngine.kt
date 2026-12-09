package com.arcflicker.flicker

import com.arcflicker.ble.Target
import com.arcflicker.data.Sequence
import com.arcflicker.protocol.Fastcon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/** Pure timeline logic, kept apart from timing so it can be tested. */
object SequencePlanner {
    /** What every light in [seq] should be showing during second [sec] (off when no block covers it). */
    fun stateAt(seq: Sequence, sec: Int, known: Collection<Int>): Map<Int, IntArray> =
        seq.rows.filter { it.lightId in known }.associate { row ->
            row.lightId to (row.blocks.firstOrNull { sec in it }?.let { it.color.at(it.brightness) } ?: Fastcon.lightOff())
        }

    /** Lights whose state differs from [prev] (all of them when [prev] is null). Lights that left the sequence go off. */
    fun changes(prev: Map<Int, IntArray>?, now: Map<Int, IntArray>): Map<Int, IntArray> {
        val out = now.filter { (id, d) -> prev?.get(id)?.contentEquals(d) != true }.toMutableMap()
        prev?.keys?.filter { it !in now }?.forEach { out[it] = Fastcon.lightOff() }
        return out
    }

    /** One "All" broadcast when every known light changes to the same thing (perfect sync); otherwise one command per light. */
    fun targets(changes: Map<Int, IntArray>, known: Collection<Int>): List<Pair<Target, IntArray>> {
        val distinct = changes.values.distinctBy { it.toList() }
        if (distinct.size == 1 && known.isNotEmpty() && changes.keys.containsAll(known)) return listOf(Target.ALL to distinct[0])
        return changes.entries.sortedBy { it.key }.map { Target.Light(it.key) to it.value }
    }
}

/**
 * Plays a sequence second by second. Only lights that change are sent each second, and each change
 * is sent again half a second later, because a single broadcast can be missed. The sequence is read
 * from [seq] every second, so edits made while it plays take effect straight away.
 */
class SequenceEngine(
    private val known: () -> Collection<Int>,
    private val send: (Target, IntArray) -> Unit,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** Lights the engine has been playing; these are the ones to switch off when it stops. */
    @Volatile var playedIds: Set<Int> = emptySet(); private set

    fun start(scope: CoroutineScope, seq: StateFlow<Sequence?>, position: MutableStateFlow<Int?>, onFinished: () -> Unit): Job = scope.launch {
        var prev: Map<Int, IntArray>? = null
        var sec = 0
        var tick = 0L
        val t0 = clockMs()
        suspend fun waitUntil(ms: Long) { delay((t0 + ms - clockMs()).coerceAtLeast(0)) }
        try {
            while (coroutineContext.isActive) {
                val q = seq.value ?: break
                if (sec >= q.lengthSec) {
                    if (q.loop) sec = 0
                    else {
                        val off = q.lightIds.filter { it in known() }.associateWith { Fastcon.lightOff() }
                        emit(off); waitUntil(tick * 1000 + 500); emit(off)
                        onFinished()
                        break
                    }
                }
                position.value = sec
                playedIds = playedIds + q.lightIds
                val now = SequencePlanner.stateAt(q, sec, known())
                val changed = SequencePlanner.changes(prev, now)
                emit(changed)
                prev = now
                waitUntil(tick * 1000 + 500)
                emit(changed)
                tick++; sec++
                waitUntil(tick * 1000)
            }
        } finally {
            position.value = null
        }
    }

    /** Turns off every light this engine has played. */
    fun allOff() = emit(playedIds.filter { it in known() }.associateWith { Fastcon.lightOff() })

    private fun emit(changes: Map<Int, IntArray>) {
        if (changes.isEmpty()) return
        SequencePlanner.targets(changes, known()).forEach { (t, d) -> send(t, d) }
    }
}
