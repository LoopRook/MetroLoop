/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Onset strength as the mean over mel bands of the half-wave rectified
 * first difference of the log-power mel spectrogram: spectral flux after Masri (1996) and Bello et al. (2005),
 * in the form of librosa.onset.onset_strength (ISC licence; https://librosa.org). The low-band flux used for
 * downbeats is a plain amplitude difference below 150 Hz. Written from those definitions; no librosa source
 * is copied.
 */

package com.metrolist.shared.playback.automix.analysis

import com.metrolist.shared.playback.automix.dsp.MelBank
import com.metrolist.shared.playback.automix.dsp.PowerFrameSink
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Per-frame onset features computed while the STFT streams by. Feed it every power frame; afterwards read
 * [flux] (the beat-tracking envelope), [lowFlux] (increase of the sub-150 Hz amplitude, a kick and bass
 * detector) and [lowMeanSquare] (mean-square level of the sub-150 Hz band, for the low energy curve).
 */
internal class OnsetEnvelope(
    expectedFrames: Int,
    sampleRate: Int,
    private val fftSize: Int = AnalysisParams.FRAME_SIZE,
    private val bands: Int = AnalysisParams.MEL_BANDS,
) : PowerFrameSink {
    // The mel bank stops at 80% of the Nyquist frequency: the half-band rate reducers fold 100-120% of the output Nyquist
    // into the band just below it, so only the part under 80% is free of aliasing.
    private val mel = MelBank(sampleRate, fftSize, bands, fMax = AnalysisParams.ONSET_BAND_FRACTION * sampleRate / 2.0)
    private val melPower = FloatArray(bands)
    private val previousDb = FloatArray(bands)
    private val lowBins = (AnalysisParams.LOW_BAND_HZ / (sampleRate.toDouble() / fftSize)).toInt()

    // Sum of squared Hann weights, for turning a band's spectral power into a mean-square amplitude.
    private val windowEnergy = 0.375f * fftSize
    private var previousLow = 0f

    private val fluxValues = GrowableFloats(expectedFrames)
    private val lowFluxValues = GrowableFloats(expectedFrames)
    private val lowSquareValues = GrowableFloats(expectedFrames)
    private val levelValues = GrowableFloats(expectedFrames)

    val frameCount: Int get() = fluxValues.size
    val flux: FloatArray get() = fluxValues.data
    val lowFlux: FloatArray get() = lowFluxValues.data
    val lowMeanSquare: FloatArray get() = lowSquareValues.data

    /** Full-band mean-square level of each frame, for weighting by loudness. */
    val frameMeanSquare: FloatArray get() = levelValues.data

    override fun onFrame(
        frameIndex: Int,
        power: FloatArray,
    ) {
        mel.apply(power, melPower)
        var sum = 0f
        for (b in 0 until bands) {
            val db = DB_PER_NEPER * ln(max(melPower[b], FLOOR))
            val rise = db - previousDb[b]
            if (frameIndex > 0 && rise > 0f) sum += rise
            previousDb[b] = db
        }
        fluxValues.add(sum / bands)

        var low = power[0]
        for (k in 1..lowBins) low += 2f * power[k]
        val meanSquare = low / (fftSize * windowEnergy)
        val amplitude = sqrt(meanSquare)
        lowFluxValues.add(if (frameIndex > 0) max(0f, amplitude - previousLow) else 0f)
        lowSquareValues.add(meanSquare)
        previousLow = amplitude

        var total = power[0] + power[power.size - 1]
        for (k in 1 until power.size - 1) total += 2f * power[k]
        levelValues.add(total / (fftSize * windowEnergy))
    }

    private companion object {
        // 10 * log10(x) = 10 / ln(10) * ln(x)
        const val DB_PER_NEPER = 4.3429448f

        // About -60 dB re a full-scale frame energy: bands below this count as silent, so a click out of
        // digital silence does not produce an unbounded rise.
        const val FLOOR = 1e-6f
    }
}

/**
 * Sub-frame attack envelope: signal energy in blocks of 64 samples (2.9 ms at 22,050 Hz). The STFT frames
 * are 23 ms apart and 93 ms long, which smears an onset; this envelope lets the beat tracker put each beat
 * on the real attack.
 */
internal class AttackEnvelope(
    expectedSamples: Int,
    val blockSize: Int = AnalysisParams.ATTACK_BLOCK,
) {
    private val energies = GrowableFloats(expectedSamples / blockSize + 16)
    private var accumulator = 0f
    private var inBlock = 0

    val blockCount: Int get() = energies.size
    val energy: FloatArray get() = energies.data

    fun push(
        samples: FloatArray,
        offset: Int,
        length: Int,
    ) {
        var acc = accumulator
        var n = inBlock
        for (i in offset until offset + length) {
            val v = samples[i]
            acc += v * v
            if (++n == blockSize) {
                energies.add(acc)
                acc = 0f
                n = 0
            }
        }
        accumulator = acc
        inBlock = n
    }
}
