/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Track structure from the energy envelope and the bar grid. The audible-range
 * rule (10% of the 85th-percentile level) and the 0.7 x mean energy rule for intro and outro come from the
 * parameters recorded for Obsidian Music v3.5.1; the bar-level reading of them, the phrase snapping and the whole
 * implementation are original to MetroLoop. No Obsidian code is used.
 */

package com.metrolist.shared.playback.automix.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The bars of a track: [startsSec] ascending, [energy] the mean RMS of each, [audibleFirst]..[audibleLast] the bars that carry music. */
internal class BarGrid(
    val startsSec: DoubleArray,
    val energy: DoubleArray,
    val barSec: Double,
    val audibleFirst: Int,
    val audibleLast: Int,
    /** True when the bars come from a regular beat grid (their length is real), false when they are an assumed 2 s each. */
    val trusted: Boolean,
    /**
     * How much the loudness of the audible bars varies, 0..1: (75th - 10th percentile) / 75th percentile. About 0.8 for
     * a track with quiet sections, about 0.2 for a heavily compressed master.
     */
    val dynamicRange: Double = 1.0,
    /**
     * True when the bar lines are believed to fall on real downbeats. A regular grid with an unknowable phase (a kick on
     * every beat) has [trusted] bars of the right length that start on an arbitrary beat of the bar.
     */
    val phaseTrusted: Boolean = trusted,
)

internal class StructureResult(
    val audibleStartMs: Int,
    val contentEndMs: Int,
    val introEndMs: Int?,
    val outroStartMs: Int?,
    val phraseBoundariesMs: List<Int>,
    val bars: BarGrid?,
)

internal object Structure {
    private const val FINE_SEC = EnergyCurves.FINE_MS / 1000.0
    private const val AUDIBLE_FRACTION = 0.1
    private const val ASSUMED_BAR_SEC = 2.0
    private const val BARS_PER_PHRASE = 8
    private const val MIN_BARS = 4

    // A bar is "calm" when it lies below this fraction of the way from the quiet (10th percentile) to the loud (75th
    // percentile) bar level. Relative to the track's own range, so a master that only varies by 2 dB still has an outro.
    private const val CALM_POSITION = 0.5

    // Below this relative range (about 0.4 dB) the bar levels differ by noise only: nothing is calm.
    private const val MIN_RANGE = 0.05

    // An intro ends, and an outro starts, where the music is loud for a whole phrase's worth of bars (at most this many),
    // so a short loud count-in or a stab at the end does not count as the body.
    private const val SUSTAIN_BARS = 8

    /**
     * [fineRms] holds one RMS value per 100 ms; [downbeatsSec] are the bar starts of a regular beat grid, or empty,
     * in which case bars of an assumed two seconds are used. [phaseTrusted] says whether those starts are believed to be
     * real downbeats; if not, the bar length is still the grid's.
     */
    fun analyse(
        fineRms: FloatArray,
        fineCount: Int,
        downbeatsSec: DoubleArray,
        durationSec: Double,
        phaseTrusted: Boolean = true,
    ): StructureResult {
        val empty = StructureResult(0, 0, null, null, emptyList(), null)
        if (fineCount == 0) return empty
        val sorted = fineRms.copyOf(fineCount).also { it.sort() }
        val p85 = sorted[((fineCount - 1) * 0.85).toInt()]
        if (p85 <= 0f) return empty
        val threshold = AUDIBLE_FRACTION * p85
        var first = 0
        while (first < fineCount && fineRms[first] < threshold) first++
        var last = fineCount - 1
        while (last > first && fineRms[last] < threshold) last--
        if (first >= fineCount) return empty
        val audibleStart = first * FINE_SEC
        // The fine blocks end at the measured length; the reported duration only matters when it is shorter.
        val contentEnd = min((last + 1) * FINE_SEC, max(durationSec, FINE_SEC))
        val audibleStartMs = (audibleStart * 1000).roundToInt()
        val contentEndMs = (contentEnd * 1000).roundToInt()

        val bars = buildBars(fineRms, fineCount, downbeatsSec, audibleStart, contentEnd, durationSec, phaseTrusted)
        if (bars == null || bars.audibleLast - bars.audibleFirst + 1 < MIN_BARS) {
            return StructureResult(audibleStartMs, contentEndMs, null, null, emptyList(), bars)
        }

        val audibleBars = bars.audibleLast - bars.audibleFirst + 1
        var mean = 0.0
        for (b in bars.audibleFirst..bars.audibleLast) mean += bars.energy[b]
        mean /= audibleBars
        val sortedEnergy = DoubleArray(audibleBars) { bars.energy[bars.audibleFirst + it] }.also { it.sort() }
        val quiet = sortedEnergy[((audibleBars - 1) * 0.10).toInt()]
        val loudLevel = sortedEnergy[((audibleBars - 1) * 0.75).toInt()]
        val range = if (loudLevel > 0.0) (loudLevel - quiet) / loudLevel else 0.0
        val calm = if (range < MIN_RANGE) Double.NEGATIVE_INFINITY else quiet + CALM_POSITION * (loudLevel - quiet)
        val loud = { b: Int -> bars.energy[b] >= calm }
        val sustain = (audibleBars / 6).coerceIn(2, SUSTAIN_BARS)

        // Intro: the first bar from which the music stays loud for a phrase. None found means there is no intro.
        var introBar = bars.audibleFirst
        for (b in bars.audibleFirst..bars.audibleLast - sustain + 1) {
            if ((b until b + sustain).all(loud)) {
                introBar = b
                break
            }
        }
        val introEnd = if (introBar == bars.audibleFirst) audibleStart else bars.startsSec[introBar]

        // Outro: after the last bar that ends a loud phrase; it starts on the next real bar line.
        var outroBar = bars.audibleLast
        for (b in bars.audibleLast downTo bars.audibleFirst + sustain - 1) {
            if ((b - sustain + 1..b).all(loud)) {
                outroBar = b
                break
            }
        }
        val outroStart =
            if (outroBar == bars.audibleLast) {
                contentEnd
            } else {
                val last = bars.startsSec.size - 1
                val nextBar = if (outroBar < last) bars.startsSec[outroBar + 1] else bars.startsSec[outroBar] + bars.barSec
                min(contentEnd, nextBar)
            }

        val withRange =
            BarGrid(
                bars.startsSec,
                bars.energy,
                bars.barSec,
                bars.audibleFirst,
                bars.audibleLast,
                bars.trusted,
                range,
                bars.phaseTrusted,
            )
        return StructureResult(
            audibleStartMs,
            contentEndMs,
            (introEnd * 1000).roundToInt(),
            (max(outroStart, introEnd) * 1000).roundToInt(),
            phrases(withRange, mean),
            withRange,
        )
    }

