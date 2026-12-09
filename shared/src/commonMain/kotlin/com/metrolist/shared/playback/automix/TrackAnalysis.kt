/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. The field set follows the schema recorded from Obsidian Music v3.5.1
 * (track structure times, mix candidates, 0.5 s energy curves). Obsidian fills it with values hashed from
 * the track id; here every value is measured from audio. No Obsidian source is copied.
 */

package com.metrolist.shared.playback.automix

import com.metrolist.shared.playback.automix.analysis.BeatTracker
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

/** Version of the JSON layout. A file with another value is discarded without being decoded. */
const val ANALYSIS_SCHEMA_VERSION = 1

/** Version of the analysis algorithms. Bump it whenever a change would alter results for the same audio. */
const val ANALYZER_VERSION = 4

/**
 * What the analysis core learned about one track. Times are integer milliseconds from the start of the file.
 * Everything is optional in spirit: a track that is too short, silent or aperiodic gets `bpm = 0` and a low
 * confidence, and the planner falls back to timed fades.
 *
 * Unknown values: `contentEndMs == 0` means "no structure was found" (silent or too short), not "the content ends at
 * time 0": check [hasStructure]. `introEndMs` and `outroStartMs` are null when no usable bar grid exists.
 */
@Serializable
data class TrackAnalysis(
    val schema: Int = ANALYSIS_SCHEMA_VERSION,
    val analyzerVersion: Int = ANALYZER_VERSION,
    val trackId: String,
    /** The duration the caller reported (the player's), or the decoded length when none was given. */
    val durationMs: Long,
    /** Tempo in beats per minute, or 0 when no tempo was found. */
    val bpm: Float = 0f,
    /** 0..1: how much the beat grid can be trusted. Obsidian treats values below 0.55 as "not beatmatched". */
    val beatConfidence: Float = 0f,
    val beats: BeatGrid? = null,
    /**
     * Place (0..3) of the beats that start a bar: a beat opens a bar when its ordinal on the beat grid is this modulo four.
     * It is the index of the first such beat when no beat is missing; use [downbeatTimesMs] for the bar starts.
     */
    val downbeatPhase: Int = 0,
    val downbeatConfidence: Float = 0f,
    val phraseBoundariesMs: List<Int> = emptyList(),
    val key: MusicalKey? = null,
    val keyConfidence: Float = 0f,
    val audibleStartMs: Int = 0,
    val contentEndMs: Int = 0,
    val introEndMs: Int? = null,
    val outroStartMs: Int? = null,
    val mixInCandidates: List<MixCandidate> = emptyList(),
    val mixOutCandidates: List<MixCandidate> = emptyList(),
    val energyCurve: EnergyCurve? = null,
    val lowEnergyCurve: EnergyCurve? = null,
    /**
     * Length of audio the analyser actually decoded, in milliseconds; 0 when unknown (an analysis built by hand).
     * Compare it with [durationMs] to see whether the whole track was read.
     */
    val decodedDurationMs: Long = 0L,
    /**
     * False when the analysis must not be trusted or cached: nothing was decoded, or the decode ended more than the
     * tolerance (5 s) before the reported duration. [AnalysisStore] refuses to store such an analysis.
     */
    val complete: Boolean = true,
    /** The components of [beatConfidence] and the downbeat confidence, so a planner can tell why a grid is weak. */
    val confidenceParts: ConfidenceParts = ConfidenceParts(),
) {
    /** True when the structure times (audible start, content end, candidates) mean something. */
    val hasStructure: Boolean get() = contentEndMs > audibleStartMs

    /** True when the decode is known to have ended more than [toleranceMs] before the end of the track. */
    fun isTruncated(toleranceMs: Long = DEFAULT_TOLERANCE_MS): Boolean =
        decodedDurationMs > 0L && decodedDurationMs < durationMs - toleranceMs

    /** Cheap sanity checks on a decoded or hand-built analysis: ascending beats, no negative or inverted times. */
    fun isConsistent(): Boolean {
        if (durationMs < 0L || audibleStartMs < 0 || contentEndMs < 0) return false
        if (contentEndMs != 0 && contentEndMs < audibleStartMs) return false
        val times = beatTimesMs()
        if (times.isNotEmpty() && times[0] < 0) return false
        for (i in 1 until times.size) if (times[i] < times[i - 1]) return false
        return true
    }

    /** Beat times in milliseconds; empty when the track has no grid. */
    fun beatTimesMs(): IntArray = beats?.timesMs() ?: IntArray(0)

    /**
     * Times of the beats that open a bar: the beats whose place on the beat grid is [downbeatPhase] modulo four. The place
     * counts a beat the tracker missed, so one missing beat in the middle of a track does not move the bars after it; a
     * missing beat that would have opened a bar is replaced by its expected time when at most three beats are missing in a
     * row (a longer hole, such as a silent stretch, has no bar starts). Without gaps this is every fourth beat starting at
     * index [downbeatPhase].
     */
    fun downbeatTimesMs(): IntArray {
        val all = beatTimesMs()
        if (all.isEmpty()) return all
        val phase = downbeatPhase.coerceIn(0, BEATS_PER_BAR - 1)
        val ordinals = BeatTracker.ordinals(DoubleArray(all.size) { all[it] / 1000.0 })
        val bars = ArrayList<Int>()
        var next = 0
        var target = phase
        while (target <= ordinals[all.size - 1]) {
            while (next < all.size && ordinals[next] < target) next++
            if (next < all.size && ordinals[next] == target) {
                var end = next
                while (end + 1 < all.size && ordinals[end + 1] == target) end++
                bars += closestToGrid(all, ordinals, next, end, target)
            } else if (next in 1 until all.size && ordinals[next] - ordinals[next - 1] <= MAX_MISSED_RUN) {
                // A beat or two the tracker missed. A longer hole (a silent stretch, a break) gets no invented bars.
                bars += interpolated(all, ordinals, next - 1, next, target)
            }
            target += BEATS_PER_BAR
        }
        return bars.toIntArray()
    }

    // Of several beats given the same place (the tracker found an extra one next to a real one), the one nearest to where
    // the beats on either side put it.
    private fun closestToGrid(
        times: IntArray,
        ordinals: IntArray,
        first: Int,
        last: Int,
        target: Int,
    ): Int {
        if (first == last || first == 0 || last == times.size - 1) return times[first]
        val expected = interpolated(times, ordinals, first - 1, last + 1, target)
        var best = first
        for (i in first..last) if (abs(times[i] - expected) < abs(times[best] - expected)) best = i
        return times[best]
    }

    private fun interpolated(
        times: IntArray,
        ordinals: IntArray,
        before: Int,
        after: Int,
        target: Int,
    ): Int {
        val share = (target - ordinals[before]).toDouble() / (ordinals[after] - ordinals[before])
        return (times[before] + share * (times[after] - times[before])).roundToInt()
    }

    /** True when the analysis carries a beat grid worth planning on. */
    val hasBeatGrid: Boolean get() = bpm > 0f && beats != null

    companion object {
        const val BEATS_PER_BAR = 4

        // Largest distance on the beat grid (in beats) between two detected beats across which a missing bar start is replaced
        // by its expected time: up to three beats missing.
        private const val MAX_MISSED_RUN = 4

        /** How far a decode may fall short of the reported duration before it counts as truncated. */
        const val DEFAULT_TOLERANCE_MS = 5_000L
    }
}

