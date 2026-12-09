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
    /** What every light in [seq] should be showing during step [step] (off when no block covers it). */
    fun stateAt(seq: Sequence, step: Int, known: Collection<Int>): Map<Int, IntArray> =
        seq.rows.filter { it.lightId in known }.associate { row ->
            row.lightId to (row.blocks.firstOrNull { step in it }?.let { it.color.at(it.brightness) } ?: Fastcon.lightOff())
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
 * Plays a sequence in half-second steps. Only lights that change are sent each step. A single
 * broadcast can be missed, so each change is sent again halfway through its step, and once more
 * at the start of the next step if the light stays the same. The sequence is read
 * from [seq] every step, so edits made while it plays take effect straight away.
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
        var lastChanged = emptySet<Int>()
        var step = 0
        var tick = 0L
        val t0 = clockMs()
        suspend fun waitUntil(ms: Long) { delay((t0 + ms - clockMs()).coerceAtLeast(0)) }
        try {
            while (coroutineContext.isActive) {
                val q = seq.value ?: break
                if (step >= q.steps) {
                    if (q.loop) step = 0
                    else {
                        val off = q.lightIds.filter { it in known() }.associateWith { Fastcon.lightOff() }
                        emit(off); waitUntil((tick + 1) * Sequence.STEP_MS); emit(off)
                        onFinished()
                        break
                    }
                }
                position.value = step
                playedIds = playedIds + q.lightIds
                val now = SequencePlanner.stateAt(q, step, known())
                val changed = SequencePlanner.changes(prev, now)
                // Repeat the previous step's changes once, in case a broadcast was missed.
                val repeat = lastChanged.filter { it !in changed && it in now }.associateWith { now.getValue(it) }
                emit(changed + repeat)
                prev = now
                lastChanged = changed.keys
                // Send this step's changes a second time halfway through the step, so even a
                // half-second block gets two chances to reach its light.
                waitUntil(tick * Sequence.STEP_MS + Sequence.STEP_MS / 2)
                emit(changed)
                tick++; step++
                waitUntil(tick * Sequence.STEP_MS)
            }
        } finally {
            position.value = null
        }
    }

    companion object {
        /** Each sequence command is broadcast at least this long (a 150 ms broadcast is often missed). */
        const val HOLD_MS = 250L
    }

    /** Turns off every light this engine has played. */
    fun allOff() = emit(playedIds.filter { it in known() }.associateWith { Fastcon.lightOff() })

    private fun emit(changes: Map<Int, IntArray>) {
        if (changes.isEmpty()) return
        SequencePlanner.targets(changes, known()).forEach { (t, d) -> send(t, d) }
    }
}
