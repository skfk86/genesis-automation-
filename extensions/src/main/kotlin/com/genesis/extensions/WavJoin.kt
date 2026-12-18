package com.genesis.extensions

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Joins WAV files of the same format into one, so a voice message read in several parts (the voice
 * service takes 200 characters at a time) is sent as a single recording.
 */
object WavJoin {
    class Wav(val fmt: ByteArray, val data: ByteArray)

    /** Reads the "fmt " and "data" chunks; null when [bytes] is not a WAV file. */
    fun read(bytes: ByteArray): Wav? {
        if (bytes.size < 12 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" || String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var fmt: ByteArray? = null
        var data: ByteArray? = null
        var i = 12
        while (i + 8 <= bytes.size) {
            val id = String(bytes, i, 4, Charsets.US_ASCII)
            var size = ByteBuffer.wrap(bytes, i + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
            val start = i + 8
            // Streamed WAVs may leave the data size as 0 or 0xFFFFFFFF: it then runs to the end.
            if (id == "data" && (size == 0L || start + size > bytes.size)) size = (bytes.size - start).toLong()
            val end = (start + size).toInt().coerceAtMost(bytes.size)
            when (id) {
                "fmt " -> fmt = bytes.copyOfRange(start, end)
                "data" -> data = bytes.copyOfRange(start, end)
            }
            i = end + (end and 1)
        }
        return if (fmt != null && data != null) Wav(fmt, data) else null
    }

    /** One WAV with every part's sound in order. Parts in another format than the first are refused. */
    fun join(parts: List<ByteArray>): ByteArray {
        val wavs = parts.map { read(it) ?: throw IllegalArgumentException("not a WAV file") }
        require(wavs.isNotEmpty()) { "nothing to join" }
        val fmt = wavs[0].fmt
        require(wavs.all { it.fmt.contentEquals(fmt) }) { "the parts have different formats" }
        val dataSize = wavs.sumOf { it.data.size }
        val out = ByteBuffer.allocate(12 + 8 + fmt.size + 8 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(4 + 8 + fmt.size + 8 + dataSize).put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("fmt ".toByteArray(Charsets.US_ASCII)).putInt(fmt.size).put(fmt)
        out.put("data".toByteArray(Charsets.US_ASCII)).putInt(dataSize)
        wavs.forEach { out.put(it.data) }
        return out.array()
    }

    /** Seconds of sound, from the byte rate in the format chunk. */
    fun seconds(wav: ByteArray): Double {
        val w = read(wav) ?: return 0.0
        val byteRate = ByteBuffer.wrap(w.fmt, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
        return if (byteRate > 0) w.data.size.toDouble() / byteRate else 0.0
    }
}