    private fun buildBars(
        fineRms: FloatArray,
        fineCount: Int,
        downbeatsSec: DoubleArray,
        audibleStart: Double,
        contentEnd: Double,
        durationSec: Double,
        phaseTrusted: Boolean,
    ): BarGrid? {
        val end = max(durationSec, fineCount * FINE_SEC)
        val trusted = downbeatsSec.size >= 3
        val starts = ArrayList<Double>()
        val barSec: Double
        if (trusted) {
            val gaps = DoubleArray(downbeatsSec.size - 1) { downbeatsSec[it + 1] - downbeatsSec[it] }.also { it.sort() }
            barSec = gaps[gaps.size / 2]
            if (barSec <= 0.2) return null
            var t = downbeatsSec[0] - barSec
            val before = ArrayList<Double>()
            while (t > -barSec) {
                before += t
                t -= barSec
            }
            starts.addAll(before.reversed())
            for (d in downbeatsSec) starts += d
            t = downbeatsSec.last() + barSec
            while (t < end) {
                starts += t
                t += barSec
            }
        } else {
            barSec = ASSUMED_BAR_SEC
            var t = audibleStart
            while (t < end) {
                starts += t
                t += barSec
            }
        }
        val s = starts.toDoubleArray()
        val energy =
            DoubleArray(s.size) { i ->
                val from = max(0, (s[i] / FINE_SEC).toInt())
                // A bar never reaches further than one and a half bar lengths: a silent gap between two stretches of music
                // must not be averaged into the bar before it.
                val next = if (i + 1 < s.size) s[i + 1] else s[i] + barSec
                val to = min(fineCount, (min(next, s[i] + 1.5 * barSec) / FINE_SEC).toInt())
                if (to <= from) {
                    0.0
                } else {
                    var acc = 0.0
                    for (j in from until to) acc += fineRms[j]
                    acc / (to - from)
                }
            }
        // A bar is audible when its middle lies in the audible range.
        var firstBar = 0
        while (firstBar < s.size && s[firstBar] + barSec / 2 < audibleStart) firstBar++
        var lastBar = s.size - 1
        while (lastBar > firstBar && s[lastBar] + barSec / 2 > contentEnd) lastBar--
        if (firstBar >= s.size) return null
        return BarGrid(s, energy, barSec, firstBar, lastBar, trusted, phaseTrusted = trusted && phaseTrusted)
    }

    /** Every eighth bar from the first audible one, each moved up to a bar towards the largest energy change. */
    private fun phrases(
        bars: BarGrid,
        meanEnergy: Double,
    ): List<Int> {
        val result = ArrayList<Int>()
        var nominal = bars.audibleFirst
        while (nominal <= bars.audibleLast) {
            var best = nominal
            var bestChange = 0.0
            for (b in max(bars.audibleFirst, nominal - 1)..min(bars.audibleLast, nominal + 1)) {
                val change = if (b > 0) abs(bars.energy[b] - bars.energy[b - 1]) else 0.0
                if (change > bestChange) {
                    bestChange = change
                    best = b
                }
            }
            val chosen = if (bestChange >= 0.05 * meanEnergy) best else nominal
            // No phrase starts in silence.
            if (bars.energy[chosen] >= 0.1 * meanEnergy) result += (bars.startsSec[chosen].coerceAtLeast(0.0) * 1000).roundToInt()
            nominal += BARS_PER_PHRASE
        }
        return result.distinct()
    }
}
