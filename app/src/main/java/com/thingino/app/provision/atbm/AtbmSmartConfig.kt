package com.thingino.app.provision.atbm

/**
 * ATBM6461 BLE SmartConfig frame builder.
 *
 * Recovered from the Septekon/AJCloud app (BluetoothCmd) and verified on
 * hardware; see https://github.com/CapnRon/atbm6461-ble.
 *
 * Plaintext mode only (device advertises encryptionType 0 -> flag byte 1).
 *
 *   start    [0, seq, 0, 0x11]
 *   ssid     [1, seq, chk, 1, totalLen, chunkIdx(1..), 14-byte chunk]
 *   password [0, seq, 0, 2] then
 *            [1, seq, chk, 2, totalLen, chunkIdx(0..), 14-byte chunk]
 *   language [1, seq, chk, 4, len, data]
 *   region   [1, seq, chk, 5, len, data]
 *   end      [1, seq, 0, 0xEE]
 *
 * chk = (totalLen + chunkIdx + sum(chunk14)) and 0xFF, chunk14 zero padded.
 * seq increments per packet, starting at 1.
 *
 * Chunk numbering depends on the MCU firmware. Septekon 1.0.9u1 reads the
 * password, language and region chunks numbered from 0 (oneBased = false).
 * Stock 1.0.6u7, as on Wansview A1 / ZRT cameras, reads only the 1-based SSID
 * chunk from that layout and leaves the rest empty ("word[] language[]
 * region[]", then "ble smart cfg err(0xF6)"), so the default numbers every
 * field from 1.
 */
object AtbmSmartConfig {

    private const val CHUNK = 14

    fun buildFrames(
        ssid: String,
        psk: String,
        language: String = "en",
        region: String = "US",
        oneBased: Boolean = true,
    ): List<ByteArray> {
        val ssidIdxBase = 1
        val pwdIdxBase = if (oneBased) 1 else 0
        val extraIdxBase = if (oneBased) 1 else 0
        val frames = ArrayList<ByteArray>()
        var seq = 1

        frames += byteArrayOf(0, seq.toByte(), 0, 0x11)
        seq = inc(seq)

        for (f in fieldPackets(seq, ssid.toByteArray(Charsets.UTF_8), 1, ssidIdxBase)) {
            frames += f
        }
        seq += fieldPacketCount(ssid.toByteArray(Charsets.UTF_8))

        frames += byteArrayOf(0, seq.toByte(), 0, 2)
        seq = inc(seq)

        for (f in fieldPackets(seq, psk.toByteArray(Charsets.UTF_8), 2, pwdIdxBase)) {
            frames += f
        }
        seq += fieldPacketCount(psk.toByteArray(Charsets.UTF_8))

        for (f in fieldPackets(seq, language.toByteArray(Charsets.UTF_8), 4, extraIdxBase)) frames += f
        seq += fieldPacketCount(language.toByteArray(Charsets.UTF_8))

        for (f in fieldPackets(seq, region.toByteArray(Charsets.UTF_8), 5, extraIdxBase)) frames += f
        seq += fieldPacketCount(region.toByteArray(Charsets.UTF_8))

        frames += byteArrayOf(1, seq.toByte(), 0, 0xEE.toByte())
        return frames
    }

    private fun inc(seq: Int) = (seq + 1) and 0xFF

    private fun fieldPacketCount(payload: ByteArray) = (payload.size + CHUNK - 1) / CHUNK

    private fun fieldPackets(seq0: Int, payload: ByteArray, type: Int, idxBase: Int): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        val total = payload.size
        var seq = seq0
        for (i in 0 until fieldPacketCount(payload)) {
            val from = i * CHUNK
            val to = minOf(from + CHUNK, total)
            val chunk = payload.copyOfRange(from, to)
            val chunk14 = ByteArray(CHUNK)
            System.arraycopy(chunk, 0, chunk14, 0, chunk.size)
            val idx = i + idxBase
            val frame = byteArrayOf(
                1,
                seq.toByte(),
                checksum(total, idx, chunk14),
                type.toByte(),
                total.toByte(),
                idx.toByte(),
            ) + chunk
            out += frame
            seq = inc(seq)
        }
        return out
    }

    private fun checksum(total: Int, idx: Int, chunk14: ByteArray): Byte {
        var sum = total + idx
        for (b in chunk14) sum += b.toInt() and 0xFF
        return (sum and 0xFF).toByte()
    }
}
