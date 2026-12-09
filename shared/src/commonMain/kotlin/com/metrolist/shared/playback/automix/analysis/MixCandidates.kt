/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Places to leave and to enter a track. The candidate type names (outro_start,
 * energy_cliff, content_end, intro_drop, main_drop, pickup, phrase) are the vocabulary recorded from Obsidian Music
 * v3.5.1; how they are found and scored here is original to MetroLoop, from the bar energies of [Structure].
 * No Obsidian code is used.
 */

package com.metrolist.shared.playback.automix.analysis

import com.metrolist.shared.playback.automix.MixCandidate
import com.metrolist.shared.playback.automix.MixCandidateType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal class MixCandidateLists(
    val mixIn: List<MixCandidate>,
    val mixOut: List<MixCandidate>,
)

internal object MixCandidates {
    // The last/first quarter of the audible span is where an energy cliff or a drop is looked for.
    private const val EDGE_FRACTION = 0.25
    private const val MIN_CHANGE = 0.3

    // Cliffs and drops must change the bar level by this much; for a track with little dynamic range the bar is lowered
    // in proportion (never below a quarter of it), so a compressed master still gets energy_cliff and main_drop candidates.
    private const val FULL_RANGE = 0.5
    private const val MIN_CHANGE_SHARE = 0.25

    // Without a believed bar phase the times are not on downbeats; the scores are discounted accordingly.
    private const val UNTRUSTED_DISCOUNT = 0.8
    private const val MAX_PHRASE_CANDIDATES = 3

    fun build(structure: StructureResult): MixCandidateLists {
        val bars = structure.bars
        val audibleStart = structure.audibleStartMs
        val contentEnd = structure.contentEndMs
        if (contentEnd <= audibleStart) return MixCandidateLists(emptyList(), emptyList())
        // No grid at all is as untrusted as an assumed one.
        val discount = if (bars?.phaseTrusted == true) 1.0 else UNTRUSTED_DISCOUNT
        val minChange = MIN_CHANGE * ((bars?.dynamicRange ?: 1.0) / FULL_RANGE).coerceIn(MIN_CHANGE_SHARE, 1.0)

        val mixIn = ArrayList<MixCandidate>()
        val mixOut = ArrayList<MixCandidate>()

        // content_end is always available, and the least attractive way out. Under a believed bar phase it is moved back to the
        // last bar line, so that a transition that ends there lands on a downbeat.
        mixOut += MixCandidate(snapToBarLine(contentEnd, audibleStart, bars), score(0.4 * discount), MixCandidateType.CONTENT_END)

        if (bars == null) {
            mixIn += MixCandidate(audibleStart, score(0.45 * discount), MixCandidateType.PICKUP)
            return sorted(mixIn, mixOut)
        }

        val span = (contentEnd - audibleStart) / 1000.0
        val introEnd = structure.introEndMs
        val outroStart = structure.outroStartMs

        // outro_start: where the energy falls to a calm last section, ranked by how deep the fall is.
        if (outroStart != null && contentEnd - outroStart > 500) {
            val drop = fall(bars, outroStart / 1000.0)
            mixOut += MixCandidate(outroStart, score((0.6 + 0.4 * drop) * discount), MixCandidateType.OUTRO_START)
        }
        // energy_cliff: the largest single-bar fall in the last quarter.
        val cliff = extreme(bars, contentEnd / 1000.0 - span * EDGE_FRACTION, contentEnd / 1000.0, rising = false)
        if (cliff != null && cliff.second >= minChange &&
            mixOut.none { it.type == MixCandidateType.OUTRO_START && near(it.timeMs, cliff.first, bars) }
        ) {
            mixOut += MixCandidate(ms(cliff.first), score((0.3 + 0.5 * cliff.second) * discount), MixCandidateType.ENERGY_CLIFF)
        }

        // pickup: the first downbeat the music reaches.
        val firstBar = bars.startsSec.firstOrNull { it * 1000 >= audibleStart - 50 } ?: (audibleStart / 1000.0)
        mixIn += MixCandidate(ms(firstBar), score(0.45 * discount), MixCandidateType.PICKUP)
        // intro_drop: the end of a calm intro, ranked by how big the rise is.
        if (introEnd != null && introEnd - audibleStart >= bars.barSec * 1000) {
            val rise = rise(bars, introEnd / 1000.0)
            mixIn += MixCandidate(introEnd, score((0.6 + 0.4 * rise) * discount), MixCandidateType.INTRO_DROP)
        }
        // main_drop: the largest single-bar rise in the first quarter.
        val drop = extreme(bars, audibleStart / 1000.0, audibleStart / 1000.0 + span * EDGE_FRACTION, rising = true)
        if (drop != null && drop.second >= minChange &&
            mixIn.none { it.type == MixCandidateType.INTRO_DROP && near(it.timeMs, drop.first, bars) }
        ) {
            mixIn += MixCandidate(ms(drop.first), score((0.3 + 0.5 * drop.second) * discount), MixCandidateType.MAIN_DROP)
        }
        // phrase: the first few phrase boundaries after the start.
        var taken = 0
        for (t in structure.phraseBoundariesMs) {
            if (taken >= MAX_PHRASE_CANDIDATES) break
            if (t > audibleStart + bars.barSec * 1000 / 2) {
                mixIn += MixCandidate(t, score((0.4 - 0.05 * taken) * discount), MixCandidateType.PHRASE)
                taken++
            }
        }
        return sorted(mixIn, mixOut)
    }

