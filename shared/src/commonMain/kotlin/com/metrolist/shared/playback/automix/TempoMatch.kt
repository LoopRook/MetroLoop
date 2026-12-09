/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Automix phase B, the tempo policy. The three tiers and their reasons follow the
 * policy recorded from Obsidian Music v3.5.1 by Varun (github.com/Varun7009) in plans/piece3-automix.md section 1.3
 * ("Tier policy"): tempo range, confidence floors and octave folding. The rate rules are ours and stricter: the incoming track
 * only ever speeds up, within 1.0 to 1.1. No Obsidian source is copied; everything here is pure and runs in the JVM tests.
 */

package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import com.metrolist.shared.playback.automix.PlannerConstants as C

/** How far a pair of tracks can be tempo matched. */
enum class MatchTier {
    /** Both beat grids are trusted and the tempos meet inside the rate window: the incoming track is sped up and phase locked. */
    BEATMATCHED,

    /** The pair is mixed on its analysis as in phase A, with no rate change and no phase lock. */
    DJ_ASSISTED,

    /** No usable beat on one side or both: a plain Automix blend. */
    PLAIN_CROSSFADE,
}

/**
 * The tempo decision for one pair, kept on the plan. Only [MatchTier.BEATMATCHED] changes how the mix is played; the other
 * two tiers are reported for the log (and the tests), with [incomingRate] 1.
 */
data class MixMatch(
    val tier: MatchTier,
    /** Speed of the incoming track relative to the user's own playback speed: 1.0 to 1.1, never below 1. */
    val incomingRate: Float = 1f,
    /** Tempo of the outgoing track in BPM (from its beat grid), 0 when unknown. */
    val outgoingBpm: Double = 0.0,
    /** Tempo of the incoming track in BPM after octave folding, before the rate, 0 when unknown. */
    val incomingBpm: Double = 0.0,
    /** The incoming tempo was folded by this octave factor (0.5, 1 or 2) to meet the outgoing one. */
    val octave: Double = 1.0,
    /** Beat period of the outgoing track in ms (media time), the grid the phase lock compares on. */
    val beatMs: Double = 0.0,
    /** Bars of four beats in a long blend (8 or 16), 0 for an ordinary-length mix. */
    val longBlendBars: Int = 0,
    val reason: String = "",
) {
    val isMatched: Boolean get() = tier == MatchTier.BEATMATCHED
}

/** Outcome of [TempoMatcher.decide] for two analyses. */
data class TempoDecision(
    val tier: MatchTier,
    val rate: Float,
    val octave: Double,
    val outgoingBpm: Double,
    val incomingBpm: Double,
    val reason: String,
)

object TempoMatcher {
    const val REASON_MATCHED = "tempo-matched"
    const val REASON_SAME_TEMPO = "tempo-same"
    const val REASON_BPM_RANGE = "bpm-out-of-range"
    const val REASON_NO_GRID = "no-beat-grid"
    const val REASON_NO_BEAT = "no-beat"
    const val REASON_CONFIDENCE = "beat-confidence"
    const val REASON_DISTANCE = "tempo-distance"
    const val REASON_INCOMING_FASTER = "incoming-faster"
    const val REASON_SHORT_GRID = "short-beat-grid"

    /** Float noise in a tempo read from a grid must not tip a 10.0% pair over the limit; the rate itself is clamped to it. */
    private const val RATE_TOLERANCE = 0.001

    /** Tempo of [a] from its beat grid (more precise than the rounded `bpm` field), or `bpm`, or 0. */
    fun tempoBpm(a: TrackAnalysis): Double {
        val grid = a.beats
        if (grid != null && grid.intervalMs > 0f) return 60_000.0 / grid.intervalMs
        return a.bpm.toDouble()
    }

    /**
     * Decides how far the pair can be tempo matched. Octave folding is part of the decision: an analyser can report twice or
     * half the tempo of a song (the same song read 145 from one codec and 72.5 from another), so the incoming tempo is tried
     * at 0.5, 1 and 2 times its reported value and the one whose rate lands closest to 1 wins. The rate is the outgoing tempo
     * over the (folded) incoming tempo, so the incoming track is the one that moves, and only ever upward: a rate under 1
     * (the incoming track is the faster one) is not matched, because nothing here slows a track down.
     */
    fun decide(
        out: TrackAnalysis,
        inc: TrackAnalysis,
    ): TempoDecision {
        val outBpm = tempoBpm(out)
        val incBpm = tempoBpm(inc)

        fun result(
            tier: MatchTier,
            reason: String,
            rate: Double = 1.0,
            octave: Double = 1.0,
            incFolded: Double = incBpm,
        ) = TempoDecision(tier, rate.toFloat(), octave, outBpm, incFolded, reason)

        if (outBpm !in C.MATCH_MIN_BPM..C.MATCH_MAX_BPM || incBpm !in C.MATCH_MIN_BPM..C.MATCH_MAX_BPM) {
            return result(MatchTier.PLAIN_CROSSFADE, REASON_BPM_RANGE)
        }
        if (!out.hasBeatGrid || !inc.hasBeatGrid) return result(MatchTier.PLAIN_CROSSFADE, REASON_NO_GRID)
        if (out.beatConfidence < C.MATCH_NO_BEAT_CONFIDENCE && inc.beatConfidence < C.MATCH_NO_BEAT_CONFIDENCE) {
            return result(MatchTier.PLAIN_CROSSFADE, REASON_NO_BEAT)
        }
        if (out.beatConfidence < C.MATCH_MIN_BEAT_CONFIDENCE || inc.beatConfidence < C.MATCH_MIN_BEAT_CONFIDENCE) {
            return result(MatchTier.DJ_ASSISTED, REASON_CONFIDENCE)
        }
        if ((out.beats?.count ?: 0) < C.MATCH_MIN_BEATS || (inc.beats?.count ?: 0) < C.MATCH_MIN_BEATS) {
            return result(MatchTier.DJ_ASSISTED, REASON_SHORT_GRID)
        }

        // The candidate whose rate is closest to 1 (on a log scale, so 0.9 and 1.11 weigh the same).
        val octaves = doubleArrayOf(1.0, 0.5, 2.0)
        var best = octaves[0]
        for (o in octaves) if (abs(ln(outBpm / (incBpm * o))) < abs(ln(outBpm / (incBpm * best)))) best = o
        val folded = incBpm * best
        val rate = outBpm / folded
        return when {
            rate > C.MATCH_MAX_RATE + RATE_TOLERANCE -> result(MatchTier.DJ_ASSISTED, REASON_DISTANCE, 1.0, best, folded)
            rate < 1.0 - C.MATCH_NEUTRAL_BAND -> result(MatchTier.DJ_ASSISTED, REASON_INCOMING_FASTER, 1.0, best, folded)
            rate < 1.0 -> result(MatchTier.BEATMATCHED, REASON_SAME_TEMPO, 1.0, best, folded)
            rate - 1.0 <= C.MATCH_NEUTRAL_BAND -> result(MatchTier.BEATMATCHED, REASON_SAME_TEMPO, 1.0, best, folded)
            else -> result(MatchTier.BEATMATCHED, REASON_MATCHED, min(rate, C.MATCH_MAX_RATE), best, folded)
        }
    }
}
