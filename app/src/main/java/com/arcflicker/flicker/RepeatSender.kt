package com.arcflicker.flicker

import com.arcflicker.ble.Target
import kotlinx.coroutines.delay

/** Sends fixed commands (solid colours, off) several times, because a single broadcast can be missed. */
object RepeatSender {
    /** How many times a routine sends each light's solid colour or off. */
    const val ROUTINE_REPEATS = 3

    /**
     * Time for one round of [commands] to go out: they're broadcast [parallel] at a time for
     * [holdMs] each. The transmitter keeps only the newest command per light, so the next round
     * must not start before this one has gone out or the copies would merge into one.
     */
    fun roundMs(commands: Int, parallel: Int, holdMs: Long): Long {
        val p = parallel.coerceAtLeast(1)
        return ((commands + p - 1) / p) * holdMs + 100
    }

    suspend fun send(commands: List<Pair<Target, IntArray>>, rounds: Int, roundMs: Long, send: (Target, IntArray) -> Unit) {
        if (commands.isEmpty()) return
        repeat(rounds) { r ->
            commands.forEach { (t, d) -> send(t, d) }
            // Wait after the last round too, so the caller knows the commands have gone out.
            delay(roundMs)
        }
    }
}
