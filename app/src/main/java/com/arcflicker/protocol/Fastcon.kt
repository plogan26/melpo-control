/*
 * BRMesh / Broadlink "Fastcon" BLE advertisement protocol.
 *
 * Ported from dennispg/esphome-fastcon (MIT License), which builds on the protocol
 * analysis by Mooody. Lights are not connected to; commands are broadcast as BLE
 * manufacturer-specific advertisements (company id 0xFFF0) that every light hears.
 */
package com.arcflicker.protocol

object Fastcon {
    const val MANUFACTURER_ID = 0xFFF0

    private val DEFAULT_ENCRYPT_KEY = intArrayOf(0x5e, 0x36, 0x7b, 0xc4)
    private val ADDRESS = intArrayOf(0xC1, 0xC2, 0xC3)
    private const val WHITENING_SEED = 0x25
    private const val PREFIX_LEN = 0x0f // bytes of whitening stream discarded before the payload

    /** Parses an 8-hex-digit mesh key ("1a2b3c4d") into 4 bytes, big-endian. Returns null if invalid. */
    fun parseKey(text: String): IntArray? {
        val clean = text.replace(" ", "").lowercase()
        if (clean.length != 8 || clean.any { it !in "0123456789abcdef" }) return null
        return IntArray(4) { clean.substring(it * 2, it * 2 + 2).toInt(16) }
    }

    fun keyToString(key: IntArray) = key.joinToString("") { "%02x".format(it) }

    // ---------------------------------------------------------------- light data

    /** Light-state bytes: [0x00] for off, else [0x80|brightness, B, R, G, warm, cold]. */
    fun lightOff(): IntArray = intArrayOf(0x00)

    /**
     * @param brightness 0..1 (sent as 1..127; "on" never goes out as 0)
     * @param r g b warm cold 0..255
     */
    fun lightOn(brightness: Float, r: Int, g: Int, b: Int, warm: Int, cold: Int): IntArray {
        val bri = Math.round(brightness.coerceIn(0f, 1f) * 127f).coerceIn(1, 127)
        return intArrayOf(0x80 or bri, b and 0xff, r and 0xff, g and 0xff, warm and 0xff, cold and 0xff)
    }

    /** Brightness only; the light keeps its current colour. */
    fun lightBrightness(brightness: Float): IntArray {
        val bri = Math.round(brightness.coerceIn(0f, 1f) * 127f).coerceIn(1, 127)
        return intArrayOf(0x80 or bri)
    }

    // ---------------------------------------------------------------- commands

    /** Builds the 24-byte manufacturer-data payload addressed to one light. */
    fun singleControl(key: IntArray, sequence: Int, lightId: Int, lightData: IntArray): ByteArray {
        val inner = IntArray(12)
        inner[0] = 2 or ((lightData.size + 1) shl 4)
        inner[1] = lightId and 0xff
        lightData.copyInto(inner, 2)
        return generateCommand(key, sequence, 5, lightId, inner, forward = true)
    }

    /** Builds a payload addressed to a group (0 = the app's "All" group). */
    fun groupControl(key: IntArray, sequence: Int, groupId: Int, lightData: IntArray): ByteArray {
        val inner = IntArray(12)
        inner[0] = ((lightData.size + 3) shl 4) or 3
        inner[1] = 0x2A
        inner[2] = 0xA8
        inner[3] = groupId and 0xff
        lightData.copyInto(inner, 4)
        return generateCommand(key, sequence, 5, 0, inner, forward = true)
    }

    private fun generateCommand(
        key: IntArray, sequence: Int, n: Int, lightId: Int, data: IntArray, forward: Boolean,
    ): ByteArray {
        val body = IntArray(data.size + 4)
        val i2 = lightId / 256
        body[0] = (i2 and 0x0f) or ((n and 0x07) shl 4) or (if (forward) 0x80 else 0)
        body[1] = sequence and 0xff
        body[2] = key[3]
        data.copyInto(body, 4)
        var checksum = 0
        for (i in body.indices) if (i != 3) checksum += body[i]
        body[3] = checksum and 0xff
        for (i in 0 until 4) body[i] = DEFAULT_ENCRYPT_KEY[i and 3] xor body[i]
        for (i in data.indices) body[4 + i] = key[i and 3] xor body[4 + i]
        return preparePayload(body)
    }

    private fun preparePayload(body: IntArray): ByteArray {
        val dataOffset = 0x12
        val size = dataOffset + ADDRESS.size + body.size
        val buf = IntArray(size + 2)
        buf[0x0f] = 0x71; buf[0x10] = 0x0f; buf[0x11] = 0x55
        for (i in ADDRESS.indices) buf[dataOffset + ADDRESS.size - i - 1] = ADDRESS[i]
        body.copyInto(buf, dataOffset + ADDRESS.size)
        for (i in PREFIX_LEN until PREFIX_LEN + ADDRESS.size + 3) buf[i] = reverse8(buf[i])
        val crc = crc16(body)
        buf[size] = crc and 0xff
        buf[size + 1] = (crc shr 8) and 0xff
        whiten(buf)
        return ByteArray(buf.size - PREFIX_LEN) { buf[PREFIX_LEN + it].toByte() }
    }

