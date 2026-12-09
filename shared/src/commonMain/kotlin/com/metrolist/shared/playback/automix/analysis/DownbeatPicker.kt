/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Bar-phase selection from beat-synchronous features, in the spirit of
 * Goto and Muraoka's "Real-time beat tracking for drumless audio signals" (1999) and Davies and Plumbley's
 * "A spectral difference approach to downbeat extraction" (2006): bars start where the bass onset is strongest
 * (and, with weight one half, where the harmony changes). Written from those ideas; no third-party source is copied.
 * Assumes four beats to the bar, as the planner does.
 */

package com.metrolist.shared.playback.automix.analysis

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal class DownbeatResult(
    /** Index 0..3 of the beat that opens a bar. */
    val phase: Int,
    /** 0..1: the lead of the best phase over the runner-up, relative to the best. */
    val confidence: Float,
)

internal object DownbeatPicker {
    private const val BEATS_PER_BAR = 4
    private const val FULL_WEIGHT = 0.75
    private const val CHROMA_WEIGHT = 0.15

    // How far above its average one beat's cue may count, and the percentile at which each cue is capped first. The harmony
    // change at a beat is spiky in percussive music, and one odd beat can move the average of a phase: a cue is capped at
    // its 90th percentile (a real accent on one beat in four lies above it and is not touched) before it is compared.
    private const val MAX_RELATIVE = 4.0
    private const val MAX_RELATIVE_CHROMA = 1.0
    private const val CAP_QUANTILE = 0.9

    // Frames before and after a beat over which its onset is added up. An onset is smeared over about two frames each way
    // (a frame is 93 ms), so a narrower window cuts off part of the rise for some positions of the beat inside a frame;
    // at a tempo whose beat is not a whole number of frames the four beats of a bar fall at different positions, which
    // would look like an accent on one of them. Ten frames are still less than the distance to an offbeat hat.
    private const val FRAMES_BEFORE = 4
    private const val FRAMES_AFTER = 5

    /**
     * Picks the bar phase from three beat-synchronous cues, each taken relative to its own average over all beats (so a
     * cue that is the same on every beat, like a kick on each beat of four-on-the-floor, adds nothing and cannot dilute
     * the others): [lowFlux], the per-frame increase of the sub-150 Hz amplitude; [fullFlux], the full-band onset
     * envelope, which a crash or a new chord on the first beat of a bar raises; and [chromaNovelty], one value per beat,
     * how much the harmony changes at that beat. Needs at least two bars of beats. The confidence is the lead of the best
     * phase over the runner-up, relative to the best: about 0 when no beat stands out, as in 3/4 time or with a kick on
     * every beat and nothing else.
     *
     * With [ordinals] (the place of each beat on the beat grid, see [BeatTracker.ordinals]) the phase is the ordinal
     * modulo four, so a beat the tracker missed does not move the phase of the beats after it. The returned phase is then
     * an ordinal phase; without them it is an index into [beatTimesSec].
     */
    fun pick(
        beatTimesSec: DoubleArray,
        lowFlux: FloatArray,
        frameCount: Int,
        frameRate: Double,
        chromaNovelty: FloatArray? = null,
        fullFlux: FloatArray? = null,
        ordinals: IntArray? = null,
    ): DownbeatResult {
        val n = beatTimesSec.size
        if (n < 2 * BEATS_PER_BAR) return DownbeatResult(0, 0f)
        val low = atBeats(beatTimesSec, lowFlux, frameCount, frameRate)
        val lowMean = low.average()
        if (lowMean <= 1e-12 && (fullFlux == null || atBeats(beatTimesSec, fullFlux, frameCount, frameRate).average() <= 1e-12)) {
            return DownbeatResult(0, 0f)
        }
        val strength = DoubleArray(n) { 1.0 }
        addRelative(strength, low, 1.0, MAX_RELATIVE)
        if (fullFlux != null) addRelative(strength, atBeats(beatTimesSec, fullFlux, frameCount, frameRate), FULL_WEIGHT, MAX_RELATIVE)
        if (chromaNovelty != null && chromaNovelty.size == n) {
            addRelative(strength, DoubleArray(n) { chromaNovelty[it].toDouble() }, CHROMA_WEIGHT, MAX_RELATIVE_CHROMA)
        }
        for (k in 0 until n) strength[k] = strength[k].coerceAtLeast(0.0)

        val score = DoubleArray(BEATS_PER_BAR)
        val counts = IntArray(BEATS_PER_BAR)
        for (k in 0 until n) {
            val phase = (if (ordinals != null && ordinals.size == n) ordinals[k] else k) % BEATS_PER_BAR
            score[phase] += strength[k]
            counts[phase]++
        }
        for (p in 0 until BEATS_PER_BAR) if (counts[p] > 0) score[p] /= counts[p]
        var best = 0
        for (p in 1 until BEATS_PER_BAR) if (score[p] > score[best]) best = p
        var second = Double.NEGATIVE_INFINITY
        for (p in 0 until BEATS_PER_BAR) if (p != best && score[p] > second) second = score[p]
        val confidence = if (score[best] <= 0.0) 0.0 else ((score[best] - second) / score[best]).coerceIn(0.0, 1.0)
        return DownbeatResult(best, confidence.toFloat())
    }

    /** Adds `weight * (x / mean(x) - 1)` to [strength], the second factor kept within -1 and [maxRelative]. */
    private fun addRelative(
        strength: DoubleArray,
        x: DoubleArray,
        weight: Double,
        maxRelative: Double,
    ) {
        val sorted = x.copyOf().also { it.sort() }
        val cap = sorted[((x.size - 1) * CAP_QUANTILE).toInt()]
        val capped = DoubleArray(x.size) { minOf(x[it], cap) }
        val mean = capped.average()
        if (mean <= 1e-12) return
        for (k in x.indices) strength[k] += weight * (capped[k] / mean - 1.0).coerceIn(-1.0, maxRelative)
    }

    /** The sum of [signal] (a rise per frame) over the few frames around each beat. */
    private fun atBeats(
        beatTimesSec: DoubleArray,
        signal: FloatArray,
        frameCount: Int,
        frameRate: Double,
    ): DoubleArray =
        DoubleArray(beatTimesSec.size) { k ->
            val f = (beatTimesSec[k] * frameRate).roundToInt()
            var sum = 0.0
            for (i in max(0, f - FRAMES_BEFORE)..min(frameCount - 1, f + FRAMES_AFTER)) sum += signal[i]
            sum
        }
}
