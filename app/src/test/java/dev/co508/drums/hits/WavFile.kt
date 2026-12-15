package dev.co508.drums.hits

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A mono WAV file read for tests: samples as floats in ±1. */
class WavFile(
    val sampleRate: Int,
    val samples: FloatArray,
) {
    companion object {
        /** Reads 16-bit PCM or 32-bit float WAV; takes the first channel of multichannel files. */
        fun read(file: File): WavFile {
            val bytes = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            require(ascii(bytes, 0) == "RIFF" && ascii(bytes, 8) == "WAVE") { "$file is not a WAV file" }
            var offset = 12
            var format = 0
            var channels = 0
            var rate = 0
            var bits = 0
            while (offset + 8 <= bytes.limit()) {
                val id = ascii(bytes, offset)
                val size = bytes.getInt(offset + 4)
                val body = offset + 8
                when (id) {
                    "fmt " -> {
                        format = bytes.getShort(body).toInt()
                        channels = bytes.getShort(body + 2).toInt()
                        rate = bytes.getInt(body + 4)
                        bits = bytes.getShort(body + 14).toInt()
                    }
                    "data" -> {
                        val frameBytes = channels * bits / 8
                        val frames = size / frameBytes
                        val samples =
                            FloatArray(frames) { i ->
                                val at = body + i * frameBytes
                                when {
                                    format == 1 && bits == 16 -> bytes.getShort(at) / 32_768f
                                    format == 3 && bits == 32 -> bytes.getFloat(at)
                                    else -> error("unsupported WAV format $format/$bits bits")
                                }
                            }
                        return WavFile(rate, samples)
                    }
                }
                offset = body + size + (size and 1)
            }
            error("$file has no data chunk")
        }

        private fun ascii(
            bytes: ByteBuffer,
            at: Int,
        ) = String(ByteArray(4) { bytes.get(at + it) }, Charsets.US_ASCII)
    }
}

/**
 * Doubles the sample rate with a linear-phase windowed-sinc interpolator
 * (Blackman window, 32 taps a side; flat to about 10 kHz at 24 kHz in, then
 * down by 80 dB by 12 kHz). The pad fixtures are stored at 24 kHz to keep the
 * repository light and played to the detector at the device's 48 kHz.
 */
fun upsample2x(samples: FloatArray): FloatArray {
    val half = 32
    val kernel =
        DoubleArray(2 * half) { k ->
            // Taps for the in-between output sample, at offsets k − half + 0.5 input samples.
            val x = k - half + 0.5
            val sinc = kotlin.math.sin(Math.PI * x) / (Math.PI * x)
            val n = (k + 0.5) / (2 * half)
            val window = 0.42 - 0.5 * kotlin.math.cos(2 * Math.PI * n) + 0.08 * kotlin.math.cos(4 * Math.PI * n)
            sinc * window
        }
    val norm = kernel.sum()
    val out = FloatArray(samples.size * 2)
    for (i in samples.indices) {
        out[2 * i] = samples[i]
        var acc = 0.0
        for (k in kernel.indices) {
            val j = i + k - half + 1
            if (j in samples.indices) acc += kernel[k] * samples[j]
        }
        out[2 * i + 1] = (acc / norm).toFloat()
    }
    return out
}
