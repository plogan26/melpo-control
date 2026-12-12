package com.arcflicker.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Vectors produced by a C++ build of the original esphome-fastcon functions. */
class FastconTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private val k1 = intArrayOf(0x12, 0x34, 0x56, 0x78)
    private val k2 = intArrayOf(0x5e, 0x36, 0x7b, 0xc4)

    @Test fun matchesReferenceVectors() {
        assertEquals("6db64368931ddd05db15a83d72b329c827dbe6613eb77b76",
            hex(Fastcon.singleControl(k1, 0, 1, intArrayOf(0x00))))
        assertEquals("6db64368931ddd02db0ca83e8db329c827dbe6613eb7ac2a",
            hex(Fastcon.singleControl(k1, 7, 2, intArrayOf(0xff))))
        assertEquals("6db64368931dddcddb9cf83f8da309f858a4e6613eb72cbc",
            hex(Fastcon.singleControl(k1, 200, 3, intArrayOf(0xff, 0x10, 0x20, 0x30, 0x7f, 0x7f))))
        assertEquals("6db64368931dddfb67b1b4329f0f9aca0a67aa63130ba8a2",
            hex(Fastcon.singleControl(k2, 254, 12, intArrayOf(0x80 or 64, 0, 255, 0, 0, 0))))
        assertEquals("6db64368931ddd0467e8b4c1de0e67c90e62aa63130bb03c",
            hex(Fastcon.singleControl(k2, 1, 255, intArrayOf(0x81, 1, 2, 3, 4, 5))))
    }

    @Test fun lightOnEncoding() {
        val d = Fastcon.lightOn(1f, 10, 20, 30, 40, 50)
        assertEquals(listOf(0xff, 30, 10, 20, 40, 50), d.toList())
        assertEquals(0x81, Fastcon.lightOn(0f, 0, 0, 0, 0, 0)[0]) // never brightness 0 when on
    }

    @Test fun decodeRecoversKeyAndLight() {
        val key = intArrayOf(0xa1, 0x02, 0xf3, 0x44)
        for (data in listOf(intArrayOf(0x00), Fastcon.lightOn(0.5f, 1, 2, 3, 4, 5))) {
            val d = Fastcon.decode(Fastcon.singleControl(key, 42, 7, data))
            assertNotNull(d)
            assertEquals(key.toList(), d!!.key.toList())
            assertEquals(7, d.lightId)
            assertEquals(42, d.sequence)
        }
    }

    @Test fun decodeReadsGroupCommands() {
        val key = intArrayOf(0xa1, 0x02, 0xf3, 0x44)
        // "off" to a group is short: the key comes from the padding
        val off = Fastcon.decode(Fastcon.groupControl(key, 9, 5, Fastcon.lightOff()))!!
        assertEquals(5, off.groupId)
        assertNull(off.lightId)
        // a colour to a group is too long for that; it decodes with the key we already know
        val colour = Fastcon.groupControl(key, 9, 5, Fastcon.lightOn(1f, 0, 0, 0, 127, 127)) // white: no zero padding at the end
        assertNull(Fastcon.decode(colour))
        assertEquals(5, Fastcon.decode(colour, key)!!.groupId)
        // and a wrong known key is rejected
        assertNull(Fastcon.decode(colour, intArrayOf(1, 2, 3, 4)))
    }

    @Test fun decodeRejectsCorruption() {
        val p = Fastcon.singleControl(k1, 3, 1, intArrayOf(0x00))
        p[10] = (p[10].toInt() xor 0x01).toByte()
        assertNull(Fastcon.decode(p))
    }

    @Test fun parseKey() {
        assertEquals(listOf(0x12, 0x34, 0x56, 0x78), Fastcon.parseKey("12 34 56 78")!!.toList())
        assertNull(Fastcon.parseKey("1234567"))
    }
}
