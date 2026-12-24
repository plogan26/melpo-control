package com.arcflicker.watch

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WatchProtocolTest {
    @Test fun listRoundTrip() {
        val items = listOf(WatchProtocol.Item("a", "Porch on"), WatchProtocol.Item("b", "All off | night"))
        assertEquals(items, WatchProtocol.decode(WatchProtocol.encode(items)))
        assertEquals(emptyList<WatchProtocol.Item>(), WatchProtocol.decode(null))
        assertEquals(emptyList<WatchProtocol.Item>(), WatchProtocol.decode("garbage"))
    }

    @Test fun results() {
        assertEquals(true to "All off | night", WatchProtocol.parseResult(WatchProtocol.ok("All off | night")))
        assertEquals(false to "No key", WatchProtocol.parseResult(WatchProtocol.err("No key")))
    }

    @Test fun watchCopyMatches() {
        val phone = java.io.File("src/main/java/com/arcflicker/watch/WatchProtocol.kt").readText()
        val watch = java.io.File("../wear/src/main/java/com/arcflicker/watch/WatchProtocol.kt").readText()
        // Only the doc comment differs.
        assertEquals(phone.substringAfter("object WatchProtocol"), watch.substringAfter("object WatchProtocol"))
    }
}