/**
 * The parts of the confidence in a beat grid, each 0..1. `beatConfidence` is the weakest of [tempo], [alignment] and
 * [stability]; [downbeat] is how clearly one bar phase beat the others (about 0 when the bar phase is a guess, as in
 * four-on-the-floor music or in 3/4 time).
 */
@Serializable
data class ConfidenceParts(
    /** How periodic the onset envelope is at the tempo. */
    val tempo: Float = 0f,
    /** How much stronger the beats are than the gaps between them (best of the full-band and the low-band envelope). */
    val alignment: Float = 0f,
    /** How well the beats sit on one regular grid; a single missed beat does not lower it. */
    val stability: Float = 0f,
    val downbeat: Float = 0f,
)

/**
 * Beat times stored as a grid plus small corrections: beat `i` is at `firstMs + round(i * intervalMs) + deviationsMs[i]`.
 * This keeps a 4-minute track to a few hundred bytes of JSON while reproducing every beat to the millisecond.
 * Only [timeMs] and [timesMs] are authoritative: [intervalMs] is a Float, so `firstMs + index * intervalMs` computed by a
 * caller drifts by up to half a millisecond on a long track.
 */
@Serializable
data class BeatGrid(
    val firstMs: Int,
    val intervalMs: Float,
    val deviationsMs: List<Int>,
) {
    val count: Int get() = deviationsMs.size

    fun timeMs(index: Int): Int = firstMs + (index * intervalMs).roundToInt() + deviationsMs[index]

    fun timesMs(): IntArray = IntArray(count) { timeMs(it) }

    companion object {
        /** Encodes ascending beat times. Returns null for fewer than two beats. */
        fun fromTimes(timesMs: IntArray): BeatGrid? {
            if (timesMs.size < 2) return null
            val first = timesMs[0]
            val interval = (timesMs[timesMs.size - 1] - first).toFloat() / (timesMs.size - 1)
            val deviations =
                List(timesMs.size) { i -> timesMs[i] - first - (i * interval).roundToInt() }
            return BeatGrid(first, interval, deviations)
        }
    }
}

/** A detected key: [pitchClass] 0 = C … 11 = B. */
@Serializable
data class MusicalKey(
    val pitchClass: Int,
    val minor: Boolean,
)

@Serializable
enum class MixCandidateType {
    @SerialName("main_drop")
    MAIN_DROP,

    @SerialName("intro_drop")
    INTRO_DROP,

    @SerialName("pickup")
    PICKUP,

    @SerialName("phrase")
    PHRASE,

    @SerialName("outro_start")
    OUTRO_START,

    @SerialName("energy_cliff")
    ENERGY_CLIFF,

    @SerialName("content_end")
    CONTENT_END,
}

/** A place to start (mix-in) or leave (mix-out) a track; [score] runs 0..1. */
@Serializable
data class MixCandidate(
    val timeMs: Int,
    val score: Float,
    val type: MixCandidateType,
)

/**
 * A level curve sampled every [stepMs]. [levels] are per-mille of [scale], the loudest sample of the track,
 * so the curve survives JSON with three digits and the absolute RMS stays recoverable.
 */
@Serializable
data class EnergyCurve(
    val stepMs: Int,
    val scale: Float,
    val levels: List<Int>,
) {
    /** Level 0..1 of sample [index]. */
    fun level(index: Int): Float = levels[index] / LEVEL_RESOLUTION

    /** RMS amplitude of sample [index]. */
    fun rms(index: Int): Float = level(index) * scale

    companion object {
        const val LEVEL_RESOLUTION = 1000f

        /** Quantises raw RMS values; the loudest becomes [scale]. */
        fun fromRms(
            stepMs: Int,
            rms: FloatArray,
        ): EnergyCurve {
            var peak = 0f
            for (v in rms) if (v > peak) peak = v
            val denom = if (peak > 0f) peak else 1f
            return EnergyCurve(
                stepMs,
                peak,
                List(rms.size) { (rms[it] / denom * LEVEL_RESOLUTION).roundToInt().coerceIn(0, LEVEL_RESOLUTION.toInt()) },
            )
        }
    }
}