    // ---------------------------------------------------------------- decoding (for learning the key)

    data class Decoded(val key: IntArray, val sequence: Int, val inner: IntArray) {
        /** Light id for single-light commands, or null for group/other commands. */
        val lightId: Int? get() = if (inner[0] and 0x0f == 2) inner[1] else null

        /** Group id for group commands (0 = "All"), or null for other commands. */
        val groupId: Int? get() = if (inner[0] and 0x0f == 3 && inner[1] == 0x2A && inner[2] == 0xA8) inner[3] else null
    }

    /**
     * Tries to decode a received 0xFFF0 manufacturer payload and recover the mesh key.
     * Works because commands are zero-padded to 12 bytes, so the last 4 encrypted bytes
     * of a short command are the key itself. Verified with the checksum and CRC.
     * Long commands (e.g. a colour sent to a group) don't have enough padding; give [knownKey]
     * to decode those with a key you already have.
     */
    fun decode(payload: ByteArray, knownKey: IntArray? = null): Decoded? {
        if (payload.size != 24) return null
        val buf = IntArray(PREFIX_LEN + payload.size)
        for (i in payload.indices) buf[PREFIX_LEN + i] = payload[i].toInt() and 0xff
        whiten(buf) // whitening is an XOR keystream, so applying it again removes it
        val expectedHead = intArrayOf(reverse8(0x71), reverse8(0x0f), reverse8(0x55),
            reverse8(ADDRESS[2]), reverse8(ADDRESS[1]), reverse8(ADDRESS[0]))
        for (i in expectedHead.indices) if (buf[PREFIX_LEN + i] != expectedHead[i]) return null
        val body = IntArray(16) { buf[PREFIX_LEN + 6 + it] }
        val crc = buf[PREFIX_LEN + 22] or (buf[PREFIX_LEN + 23] shl 8)
        if (crc16(body) != crc) return null

        val header = IntArray(4) { body[it] xor DEFAULT_ENCRYPT_KEY[it] }
        val enc = IntArray(12) { body[4 + it] }
        val padded = intArrayOf(enc[8], enc[9], enc[10], enc[11]) // padding bytes 8..11 hit key[0..3]
        return tryKey(padded, header, enc) ?: knownKey?.let { tryKey(it, header, enc) }
    }

    private fun tryKey(key: IntArray, header: IntArray, enc: IntArray): Decoded? {
        if (key[3] != header[2]) return null
        val inner = IntArray(12) { enc[it] xor key[it and 3] }
        var checksum = 0
        for (i in 0 until 3) checksum += header[i]
        for (v in inner) checksum += v
        if (checksum and 0xff != header[3]) return null
        return Decoded(key, header[1], inner)
    }

    // ---------------------------------------------------------------- primitives

    internal fun reverse8(d: Int): Int {
        var r = 0
        for (i in 0 until 8) r = r or (((d shr i) and 1) shl (7 - i))
        return r
    }

    private fun reverse16(d: Int): Int {
        var r = 0
        for (i in 0 until 16) r = r or (((d shr i) and 1) shl (15 - i))
        return r
    }

    private fun crcStep(crcIn: Int, byte: Int): Int {
        var crc = crcIn xor (byte shl 8)
        repeat(4) {
            var tmp = (crc shl 1) and 0xffff
            if (crc and 0x8000 != 0) tmp = tmp xor 0x1021
            crc = (tmp shl 1) and 0xffff
            if (tmp and 0x8000 != 0) crc = crc xor 0x1021
        }
        return crc
    }

    internal fun crc16(body: IntArray): Int {
        var crc = 0xffff
        for (i in ADDRESS.indices.reversed()) crc = crcStep(crc, ADDRESS[i])
        for (b in body) crc = crcStep(crc, reverse8(b))
        return reverse16(crc).inv() and 0xffff
    }

    private fun whiten(data: IntArray) {
        val v = WHITENING_SEED
        var f0 = 1; var f4 = (v shr 5) and 1; var f8 = (v shr 4) and 1; var fc = (v shr 3) and 1
        var f10 = (v shr 2) and 1; var f14 = (v shr 1) and 1; var f18 = v and 1
        for (i in data.indices) {
            val varC = fc; val var14 = f14; val var18 = f18; val var10 = f10
            val var8 = var14 xor f8
            val var4 = var10 xor f4
            val x = var18 xor varC
            val var0 = x xor f0
            val mask = ((var8 xor var18) shl 7) or (var0 shl 6) or (var4 shl 5) or (var8 shl 4) or
                (x shl 3) or (var10 shl 2) or (var14 shl 1) or var18
            data[i] = (data[i] xor mask) and 0xff
            f8 = var4; fc = var8; f10 = var8 xor varC; f14 = var0 xor var10
            f18 = var4 xor var14; f0 = var8 xor var18; f4 = var0
        }
    }
}
