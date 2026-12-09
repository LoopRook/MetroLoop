/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Triangular mel filterbank on the Slaney mel scale (linear below 1 kHz,
 * logarithmic above) with area normalisation, as described by Slaney, "Auditory Toolbox", Apple Technical
 * Report #45 (1998) and implemented in librosa.filters.mel (ISC licence; https://librosa.org). Re-derived from
 * that definition and stored sparsely; no librosa source is copied.
 */

package com.metrolist.shared.playback.automix.dsp

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Mel filterbank for the power spectrum of an FFT of [fftSize] points at [sampleRate]. Each band is a triangle
 * on the mel scale; with [slaneyNorm] its area is 1, so a flat spectrum gives a flat mel spectrum.
 * Weights are stored sparsely, so [apply] touches each FFT bin about twice.
 */
class MelBank(
    val sampleRate: Int,
    val fftSize: Int,
    val bands: Int = 64,
    val fMin: Double = 0.0,
    val fMax: Double = sampleRate / 2.0,
    slaneyNorm: Boolean = true,
) {
    private val firstBin = IntArray(bands)
    private val offset = IntArray(bands + 1)
    private val weights: FloatArray

    /** Centre frequency of each band in Hz. */
    val centerHz: DoubleArray

    init {
        require(bands > 0 && fftSize > 0) { "bands and fftSize must be positive" }
        val edges = DoubleArray(bands + 2) { melToHz(hzToMel(fMin) + (hzToMel(fMax) - hzToMel(fMin)) * it / (bands + 1)) }
        centerHz = DoubleArray(bands) { edges[it + 1] }
        val binHz = sampleRate.toDouble() / fftSize
        val bins = fftSize / 2 + 1
        val flat = ArrayList<Float>()
        for (b in 0 until bands) {
            val lower = edges[b]
            val center = edges[b + 1]
            val upper = edges[b + 2]
            val scale = if (slaneyNorm) 2.0 / (upper - lower) else 1.0
            var first = -1
            var last = -1
            for (k in 0 until bins) {
                val f = k * binHz
                val w = min((f - lower) / (center - lower), (upper - f) / (upper - center))
                if (w > 0.0) {
                    if (first < 0) first = k
                    last = k
                }
            }
            offset[b] = flat.size
            if (first >= 0) {
                firstBin[b] = first
                for (k in first..last) {
                    val f = k * binHz
                    flat += (max(0.0, min((f - lower) / (center - lower), (upper - f) / (upper - center))) * scale).toFloat()
                }
            } else {
                firstBin[b] = 0
            }
        }
        offset[bands] = flat.size
        weights = flat.toFloatArray()
    }

    /** Maps `power[0 .. fftSize / 2]` to `out[0 until bands]`. */
    fun apply(
        power: FloatArray,
        out: FloatArray,
    ) {
        for (b in 0 until bands) {
            var acc = 0f
            var k = firstBin[b]
            for (i in offset[b] until offset[b + 1]) acc += weights[i] * power[k++]
            out[b] = acc
        }
    }

    companion object {
        private const val F_SP = 200.0 / 3.0
        private const val MIN_LOG_HZ = 1000.0
        private const val MIN_LOG_MEL = MIN_LOG_HZ / F_SP
        private val LOG_STEP = ln(6.4) / 27.0

        fun hzToMel(hz: Double): Double = if (hz >= MIN_LOG_HZ) MIN_LOG_MEL + ln(hz / MIN_LOG_HZ) / LOG_STEP else hz / F_SP

        fun melToHz(mel: Double): Double = if (mel >= MIN_LOG_MEL) MIN_LOG_HZ * exp(LOG_STEP * (mel - MIN_LOG_MEL)) else mel * F_SP
    }
}
