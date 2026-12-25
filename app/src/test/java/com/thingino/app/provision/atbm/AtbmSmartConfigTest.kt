package com.thingino.app.provision.atbm

import org.junit.Assert.assertEquals
import org.junit.Test

class AtbmSmartConfigTest {

    private fun hex(b: ByteArray) = b.joinToString(" ") { "%02x".format(it) }

    private fun check(golden: List<String>, frames: List<ByteArray>) {
        assertEquals(golden.size, frames.size)
        frames.forEachIndexed { i, f -> assertEquals("frame ${i + 1}", golden[i], hex(f)) }
    }

    /**
     * Septekon MCU 1.0.9u1 layout (0-based password/language/region chunks),
     * the layout verified on hardware. Made-up credentials: the language and
     * region frames are byte-identical to that hardware capture.
     */
    @Test
    fun zeroBasedLayout() = check(
        listOf(
            "00 01 00 11",
            "01 02 0f 01 07 01 74 65 73 74 6e 65 74",
            "00 03 00 02",
            "01 04 e4 02 0a 00 74 65 73 74 70 61 73 73 31 32",
            "01 05 d5 04 02 00 65 6e",
            "01 06 aa 05 02 00 55 53",
            "01 07 00 ee",
        ),
        AtbmSmartConfig.buildFrames("testnet", "testpass12", oneBased = false),
    )

    /**
     * Stock MCU 1.0.6u7 layout, the default: password chunks numbered from 1,
     * language and region without a chunk-index byte.
     */
    @Test
    fun oneBasedLayout() = check(
        listOf(
            "00 01 00 11",
            "01 02 0f 01 07 01 74 65 73 74 6e 65 74",
            "00 03 00 02",
            "01 04 e5 02 0a 01 74 65 73 74 70 61 73 73 31 32",
            "01 05 d5 04 02 65 6e",
            "01 06 aa 05 02 55 53",
            "01 07 00 ee",
        ),
        AtbmSmartConfig.buildFrames("testnet", "testpass12"),
    )

    @Test
    fun chunksLongFields() {
        for (oneBased in listOf(false, true)) {
            val frames = AtbmSmartConfig.buildFrames(
                "abcdefghijklmnopqrst", "abcdefghijklmnopqrst", oneBased = oneBased)
            val ssid = frames.filter { it.size > 4 && it[3] == 1.toByte() }
            val pwd = frames.filter { it.size > 4 && it[3] == 2.toByte() }
            assertEquals(listOf(1, 2), ssid.map { it[5].toInt() })
            assertEquals(if (oneBased) listOf(1, 2) else listOf(0, 1), pwd.map { it[5].toInt() })
        }
    }
}
