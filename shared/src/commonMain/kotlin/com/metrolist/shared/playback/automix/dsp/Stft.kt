/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Short-time Fourier transform with a periodic Hann window and centred
 * frames, the convention of librosa.stft (ISC licence; https://librosa.org) and of Allen and Rabiner (1977).
 * Written from the published definition, as a streaming processor; no librosa source is copied.
 */

package com.metrolist.shared.playback.automix.dsp

import kotlin.math.PI
import kotlin.math.cos

/** Receives one power spectrum per STFT frame. [power] is reused between calls: copy what you need to keep. */
fun interface PowerFrameSink {
    fun onFrame(
        frameIndex: Int,
        power: FloatArray,
    )
}

/**
 * Streaming STFT. Frame `t` is centred on sample `t * hop` (the signal is treated as zero before the first and
 * after the last sample), so a frame's time is exactly `t * hop / sampleRate`, and a signal of `L` samples yields
 * `1 + L / hop` frames, as librosa does with `center=True`. Each frame is the power spectrum `|X[k]|^2` of the
 * Hann-windowed block, `frameSize / 2 + 1` bins, unnormalised.
 *
 * Feed samples with [push] in blocks of any size, then call [finish] once. No allocation happens after
 * construction. One instance per signal; not thread safe.
 */
class StftProcessor(
    val frameSize: Int = 2048,
    val hop: Int = 512,
    private val sink: PowerFrameSink,
) {
    private val fft = RealFft(frameSize)
    private val window = hannWindow(frameSize)
    private val buffer = FloatArray(frameSize)
    private val windowed = FloatArray(frameSize)
    private val power = FloatArray(frameSize / 2 + 1)
    private val zeros = FloatArray(hop)
    private var filled = frameSize / 2
    private var totalSamples = 0L
    private var frames = 0

    init {
        require(hop in 1..frameSize) { "hop must be in 1..frameSize" }
    }

    /** Number of bins in each power frame. */
    val bins: Int get() = frameSize / 2 + 1

    /** Frames delivered so far. */
    val frameCount: Int get() = frames

    fun push(
        samples: FloatArray,
        offset: Int,
        length: Int,
    ) {
        var pos = offset
        var remaining = length
        totalSamples += length
        while (remaining > 0) {
            val n = minOf(remaining, frameSize - filled)
            samples.copyInto(buffer, filled, pos, pos + n)
            filled += n
            pos += n
            remaining -= n
            if (filled == frameSize) emitFrame()
        }
    }

    /** Flushes the trailing frames. Call once after the last [push]. */
    fun finish() {
        val expected = 1 + (totalSamples / hop).toInt()
        // Pad with silence, without counting the padding as signal.
        val signal = totalSamples
        while (frames < expected) push(zeros, 0, hop)
        totalSamples = signal
    }

    private fun emitFrame() {
        for (i in 0 until frameSize) windowed[i] = buffer[i] * window[i]
        fft.power(windowed, power)
        sink.onFrame(frames++, power)
        buffer.copyInto(buffer, 0, hop, frameSize)
        filled = frameSize - hop
    }

    companion object {
        /** Periodic Hann window (the DFT-even form used for spectral analysis). */
        fun hannWindow(size: Int): FloatArray = FloatArray(size) { (0.5 - 0.5 * cos(2.0 * PI * it / size)).toFloat() }
    }
}
