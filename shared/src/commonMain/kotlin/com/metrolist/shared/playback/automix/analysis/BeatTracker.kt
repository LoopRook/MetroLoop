/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Beat tracking by dynamic programming: Ellis, "Beat Tracking by Dynamic
 * Programming", Journal of New Music Research 36(1), 2007, as implemented in librosa.beat.beat_track
 * (ISC licence; https://librosa.org). The attack refinement, grid fit and confidence measure are original to
 * MetroLoop. Written from the published method; no librosa source is copied. qm-dsp's TempoTrackV2
 * (GPL-2.0-or-later) remains the documented fallback if this tracker proves weak on real music.
 */

package com.metrolist.shared.playback.automix.analysis

import com.metrolist.shared.playback.automix.ConfidenceParts
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Beats found in a track: [timesSec] on the real attacks, plus how regular and how clear they are. */
internal class BeatTrack(
    val timesSec: DoubleArray,
    /** Seconds per beat from a least-squares line through the beats; 0 when there are too few beats. */
    val intervalSec: Double,
    /**
     * Share of beats within 15% of a beat of the fitted grid: 1 for a steady tempo, low when it drifts. A beat the
     * tracker missed or invented does not move the others: every beat is numbered by where it falls on the grid.
     */
    val stability: Double,
    /** Clarity of the beats against the gaps between them, 0..1. */
    val contrast: Double,
    /** Grid position of each beat: 0, 1, 2 ... with a gap where a beat was missed. Empty when there are too few beats. */
    val ordinals: IntArray = IntArray(0),
)

internal object BeatTracker {
    // Weight of the log-interval penalty in the dynamic programme (Ellis uses 100).
    private const val TIGHTNESS = 100.0

    // Gaps on each side of a beat whose median is its local beat interval.
    private const val LOCAL_GAPS = 8

    // Beats on each side of a beat that make up its local grid, and how far (relative) the tempo of that grid may be from
    // the track's reported tempo for the beat to count as stable.
    private const val LOCAL_BEATS = 12
    private const val MAX_TEMPO_DEVIATION = 0.015

    // Gaps within these multiples of the local median count as regular and are averaged for the local interval.
    private const val REGULAR_LOW = 0.75
    private const val REGULAR_HIGH = 1.25

    // How far from the DP frame the real attack is searched for: the flux of a click peaks a little early.
    private const val SEARCH_BEFORE_SEC = 0.025
    private const val SEARCH_AFTER_SEC = 0.070

    /**
     * Finds beat frames in `envelope[0 until count]` for a track whose tempo is [bpm]. Returns frame indices, ascending.
     * Every beat is placed on a local score peak, and consecutive beats are about one period apart.
     */
    fun trackFrames(
        envelope: FloatArray,
        count: Int,
        bpm: Double,
        frameRate: Double,
    ): IntArray {
        if (count < 4 || bpm <= 0.0) return IntArray(0)
        val period = frameRate * 60.0 / bpm
        val scaled = normalised(envelope, count) ?: return IntArray(0)
        val local = smooth(scaled, period)

        var peak = 0f
        for (v in local) if (v > peak) peak = v
        val startThreshold = 0.01f * peak

        val low = max(1, (period / 2.0).roundToInt())
        val high = max(low, (2.0 * period).roundToInt())
        val logPeriod = ln(period)
        val penalty =
            FloatArray(high + 1) { d ->
                if (d <
                    low
                ) {
                    0f
                } else {
                    (-TIGHTNESS * (ln(d.toDouble()) - logPeriod).let { it * it }).toFloat()
                }
            }
        val cumulative = FloatArray(count)
        val backlink = IntArray(count)
        var first = true
        for (i in 0 until count) {
            var best = Float.NEGATIVE_INFINITY
            var bestAt = -1
            for (d in low..high) {
                val j = i - d
                if (j < 0) break
                val s = cumulative[j] + penalty[d]
                if (s > best) {
                    best = s
                    bestAt = j
                }
            }
            cumulative[i] = local[i] + if (bestAt >= 0) best else 0f
            if (first && local[i] < startThreshold) {
                backlink[i] = -1
            } else {
                backlink[i] = bestAt
                first = false
            }
        }

        val tail = lastBeat(cumulative, count)
        val reversed = ArrayList<Int>()
        var b = tail
        reversed += b
        while (backlink[b] >= 0) {
            b = backlink[b]
            reversed += b
        }
        val frames = IntArray(reversed.size) { reversed[reversed.size - 1 - it] }
        return trim(frames, scaled)
    }

    /**
     * Moves each beat in [frames] from its envelope frame onto the nearest real attack in [attack] (block energies),
     * when one is clearly there. Returns times in seconds.
     */
    fun refine(
        frames: IntArray,
        attack: FloatArray,
        attackBlocks: Int,
        blockSize: Int = AnalysisParams.ATTACK_BLOCK,
        sampleRate: Int,
        hop: Int = AnalysisParams.HOP,
    ): DoubleArray {
        val blockSec = blockSize.toDouble() / sampleRate
        val before = (SEARCH_BEFORE_SEC / blockSec).roundToInt()
        val after = (SEARCH_AFTER_SEC / blockSec).roundToInt()
        return DoubleArray(frames.size) { n ->
            val frameSec = frames[n].toDouble() * hop / sampleRate
            val center = (frameSec / blockSec).toInt()
            val from = max(3, center - before)
            val to = min(attackBlocks - 1, center + after)
            var bestRise = 0f
            var bestAt = -1
            var loudest = 0f
            for (k in from..to) {
                val previous = (attack[k - 1] + attack[k - 2] + attack[k - 3]) / 3f
                val rise = sqrt(attack[k]) - sqrt(previous)
                if (rise > bestRise) {
                    bestRise = rise
                    bestAt = k
                }
                if (attack[k] > loudest) loudest = attack[k]
            }
            if (bestAt >= 0 && bestRise >= 0.1f * sqrt(loudest)) bestAt * blockSec else frameSec
        }
    }

    /**
     * Builds a [BeatTrack] from beat times, scoring grid stability and the contrast of the beats in [envelope] (and, when
     * given, in [lowEnvelope], the kick and bass flux: four-on-the-floor music has a kick on every beat and hats in
     * between, which hide the beats in the full-band envelope but not in the low band).
     */
    fun describe(
        timesSec: DoubleArray,
        frames: IntArray,
        envelope: FloatArray,
        count: Int,
        lowEnvelope: FloatArray? = null,
    ): BeatTrack {
        if (timesSec.size < 4) return BeatTrack(timesSec, 0.0, 0.0, 0.0)
        val ordinals = ordinals(timesSec)
        val (interval, _) = fitLine(timesSec, ordinals, 0, timesSec.size)
        val inside = beatsOnTheLocalGrid(timesSec, ordinals, interval)
        var contrast = contrast(frames, envelope, count)
        if (lowEnvelope != null) contrast = max(contrast, contrast(frames, lowEnvelope, count))
        return BeatTrack(timesSec, interval, inside.toDouble() / timesSec.size, contrast, ordinals)
    }

    /** Beat confidence in 0..1: the weakest of tempo periodicity, grid stability and beat contrast. */
    fun confidence(
        beats: BeatTrack,
        periodicity: Double,
    ): Float = parts(beats, periodicity, 0f).let { minOf(it.tempo, it.stability, it.alignment) }

    /** The three measures behind [confidence], and [downbeat] as given. */
    fun parts(
        beats: BeatTrack,
        periodicity: Double,
        downbeat: Float,
    ): ConfidenceParts =
        ConfidenceParts(
            tempo = (periodicity / 0.5).coerceIn(0.0, 1.0).toFloat(),
            alignment = beats.contrast.coerceIn(0.0, 1.0).toFloat(),
            stability = beats.stability.coerceIn(0.0, 1.0).toFloat(),
            downbeat = downbeat,
        )

    /**
     * Numbers the beats by their place on the grid (the first beat is 0). Each gap between beats is divided by the median gap of its
     * neighbourhood (so a drifting tempo is followed), the quotients are added up, and the sums are rounded: a missed
     * beat leaves a gap in the numbers (a gap of two intervals adds two) and an extra beat in between does not shift
     * anything after it (two half intervals add one).
     */
    fun ordinals(times: DoubleArray): IntArray {
        if (times.isEmpty()) return IntArray(0)
        val n = times.size
        val gaps = DoubleArray(n - 1) { times[it + 1] - times[it] }
        val ordinals = IntArray(n)
        var position = 0.0
        val window = DoubleArray(2 * LOCAL_GAPS + 1)
        for (k in 1 until n) {
            val from = max(0, k - 1 - LOCAL_GAPS)
            val to = min(n - 2, k - 1 + LOCAL_GAPS)
            val size = to - from + 1
            for (j in 0 until size) window[j] = gaps[from + j]
            sortWindow(window, size)
            val median = if (size % 2 == 1) window[size / 2] else (window[size / 2 - 1] + window[size / 2]) / 2.0
            // The median of gaps that sit on the frame grid is biased by up to half a frame (0.5% at 124 BPM), and adding
            // that bias up moves the ordinals by one every few hundred beats. The mean of the regular gaps is unbiased.
            var sum = 0.0
            var regular = 0
            for (j in 0 until size) {
                if (window[j] >= REGULAR_LOW * median && window[j] <= REGULAR_HIGH * median) {
                    sum += window[j]
                    regular++
                }
            }
            val local = if (regular > 0) sum / regular else median
            position += if (local > 1e-6) gaps[k - 1] / local else 1.0
            ordinals[k] = position.roundToInt()
        }
        return ordinals
    }

    /**
     * How many beats sit on the grid of their own neighbourhood: a line fitted to the [LOCAL_BEATS] beats on each side
     * (trimmed twice, as the whole-track fit) with a tempo within [MAX_TEMPO_DEVIATION] of the track's own [interval].
     * A beat counts when it is within 15% of a beat of that line. A slow drift (a live drummer: 0.5% over ten minutes)
     * puts every beat on its local line but would take most beats off one straight line over a long track; a tempo that
     * runs away from the reported one (a ramp, a step) puts them off the grid, because the reported tempo no longer
     * describes them.
     */
    private fun beatsOnTheLocalGrid(
        times: DoubleArray,
        ordinals: IntArray,
        interval: Double,
    ): Double {
        val n = times.size
        if (interval <= 0.0) return 0.0
        val width = min(n, 2 * LOCAL_BEATS + 1)
        var inside = 0
        for (i in 0 until n) {
            val from = (i - LOCAL_BEATS).coerceIn(0, n - width)
            val (local, intercept) = fitLine(times, ordinals, from, from + width)
            if (local <= 0.0 || abs(local - interval) > MAX_TEMPO_DEVIATION * interval) continue
            if (abs(times[i] - (intercept + local * ordinals[i])) <= 0.15 * local) inside++
        }
        return inside.toDouble()
    }

    private fun sortWindow(
        a: DoubleArray,
        size: Int,
    ) {
        // Insertion sort: the window holds at most 17 values.
        for (i in 1 until size) {
            val v = a[i]
            var j = i - 1
            while (j >= 0 && a[j] > v) {
                a[j + 1] = a[j]
                j--
            }
            a[j + 1] = v
        }
    }

    private fun normalised(
        envelope: FloatArray,
        count: Int,
    ): FloatArray? {
        var mean = 0.0
        for (i in 0 until count) mean += envelope[i]
        mean /= count
        var variance = 0.0
        for (i in 0 until count) variance += (envelope[i] - mean) * (envelope[i] - mean)
        val std = sqrt(variance / (count - 1))
        if (std < 1e-9) return null
        return FloatArray(count) { (envelope[it] / std).toFloat() }
    }

    /** Convolution with a narrow Gaussian (standard deviation period / 32 frames), as in the reference method. */
    private fun smooth(
        x: FloatArray,
        period: Double,
    ): FloatArray {
        val radius = max(1, period.toInt())
        val window = FloatArray(2 * radius + 1) { j -> exp(-0.5 * ((j - radius) * 32.0 / period).let { it * it }).toFloat() }
        val out = FloatArray(x.size)
        for (i in x.indices) {
            var acc = 0f
            val lo = max(0, i - radius)
            val hi = min(x.size - 1, i + radius)
            for (k in lo..hi) acc += window[k - i + radius] * x[k]
            out[i] = acc
        }
        return out
    }

    private fun lastBeat(
        cumulative: FloatArray,
        count: Int,
    ): Int {
        val peaks = ArrayList<Int>()
        for (i in 0 until count) {
            val left = if (i == 0) Float.NEGATIVE_INFINITY else cumulative[i - 1]
            val right = if (i == count - 1) Float.NEGATIVE_INFINITY else cumulative[i + 1]
            if (cumulative[i] > left && cumulative[i] >= right) peaks += i
        }
        if (peaks.isEmpty()) return count - 1
        val values = FloatArray(peaks.size) { cumulative[peaks[it]] }.also { it.sort() }
        val median = if (values.size % 2 == 1) values[values.size / 2] else (values[values.size / 2 - 1] + values[values.size / 2]) / 2f
        val threshold = 0.5f * median
        for (i in peaks.indices.reversed()) if (cumulative[peaks[i]] >= threshold) return peaks[i]
        return peaks.last()
    }

    /** Drops weak beats at either end (smoothed envelope under half the RMS at the beats). */
    private fun trim(
        frames: IntArray,
        envelope: FloatArray,
    ): IntArray {
        if (frames.size < 5) return frames
        var rms = 0.0
        for (f in frames) rms += envelope[f] * envelope[f]
        val threshold = 0.5 * sqrt(rms / frames.size)
        val kernel = FloatArray(5) { (0.5 - 0.5 * cos(2.0 * PI * (it + 1) / 6)).toFloat() }
        val smoothed =
            DoubleArray(frames.size) { i ->
                var acc = 0.0
                for (k in -2..2) {
                    val j = i + k
                    if (j in frames.indices) acc += kernel[k + 2] * envelope[frames[j]]
                }
                acc
            }
        var start = 0
        while (start < frames.size - 1 && smoothed[start] < threshold) start++
        var end = frames.size
        while (end > start + 1 && smoothed[end - 1] < threshold) end--
        return frames.copyOfRange(start, end)
    }

    /** Envelope contrast of beats against the midpoints between them: 1 - off/on, 0 when the beats are no stronger. */
    private fun contrast(
        frames: IntArray,
        envelope: FloatArray,
        count: Int,
    ): Double {
        if (frames.size < 3) return 0.0
        var on = 0.0
        var off = 0.0
        for (i in frames.indices) on += localMax(envelope, frames[i], count)
        for (i in 0 until frames.size - 1) off += localMax(envelope, (frames[i] + frames[i + 1]) / 2, count)
        on /= frames.size
        off /= frames.size - 1
        if (on <= 1e-9) return 0.0
        return (1.0 - off / on).coerceIn(0.0, 1.0)
    }

    private fun localMax(
        envelope: FloatArray,
        center: Int,
        count: Int,
    ): Float {
        var m = 0f
        for (k in max(0, center - 1)..min(count - 1, center + 1)) m = max(m, envelope[k])
        return m
    }

    /**
     * Least-squares line `time = intercept + interval * ordinal` over the beats [from] until [to], refit twice without
     * beats more than 50 ms or 20% of a beat away.
     */
    private fun fitLine(
        times: DoubleArray,
        ordinals: IntArray,
        from: Int,
        to: Int,
    ): Pair<Double, Double> {
        var interval = 0.0
        var intercept = 0.0
        var keep = BooleanArray(to - from) { true }
        repeat(3) { round ->
            var n = 0.0
            var sx = 0.0
            var sy = 0.0
            var sxx = 0.0
            var sxy = 0.0
            for (j in keep.indices) {
                if (!keep[j]) continue
                val o = ordinals[from + j].toDouble()
                n += 1.0
                sx += o
                sy += times[from + j]
                sxx += o * o
                sxy += o * times[from + j]
            }
            val denominator = n * sxx - sx * sx
            if (n < 2.0 || denominator == 0.0) return interval to intercept
            interval = (n * sxy - sx * sy) / denominator
            intercept = (sy - interval * sx) / n
            if (round < 2) {
                val limit = max(0.05, 0.2 * interval)
                val next = BooleanArray(keep.size) { abs(times[from + it] - (intercept + interval * ordinals[from + it])) <= limit }
                if (next.count { it } >= 2) keep = next
            }
        }
        return interval to intercept
    }
}
