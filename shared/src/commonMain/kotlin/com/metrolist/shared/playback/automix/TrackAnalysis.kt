/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. The field set follows the schema recorded from Obsidian Music v3.5.1
 * (track structure times, mix candidates, 0.5 s energy curves). Obsidian fills it with values hashed from
 * the track id; here every value is measured from audio. No Obsidian source is copied.
 */

package com.metrolist.shared.playback.automix

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** Version of the JSON layout. A file with another value is discarded without being decoded. */
const val ANALYSIS_SCHEMA_VERSION = 1

/** Version of the analysis algorithms. Bump it whenever a change would alter results for the same audio. */
const val ANALYZER_VERSION = 1

/**
 * What the analysis core learned about one track. Times are integer milliseconds from the start of the file.
 * Everything is optional in spirit: a track that is too short, silent or aperiodic gets `bpm = 0` and a low
 * confidence, and the planner falls back to timed fades.
 */
@Serializable
data class TrackAnalysis(
    val schema: Int = ANALYSIS_SCHEMA_VERSION,
    val analyzerVersion: Int = ANALYZER_VERSION,
    val trackId: String,
    val durationMs: Long,
    /** Tempo in beats per minute, or 0 when no tempo was found. */
    val bpm: Float = 0f,
    /** 0..1: how much the beat grid can be trusted. Obsidian treats values below 0.55 as "not beatmatched". */
    val beatConfidence: Float = 0f,
    val beats: BeatGrid? = null,
    /** Index (0..3) in [beats] of the first beat that starts a bar. */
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
) {
    /** Beat times in milliseconds; empty when the track has no grid. */
    fun beatTimesMs(): IntArray = beats?.timesMs() ?: IntArray(0)

    /** Times of the beats that open a bar (every fourth beat starting at [downbeatPhase]). */
    fun downbeatTimesMs(): IntArray {
        val all = beatTimesMs()
        if (all.isEmpty()) return all
        val phase = downbeatPhase.coerceIn(0, BEATS_PER_BAR - 1)
        if (phase >= all.size) return IntArray(0)
        return IntArray((all.size - phase + BEATS_PER_BAR - 1) / BEATS_PER_BAR) { all[phase + it * BEATS_PER_BAR] }
    }

    /** True when the analysis carries a beat grid worth planning on. */
    val hasBeatGrid: Boolean get() = bpm > 0f && beats != null

    companion object {
        const val BEATS_PER_BAR = 4
    }
}

/**
 * Beat times stored as a grid plus small corrections: beat `i` is at `firstMs + round(i * intervalMs) + deviationsMs[i]`.
 * This keeps a 4-minute track to a few hundred bytes of JSON while reproducing every beat to the millisecond.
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
