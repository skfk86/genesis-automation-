package com.genesis.extensions

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class WavJoinTest {
    private fun wav(samples: ByteArray, rate: Int = 24_000, streamed: Boolean = false): ByteArray {
        val fmt = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).array()
        val b = ByteBuffer.allocate(12 + 8 + 16 + 8 + samples.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(if (streamed) -1 else 36 + samples.size).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).put(fmt)
        b.put("data".toByteArray()).putInt(if (streamed) -1 else samples.size).put(samples)
        return b.array()
    }

    @Test fun joinsSoundInOrder() {
        val a = ByteArray(48_000) { 1 }
        val b = ByteArray(24_000) { 2 }
        val joined = WavJoin.join(listOf(wav(a), wav(b, streamed = true)))
        val w = WavJoin.read(joined)!!
        assertContentEquals(a + b, w.data)
        assertEquals(1.5, WavJoin.seconds(joined), 0.001)
        assertEquals(joined.size - 8, ByteBuffer.wrap(joined, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int)
    }

    @Test fun refusesMixedFormatsAndNonWav() {
        assertFailsWith<IllegalArgumentException> { WavJoin.join(listOf(wav(ByteArray(4)), wav(ByteArray(4), rate = 16_000))) }
        assertNull(WavJoin.read("hello world!".toByteArray()))
    }
}
