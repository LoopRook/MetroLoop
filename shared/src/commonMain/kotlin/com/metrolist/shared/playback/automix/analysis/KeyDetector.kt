/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Key by correlating the mean chroma vector with the 24 Krumhansl-Kessler
 * key profiles: Krumhansl, "Cognitive Foundations of Musical Pitch" (1990) gives the profile values (published
 * experimental data), and Krumhansl and Schmuckler's key-finding algorithm is the method (also the basis of
 * Mixxx's and qm-dsp's key detectors, GPL-2.0-or-later; neither is copied). The chroma extraction is a plain
 * semitone-band mapping, written from the definition.
 */

package com.metrolist.shared.playback.automix.analysis

import com.metrolist.shared.playback.automix.MusicalKey
import com.metrolist.shared.playback.automix.dsp.PowerFrameSink
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Per-frame chroma: the magnitude of each of the twelve pitch classes, summed over five whole octaves, C2 (65.4 Hz) to
 * B6 (1,976 Hz). Whole octaves give every pitch class the same number of semitone bands, so white noise comes out flat.
 * (The plan names 55-1760 Hz; that range is not a whole number of octaves from C and would favour A.) A semitone band
 * takes the mean magnitude of the FFT bins inside it, or the interpolated magnitude at its centre where it is narrower
 * than a bin. Frames are kept for beat-synchronous novelty.
 */
internal class ChromaExtractor(
    expectedFrames: Int,
    sampleRate: Int = AnalysisParams.SAMPLE_RATE,
    private val fftSize: Int = AnalysisParams.FRAME_SIZE,
) : PowerFrameSink {
    private val bandCount = OCTAVES * 12
    private val firstBin = IntArray(bandCount)
    private val lastBin = IntArray(bandCount)
    private val centreBin = DoubleArray(bandCount)
    private val chromaOf = IntArray(bandCount)
    private val magnitude = FloatArray(fftSize / 2 + 1)
    private val frames = GrowableFloats(expectedFrames * 12)
    private val total = DoubleArray(12)

    val frameCount: Int get() = frames.size / 12

    /** Chroma of frame [frame], bin [pitchClass]. */
    fun value(
        frame: Int,
        pitchClass: Int,
    ): Float = frames[frame * 12 + pitchClass]

    /** Sum of the chroma of all frames, per pitch class. */
    fun total(): DoubleArray = total.copyOf()

    init {
        val binHz = sampleRate.toDouble() / fftSize
        for (band in 0 until bandCount) {
            // MIDI note 36 = C2.
            val note = FIRST_NOTE + band
            val centre = 440.0 * 2.0.pow((note - 69) / 12.0)
            val low = centre * 2.0.pow(-1.0 / 24.0)
            val high = centre * 2.0.pow(1.0 / 24.0)
            val a = ceil(low / binHz).toInt()
            val b = floor(high / binHz).toInt()
            firstBin[band] = a
            lastBin[band] = b
            centreBin[band] = centre / binHz
            chromaOf[band] = note % 12
        }
    }

    override fun onFrame(
        frameIndex: Int,
        power: FloatArray,
    ) {
        for (k in power.indices) magnitude[k] = sqrt(power[k])
        val base = frames.size
        for (c in 0 until 12) frames.add(0f)
        for (band in 0 until bandCount) {
            val a = firstBin[band]
            val b = lastBin[band]
            val value =
                if (b >= a) {
                    var acc = 0f
                    for (k in a..b) acc += magnitude[k]
                    acc / (b - a + 1)
                } else {
                    val position = centreBin[band]
                    val i = position.toInt()
                    val f = (position - i).toFloat()
                    magnitude[i] * (1f - f) + magnitude[min(i + 1, magnitude.size - 1)] * f
                }
            frames.data[base + chromaOf[band]] += value
        }
        for (c in 0 until 12) total[c] += frames[base + c]
    }

    /**
     * How much the harmony changes at each beat, for the downbeat picker: one minus the cosine similarity between the
     * mean chroma of the beat before it and of the beat after it, scaled by the chroma magnitude. 0 for silence.
     */
    fun noveltyAtBeats(
        beatTimesSec: DoubleArray,
        frameRate: Double = AnalysisParams.FRAME_RATE,
    ): FloatArray {
        val n = beatTimesSec.size
        val out = FloatArray(n)
        val before = FloatArray(12)
        val after = FloatArray(12)
        for (k in 0 until n) {
            val f = (beatTimesSec[k] * frameRate).roundToInt()
            val spanBefore = if (k > 0) max(1, ((beatTimesSec[k] - beatTimesSec[k - 1]) * frameRate).roundToInt()) else 0
            val spanAfter = if (k + 1 < n) max(1, ((beatTimesSec[k + 1] - beatTimesSec[k]) * frameRate).roundToInt()) else 0
            if (spanBefore == 0 || spanAfter == 0) continue
            mean(f - spanBefore, f - 2, before)
            mean(f + 1, f + spanAfter - 2, after)
            var dot = 0f
            var nb = 0f
            var na = 0f
            for (c in 0 until 12) {
                dot += before[c] * after[c]
                nb += before[c] * before[c]
                na += after[c] * after[c]
            }
            if (nb > 1e-12f && na > 1e-12f) out[k] = (1f - dot / sqrt(nb * na)).coerceAtLeast(0f)
        }
        return out
    }

    private fun mean(
        from: Int,
        to: Int,
        out: FloatArray,
    ) {
        out.fill(0f)
        val a = max(0, from)
        val b = min(frameCount - 1, to)
        if (b < a) return
        for (f in a..b) for (c in 0 until 12) out[c] += frames[f * 12 + c]
        val scale = 1f / (b - a + 1)
        for (c in 0 until 12) out[c] *= scale
    }

    private companion object {
        const val OCTAVES = 5
        const val FIRST_NOTE = 36
    }
}

