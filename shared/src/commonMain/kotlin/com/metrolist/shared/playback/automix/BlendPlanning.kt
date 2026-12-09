/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Automix "B2 tuning": how long a blend should be and whether two keys sit well together.
 * These replace two rules inherited from Obsidian Music v3.5.1 (a fixed 16 or 8 beat overlap, and a semitone distance for
 * keys) with DJ practice: a blend is as long as both song edges allow, in whole bars, and keys are compared on the Camelot
 * wheel. Obsidian is not ground truth here; the departures are listed in reports/automix-b.md. Original, pure code.
 */

package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.math.floor
import com.metrolist.shared.playback.automix.PlannerConstants as C

/** How two tracks' keys relate. A key is only a weak hint: UNKNOWN (missing or untrusted on either side) never blocks anything. */
internal enum class KeyVerdict { COMPATIBLE, CLASH, UNKNOWN }

/** Key compatibility on the Camelot wheel: the same key, a neighbour on the wheel (+-1), or the relative major/minor. */
internal object KeyCompat {
    /** The Camelot number (1..12) of [key]: C major is 8B, A minor 8A, and a step of a fifth is a step of 1. */
    fun camelotNumber(key: MusicalKey): Int {
        // A minor key shares its number with its relative major, three semitones up.
        val majorPitch = if (key.minor) (key.pitchClass + 3) % C.SEMITONES else key.pitchClass
        return ((majorPitch * 7) % C.SEMITONES + 7) % C.SEMITONES + 1
    }

    /** The code as the DJs write it, for logs and tests: "8B" for C major, "8A" for A minor. */
    fun camelot(key: MusicalKey): String = "${camelotNumber(key)}${if (key.minor) "A" else "B"}"

    fun compatible(
        a: MusicalKey,
        b: MusicalKey,
    ): Boolean {
        val na = camelotNumber(a)
        val nb = camelotNumber(b)
        val step = abs(na - nb).let { minOf(it, C.SEMITONES - it) }
        return if (a.minor == b.minor) step <= 1 else step == 0
    }

    fun verdict(
        a: TrackAnalysis,
        b: TrackAnalysis,
    ): KeyVerdict {
        val ka = a.key?.takeIf { a.keyConfidence >= C.KEY_TRUST } ?: return KeyVerdict.UNKNOWN
        val kb = b.key?.takeIf { b.keyConfidence >= C.KEY_TRUST } ?: return KeyVerdict.UNKNOWN
        return if (compatible(ka, kb)) KeyVerdict.COMPATIBLE else KeyVerdict.CLASH
    }
}

/**
 * The length of a blend in whole bars. It is the shorter of the outgoing outro and the incoming intro, snapped down to 2, 4, 8
 * or 16 bars, and held to 4 bars unless the pair may take a longer one (same tempo or matched, trusted bars, keys not
 * clashing), to 8 bars for a longer one, and to 16 only when both edges are 16 bars long and steady.
 */
internal object BlendLength {
    private val snaps = intArrayOf(C.BLEND_MIN_BARS, C.BLEND_SHORT_BARS, C.BLEND_LONG_BARS, C.BLEND_LONGEST_BARS)

    /**
     * [outroMs] and [introMs] are the lengths of the two edges (null when the analysis has no such section), [barMs] the
     * outgoing bar. [longAllowed] says the pair may blend long; [steady] says both edges are steady and (with the lengths) that
     * 16 bars would be covered. [driftGap] is the tempo gap the blend would have to carry with no rate change (0 when the
     * tempos are matched by rate): the blend may not let the beats drift apart by more than [C.DRIFT_BUDGET_MS]. [maxMs] bounds
     * a blend over 4 bars (32 s, and a share of the shorter song, see [C.LONG_BLEND_TRACK_FRACTION]).
     */
    fun bars(
        outroMs: Double?,
        introMs: Double?,
        barMs: Double,
        longAllowed: Boolean,
        steady: Boolean,
        driftGap: Double = 0.0,
        maxMs: Double = C.LONG_BLEND_MAX_MS,
    ): Int {
        if (barMs <= 0.0) return C.BLEND_SHORT_BARS
        val known = listOfNotNull(outroMs, introMs).filter { it > 0.0 }
        val coverable = if (known.isEmpty()) null else known.min() / barMs
        val bothLong =
            outroMs != null && introMs != null && outroMs >= C.BLEND_LONGEST_BARS * barMs && introMs >= C.BLEND_LONGEST_BARS * barMs
        // A long blend needs evidence on both sides: with one edge unknown nothing says the music carries 8 bars there.
        val cap =
            when {
                !longAllowed || outroMs == null || introMs == null -> C.BLEND_SHORT_BARS
                steady && bothLong -> C.BLEND_LONGEST_BARS
                else -> C.BLEND_LONG_BARS
            }
        // With no edge in the analysis there is nothing to say how far the music carries: the ordinary 4 bars.
        var bars = if (coverable == null) C.BLEND_SHORT_BARS else snapDown(floor(coverable).toInt())
        bars = minOf(bars, cap)
        // A blend must not let a tempo gap pull the beats apart by more than the drift budget, and a blend over 4 bars stays
        // under [maxMs]. The budget may take a close-tempo pair (gap up to 7%, the old "close" threshold) down to 2 bars
        // (the planner's 4 s floor then applies, which is the length the old rule gave); a wider gap keeps the ordinary 4.
        val floorBars = if (driftGap <= C.DRIFT_FLOOR_GAP) C.BLEND_MIN_BARS else C.BLEND_SHORT_BARS
        while (bars > floorBars && ((bars > C.BLEND_SHORT_BARS && bars * barMs > maxMs) || bars * barMs * driftGap > C.DRIFT_BUDGET_MS)) {
            bars = snapDown(bars - 1)
        }
        return bars
    }

    /** The largest of 2, 4, 8, 16 not above [n] (but at least 2). */
    fun snapDown(n: Int): Int = snaps.lastOrNull { it <= n } ?: C.BLEND_MIN_BARS
}
