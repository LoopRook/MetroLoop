package com.metrolist.shared.playback.automix

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** Deterministic signal builders shared by the automix tests. No audio files are committed. */
internal object Signals {
    fun sine(
        sampleRate: Int,
        seconds: Double,
        hz: Double,
        amplitude: Double = 0.5,
    ): FloatArray = FloatArray((seconds * sampleRate).toInt()) { (amplitude * sin(2.0 * PI * hz * it / sampleRate)).toFloat() }

    /** White noise in [-amplitude, amplitude] from a fixed-seed xorshift generator. */
    fun noise(
        sampleRate: Int,
        seconds: Double,
        amplitude: Double = 0.3,
        seed: Long = 0x2545F4914F6CDD1DL,
    ): FloatArray {
        var state = seed
        return FloatArray((seconds * sampleRate).toInt()) {
            state = state xor (state shl 13)
            state = state xor (state ushr 7)
            state = state xor (state shl 17)
            ((state ushr 11).toDouble() / (1L shl 53) * 2.0 - 1.0).toFloat() * amplitude.toFloat()
        }
    }

    fun rms(
        x: FloatArray,
        from: Int = 0,
        to: Int = x.size,
    ): Double {
        var acc = 0.0
        for (i in from until to) acc += x[i].toDouble() * x[i]
        return sqrt(acc / (to - from))
    }

    fun db(ratio: Double): Double = 20.0 * log10(ratio)
}
