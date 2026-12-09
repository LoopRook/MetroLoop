/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Per-frame loudness weights, so that a quiet intro or a stretch of silence counts
 * for less than the body of a track when the tempo and the beats are looked for. Original to MetroLoop; no third-party
 * source is copied.
 */

package com.metrolist.shared.playback.automix.analysis

import kotlin.math.sqrt

internal object FrameWeights {
    // Half the width of the loudness window, in seconds: about three beats, so that the gaps between clicks do not count as silence.
    private const val HALF_WINDOW_SEC = 0.75

    // A frame whose smoothed level is this fraction of the 85th percentile (or more) has full weight.
    private const val FULL_WEIGHT_AT = 0.5

    /** Weights below this are silence: no beat can be there. */
    const val SILENT = 0.02f

    /**
     * Weight 0..1 of each of the first [count] frames: the smoothed RMS level of the frame relative to half the 85th
     * percentile of the track, so loud material has weight 1 and a -18 dB intro has about a quarter of that.
     * Returns null when the track has no level at all (digital silence), in which case nothing should be weighted.
     */
    fun compute(
        meanSquare: FloatArray,
        count: Int,
        frameRate: Double,
    ): FloatArray? {
        if (count <= 0) return null
        val prefix = DoubleArray(count + 1)
        for (i in 0 until count) {
            val v = meanSquare[i].toDouble()
            prefix[i + 1] = prefix[i] + if (v.isFinite()) v else 0.0
        }
        val radius = (HALF_WINDOW_SEC * frameRate).toInt().coerceAtLeast(1)
        val level = FloatArray(count)
        for (i in 0 until count) {
            val from = maxOf(0, i - radius)
            val to = minOf(count, i + radius + 1)
            level[i] = sqrt(((prefix[to] - prefix[from]) / (to - from)).toFloat())
        }
        val sorted = level.copyOf().also { it.sort() }
        val p85 = sorted[((count - 1) * 0.85).toInt()]
        if (p85 <= 0f) return null
        val full = (FULL_WEIGHT_AT * p85).toFloat()
        return FloatArray(count) { (level[it] / full).coerceIn(0f, 1f) }
    }
}