internal class KeyResult(
    val key: MusicalKey,
    val confidence: Float,
)

internal object KeyDetector {
    // Krumhansl & Kessler (1982) probe-tone ratings, tonic first.
    private val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    // Coefficient of variation of the chroma below which there is no tonal centre to find (white noise gives about 0.05).
    private const val FLAT = 0.10
    private const val CLEAR = 0.40

    /**
     * Best key for the summed chroma, or null for silence. Confidence is `(best - second) / best` over the 24 profile
     * correlations (the plan's definition), scaled down towards 0 when the chroma itself is nearly flat, because the
     * correlation of a flat vector with a profile is meaningless however it comes out.
     */
    fun detect(chroma: DoubleArray): KeyResult? {
        var mean = 0.0
        for (v in chroma) mean += v
        mean /= 12.0
        if (mean <= 1e-9) return null
        var variance = 0.0
        for (v in chroma) variance += (v - mean) * (v - mean)
        val spread = sqrt(variance / 12.0) / mean

        var best = -2.0
        var second = -2.0
        var bestKey = MusicalKey(0, false)
        for (minor in booleanArrayOf(false, true)) {
            val profile = if (minor) MINOR else MAJOR
            for (tonic in 0 until 12) {
                val r = correlation(chroma, profile, tonic)
                if (r > best) {
                    second = best
                    best = r
                    bestKey = MusicalKey(tonic, minor)
                } else if (r > second) {
                    second = r
                }
            }
        }
        val margin = if (best <= 0.0) 0.0 else (best - second) / best
        val clarity = ((spread - FLAT) / (CLEAR - FLAT)).coerceIn(0.0, 1.0)
        return KeyResult(bestKey, (margin * clarity).coerceIn(0.0, 1.0).toFloat())
    }

    /** Pearson correlation of [chroma] with [profile] rotated so that its tonic sits on pitch class [tonic]. */
    private fun correlation(
        chroma: DoubleArray,
        profile: DoubleArray,
        tonic: Int,
    ): Double {
        var cm = 0.0
        var pm = 0.0
        for (i in 0 until 12) {
            cm += chroma[i]
            pm += profile[i]
        }
        cm /= 12.0
        pm /= 12.0
        var dot = 0.0
        var cc = 0.0
        var pp = 0.0
        for (i in 0 until 12) {
            val c = chroma[(tonic + i) % 12] - cm
            val p = profile[i] - pm
            dot += c * p
            cc += c * c
            pp += p * p
        }
        return if (cc <= 0.0 || pp <= 0.0) 0.0 else dot / sqrt(cc * pp)
    }
}
