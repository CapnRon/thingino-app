package com.thingino.app.provision.atbm

import org.junit.Assert.assertEquals
import org.junit.Test

class AtbmSmartConfigTest {

    private fun hex(b: ByteArray) = b.joinToString(" ") { "%02x".format(it) }

    /** Frames captured from a working provision on an ATBM6461 (1.0.9u1). */
    @Test
    fun matchesHardwareCapture() {
        val golden = listOf(
            "00 01 00 11",
            "01 02 cf 01 09 01 6e 69 67 68 74 68 61 77 6b",
            "00 03 00 02",
            "01 04 b5 02 0a 00 38 67 72 6a 6a 77 39 37 74 6b",
            "01 05 d5 04 02 00 65 6e",
            "01 06 aa 05 02 00 55 53",
            "01 07 00 ee",
        )
        val frames = AtbmSmartConfig.buildFrames("nighthawk", "8grjjw97tk")
        assertEquals(golden.size, frames.size)
        frames.forEachIndexed { i, f ->
            assertEquals("frame ${i + 1}", golden[i], hex(f))
        }
    }

    @Test
    fun chunksLongFields() {
        val frames = AtbmSmartConfig.buildFrames("abcdefghijklmnopqrst", "abcdefghijklmnopqrst")
        val ssid = frames.filter { it.size > 4 && it[3] == 1.toByte() }
        val pwd = frames.filter { it.size > 4 && it[3] == 2.toByte() }
        assertEquals(listOf(1, 2), ssid.map { it[5].toInt() })
        assertEquals(listOf(0, 1), pwd.map { it[5].toInt() })
    }
}
