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
    /** True when the bars come from a believable beat grid, false when they are an assumed 2 s each. */
    val trusted: Boolean,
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
    private const val CALM_FRACTION = 0.7
    private const val ASSUMED_BAR_SEC = 2.0
    private const val BARS_PER_PHRASE = 8
    private const val MIN_BARS = 4

    /**
     * [fineRms] holds one RMS value per 100 ms; [downbeatsSec] are the bar starts of a trusted beat grid, or empty,
     * in which case bars of an assumed two seconds are used.
     */
    fun analyse(
        fineRms: FloatArray,
        fineCount: Int,
        downbeatsSec: DoubleArray,
        durationSec: Double,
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
        val contentEnd = min((last + 1) * FINE_SEC, max(durationSec, (last + 1) * FINE_SEC))
        val audibleStartMs = (audibleStart * 1000).roundToInt()
        val contentEndMs = (contentEnd * 1000).roundToInt()

        val bars = buildBars(fineRms, fineCount, downbeatsSec, audibleStart, contentEnd, durationSec)
        if (bars == null || bars.audibleLast - bars.audibleFirst + 1 < MIN_BARS) {
            return StructureResult(audibleStartMs, contentEndMs, null, null, emptyList(), bars)
        }

        var mean = 0.0
        for (b in bars.audibleFirst..bars.audibleLast) mean += bars.energy[b]
        mean /= bars.audibleLast - bars.audibleFirst + 1
        val calm = CALM_FRACTION * mean
        val loud = { b: Int -> bars.energy[b] >= calm }

        var introBar = bars.audibleFirst
        while (introBar < bars.audibleLast && !(loud(introBar) && (introBar == bars.audibleLast || loud(introBar + 1)))) introBar++
        val introEnd = if (introBar == bars.audibleFirst) audibleStart else bars.startsSec[introBar]

        var outroBar = bars.audibleLast
        while (outroBar > bars.audibleFirst && !(loud(outroBar) && (outroBar == bars.audibleFirst || loud(outroBar - 1)))) outroBar--
        val outroStart = if (outroBar == bars.audibleLast) contentEnd else min(contentEnd, bars.startsSec[outroBar] + bars.barSec)

        return StructureResult(
            audibleStartMs,
            contentEndMs,
            (introEnd * 1000).roundToInt(),
            (max(outroStart, introEnd) * 1000).roundToInt(),
            phrases(bars, mean),
            bars,
        )
    }

    private fun buildBars(
        fineRms: FloatArray,
        fineCount: Int,
        downbeatsSec: DoubleArray,
        audibleStart: Double,
        contentEnd: Double,
        durationSec: Double,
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
                val to = min(fineCount, ((if (i + 1 < s.size) s[i + 1] else s[i] + barSec) / FINE_SEC).toInt())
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
        return BarGrid(s, energy, barSec, firstBar, lastBar, trusted)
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
            result += (bars.startsSec[chosen].coerceAtLeast(0.0) * 1000).roundToInt()
            nominal += BARS_PER_PHRASE
        }
        return result.distinct()
    }
}
