/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Global tempo from the autocorrelation of the onset envelope weighted by a
 * log-normal prior around 120 BPM: the approach of Ellis, "Beat Tracking by Dynamic Programming" (JNMR, 2007) as
 * implemented in librosa.beat.tempo (ISC licence; https://librosa.org). The final refinement is a Fourier
 * (comb) search around the autocorrelation peak, because one frame is 23 ms and plain autocorrelation lags
 * would resolve tempo only to about 5 BPM. Written from the published method; no librosa source is copied.
 */

package com.metrolist.shared.playback.automix.analysis

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** [bpm] is the estimate; [periodicity] is the normalised autocorrelation at the beat lag (about 1 for a click track, near 0 for noise). */
internal class TempoEstimate(
    val bpm: Double,
    val periodicity: Double,
)

internal object TempoEstimator {
    const val MIN_BPM = 60.0
    const val MAX_BPM = 200.0
    const val PRIOR_BPM = 120.0

    // Standard deviation of the prior, in octaves.
    private const val PRIOR_OCTAVES = 1.0
    private const val MIN_SECONDS = 6.0

    /** Estimates the dominant tempo of `envelope[0 until count]` (frames at [frameRate] per second), or null if there is none. */
    fun estimate(
        envelope: FloatArray,
        count: Int,
        frameRate: Double = AnalysisParams.FRAME_RATE,
    ): TempoEstimate? {
        if (count < MIN_SECONDS * frameRate) return null
        val x = DoubleArray(count)
        var mean = 0.0
        for (i in 0 until count) mean += envelope[i]
        mean /= count
        var energy = 0.0
        for (i in 0 until count) {
            x[i] = envelope[i] - mean
            energy += x[i] * x[i]
        }
        if (energy < 1e-9 * count) return null

        val maxLag = (frameRate * 60.0 / MIN_BPM * 2.0).toInt() + 3
        val r = autocorrelation(x, energy, maxLag)

        var bestBpm = MIN_BPM
        var bestScore = -1.0
        var bpm = MIN_BPM
        while (bpm <= MAX_BPM) {
            val score = max(0.0, interpolate(r, frameRate * 60.0 / bpm)) * prior(bpm)
            if (score > bestScore) {
                bestScore = score
                bestBpm = bpm
            }
            bpm += 0.25
        }
        if (bestScore <= 0.0) return null

        bestBpm = octaveCheck(r, bestBpm, frameRate)
        val refined = refine(x, bestBpm, frameRate)
        val lag = frameRate * 60.0 / refined
        val periodicity = max(interpolate(r, lag), max(interpolate(r, lag - 0.5), interpolate(r, lag + 0.5)))
        return TempoEstimate(refined, periodicity.coerceIn(0.0, 1.0))
    }

    /** Autocorrelation normalised so that lag 0 is 1, with each lag divided by its number of terms. */
    private fun autocorrelation(
        x: DoubleArray,
        energy: Double,
        maxLag: Int,
    ): DoubleArray {
        val n = x.size
        val r = DoubleArray(maxLag + 2)
        val norm = energy / n
        for (lag in 0..maxLag) {
            var acc = 0.0
            for (t in 0 until n - lag) acc += x[t] * x[t + lag]
            r[lag] = acc / (n - lag) / norm
        }
        return r
    }

    private fun interpolate(
        r: DoubleArray,
        lag: Double,
    ): Double {
        if (lag < 0.0 || lag >= r.size - 1) return 0.0
        val i = floor(lag).toInt()
        val f = lag - i
        return r[i] * (1.0 - f) + r[i + 1] * f
    }

    private fun prior(bpm: Double): Double {
        val octaves = ln(bpm / PRIOR_BPM) / ln(2.0) / PRIOR_OCTAVES
        return exp(-0.5 * octaves * octaves)
    }

    /**
     * Fixes the two octave errors that survive the prior without breaking real slow tempos: a result right at the
     * bottom of the range is doubled when the double tempo is about as periodic, and one right at the top is halved.
     * A track at 87 BPM is left alone: nothing in 60-70 or 180-200 is involved.
     */
    private fun octaveCheck(
        r: DoubleArray,
        bpm: Double,
        frameRate: Double,
    ): Double {
        val here = interpolate(r, frameRate * 60.0 / bpm)
        if (bpm < 70.0 && bpm * 2.0 <= MAX_BPM) {
            val double = interpolate(r, frameRate * 60.0 / (bpm * 2.0))
            if (double >= 0.9 * here) return bpm * 2.0
        }
        if (bpm > 180.0 && bpm / 2.0 >= MIN_BPM) {
            val half = interpolate(r, frameRate * 60.0 / (bpm / 2.0))
            if (half >= 0.9 * here) return bpm / 2.0
        }
        return bpm
    }

    /** Searches +-6% around [bpm] for the tempo whose first two harmonics carry the most envelope energy. */
    private fun refine(
        x: DoubleArray,
        bpm: Double,
        frameRate: Double,
    ): Double {
        var best = bpm
        var bestValue = -1.0
        var candidate = bpm * 0.94
        while (candidate <= bpm * 1.06) {
            val v = combEnergy(x, candidate, frameRate)
            if (v > bestValue) {
                bestValue = v
                best = candidate
            }
            candidate += 0.1
        }
        val center = best
        candidate = center - 0.1
        while (candidate <= center + 0.1) {
            val v = combEnergy(x, candidate, frameRate)
            if (v > bestValue) {
                bestValue = v
                best = candidate
            }
            candidate += 0.01
        }
        return best
    }

    /** Energy of the envelope at the beat frequency of [bpm] plus half the energy at its second harmonic. */
    private fun combEnergy(
        x: DoubleArray,
        bpm: Double,
        frameRate: Double,
    ): Double = harmonicEnergy(x, bpm / 60.0 / frameRate) + 0.5 * harmonicEnergy(x, 2.0 * bpm / 60.0 / frameRate)

    /** |sum x[t] e^(-2 pi i f t)|^2 for [cyclesPerFrame] = f, by rotating a unit phasor instead of calling sin and cos per sample. */
    private fun harmonicEnergy(
        x: DoubleArray,
        cyclesPerFrame: Double,
    ): Double {
        val step = 2.0 * PI * cyclesPerFrame
        val stepRe = cos(step)
        val stepIm = -sin(step)
        var pr = 1.0
        var pi = 0.0
        var sr = 0.0
        var si = 0.0
        for (t in x.indices) {
            sr += x[t] * pr
            si += x[t] * pi
            val nr = pr * stepRe - pi * stepIm
            pi = pr * stepIm + pi * stepRe
            pr = nr
            // Renormalise now and then so rounding drift cannot grow over thousands of steps.
            if (t and 1023 == 1023) {
                val m = 1.0 / sqrt(pr * pr + pi * pi)
                pr *= m
                pi *= m
            }
        }
        return sr * sr + si * si
    }
}