    /** The last bar start at or before [timeMs] of a grid with a believed phase (and after [floorMs]); [timeMs] itself without one. */
    private fun snapToBarLine(
        timeMs: Int,
        floorMs: Int,
        bars: BarGrid?,
    ): Int {
        if (bars == null || !bars.phaseTrusted) return timeMs
        var best = -1
        for (start in bars.startsSec) {
            val ms = (start * 1000).roundToInt()
            if (ms in (floorMs + 1)..timeMs && ms > best) best = ms
        }
        return if (best < 0) timeMs else best
    }

    private fun sorted(
        mixIn: List<MixCandidate>,
        mixOut: List<MixCandidate>,
    ) = MixCandidateLists(dedupe(mixIn), dedupe(mixOut))

    /** Highest score first; of candidates at the same time only the best stays. */
    private fun dedupe(list: List<MixCandidate>): List<MixCandidate> {
        val out = ArrayList<MixCandidate>()
        for (c in list.sortedByDescending { it.score }) if (out.none { it.timeMs == c.timeMs }) out += c
        return out
    }

    private fun score(value: Double): Float = value.coerceIn(0.0, 1.0).toFloat()

    private fun ms(sec: Double): Int = (sec.coerceAtLeast(0.0) * 1000).roundToInt()

    private fun near(
        timeMs: Int,
        sec: Double,
        bars: BarGrid,
    ): Boolean = abs(timeMs / 1000.0 - sec) <= bars.barSec

    private fun barAt(
        bars: BarGrid,
        sec: Double,
    ): Int {
        var best = 0
        for (i in bars.startsSec.indices) if (abs(bars.startsSec[i] - sec) < abs(bars.startsSec[best] - sec)) best = i
        return best
    }

    /** Relative energy fall across the boundary at [sec]: 1 - mean(after two bars) / mean(before two bars). */
    private fun fall(
        bars: BarGrid,
        sec: Double,
    ): Double {
        val b = barAt(bars, sec)
        val before = mean(bars, b - 2, b - 1)
        val after = mean(bars, b, b + 1)
        return if (before <= 0.0) 0.0 else (1.0 - after / before).coerceIn(0.0, 1.0)
    }

    private fun rise(
        bars: BarGrid,
        sec: Double,
    ): Double {
        val b = barAt(bars, sec)
        val before = mean(bars, b - 2, b - 1)
        val after = mean(bars, b, b + 1)
        return if (after <= 0.0) 0.0 else (1.0 - before / after).coerceIn(0.0, 1.0)
    }

    private fun mean(
        bars: BarGrid,
        from: Int,
        to: Int,
    ): Double {
        var acc = 0.0
        var n = 0
        for (i in max(0, from)..min(bars.energy.size - 1, to)) {
            acc += bars.energy[i]
            n++
        }
        return if (n == 0) 0.0 else acc / n
    }

    /** Boundary within [fromSec, toSec] with the largest relative one-bar change: (time, size 0..1). Null if none. */
    private fun extreme(
        bars: BarGrid,
        fromSec: Double,
        toSec: Double,
        rising: Boolean,
    ): Pair<Double, Double>? {
        var best: Pair<Double, Double>? = null
        // Both bars of a comparison must be audible: the step from silence into the first bar is not a drop.
        for (b in max(1, bars.audibleFirst + 1)..min(bars.energy.size - 1, bars.audibleLast)) {
            val t = bars.startsSec[b]
            if (t < fromSec || t > toSec) continue
            val previous = bars.energy[b - 1]
            val current = bars.energy[b]
            val change =
                if (rising) {
                    if (current <= 0.0) 0.0 else 1.0 - previous / current
                } else {
                    if (previous <= 0.0) 0.0 else 1.0 - current / previous
                }
            if (change > (best?.second ?: 0.0)) best = t to change
        }
        return best
    }
}
