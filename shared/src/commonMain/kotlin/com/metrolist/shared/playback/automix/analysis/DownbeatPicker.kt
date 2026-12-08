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
    private const val CHROMA_WEIGHT = 0.5

    // Frames before and after a beat in which its bass onset is looked for.
    private const val FRAMES_BEFORE = 3
    private const val FRAMES_AFTER = 1

    /**
     * Picks the bar phase. [lowFlux] is the per-frame increase of the sub-150 Hz amplitude; [chromaNovelty], when
     * given, is one value per beat: how much the harmony changes at that beat. Needs at least two bars of beats.
     */
    fun pick(
        beatTimesSec: DoubleArray,
        lowFlux: FloatArray,
        frameCount: Int,
        frameRate: Double = AnalysisParams.FRAME_RATE,
        chromaNovelty: FloatArray? = null,
    ): DownbeatResult {
        val n = beatTimesSec.size
        if (n < 2 * BEATS_PER_BAR) return DownbeatResult(0, 0f)
        val strength = DoubleArray(n)
        var mean = 0.0
        for (k in 0 until n) {
            val f = (beatTimesSec[k] * frameRate).roundToInt()
            var m = 0f
            for (i in max(0, f - FRAMES_BEFORE)..min(frameCount - 1, f + FRAMES_AFTER)) m = max(m, lowFlux[i])
            strength[k] = m.toDouble()
            mean += m
        }
        mean /= n
        if (mean <= 1e-12) return DownbeatResult(0, 0f)
        for (k in 0 until n) strength[k] /= mean
        if (chromaNovelty != null && chromaNovelty.size == n) {
            var cm = 0.0
            for (v in chromaNovelty) cm += v
            cm /= n
            if (cm > 1e-12) for (k in 0 until n) strength[k] += CHROMA_WEIGHT * chromaNovelty[k] / cm
        }

        val score = DoubleArray(BEATS_PER_BAR)
        val counts = IntArray(BEATS_PER_BAR)
        for (k in 0 until n) {
            score[k % BEATS_PER_BAR] += strength[k]
            counts[k % BEATS_PER_BAR]++
        }
        for (p in 0 until BEATS_PER_BAR) score[p] /= counts[p]
        var best = 0
        for (p in 1 until BEATS_PER_BAR) if (score[p] > score[best]) best = p
        var second = Double.NEGATIVE_INFINITY
        for (p in 0 until BEATS_PER_BAR) if (p != best && score[p] > second) second = score[p]
        val confidence = if (score[best] <= 0.0) 0.0 else ((score[best] - second) / score[best]).coerceIn(0.0, 1.0)
        return DownbeatResult(best, confidence.toFloat())
    }
}
