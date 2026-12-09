/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. The field set follows the plan object recorded from Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): start, end, incoming cue, fade length, reason, marker flag. The gain curve is
 * the textbook equal-power pair (sin and cos) with the recorded FILTER exponents. No Obsidian source is copied.
 */

package com.metrolist.shared.playback.automix

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What kind of transition the engine should run. */
enum class PlanStyle {
    /** An overlap built from the analysis of both tracks. */
    MIX,

    /** An overlap of a fixed, timed length: no analysis was usable, or the user turned analysis off. */
    TIMED,

    /** An equal-power overlap for live, podcast and similar material. */
    EQUAL_POWER,

    /** No overlap: the next item starts when this one ends (same album, repeat-one, or the same song twice). */
    GAPLESS,

    /** There is nothing to plan (no duration). */
    BLOCKED,
}

/**
 * Shape of the two fader curves over mix progress `p` in 0..1: incoming `sin(p^rise * pi/2)`, outgoing
 * `cos(p^fall * pi/2)`. Exponents of 1 give plain equal power. Phase A has no filters, so the shapes alone carry
 * the character of the transition.
 */
data class GainCurve(
    val riseShape: Float = 1f,
    val fallShape: Float = 1f,
) {
    fun incoming(progress: Float): Float = sin(shaped(progress, riseShape) * HALF_PI).toFloat().coerceIn(0f, 1f)

    fun outgoing(progress: Float): Float = cos(shaped(progress, fallShape) * HALF_PI).toFloat().coerceIn(0f, 1f)

    /** Gain trim for the pair: 1 while the sum stays at or below 1, else 1/sqrt(sum), which keeps the loudness level. */
    fun headroom(
        incomingGain: Float,
        outgoingGain: Float,
    ): Float {
        val sum = incomingGain + outgoingGain
        return if (sum <= 1f) 1f else (1.0 / sqrt(sum.toDouble())).toFloat()
    }

    private fun shaped(
        progress: Float,
        shape: Float,
    ): Double = progress.coerceIn(0f, 1f).toDouble().pow(shape.toDouble())

    companion object {
        private const val HALF_PI = PI / 2

        /** Plain equal power. */
        val EQUAL_POWER = GainCurve(1f, 1f)

        /** The curve the plan uses for a mix in phase A. */
        val FILTER = GainCurve(PlannerConstants.FILTER_RISE_SHAPE, PlannerConstants.FILTER_FALL_SHAPE)
    }
}

/**
 * The outcome of planning one transition from the current track into the next. All times are absolute
 * milliseconds. The outgoing track fades over `[transitionStartMs, transitionEndMs]` (so
 * `fadeDurationMs == transitionEndMs - transitionStartMs` for every overlap), and the incoming track starts playing at
 * [incomingCueMs] of its own timeline when the window opens. A [GAPLESS][PlanStyle.GAPLESS] plan has no overlap: the
 * window is empty at the end of the track.
 */
data class AutomixPlan(
    /** Id of the track this plan leaves; the mix window belongs to it. */
    val trackId: String,
    /** True when the position is inside the window, so the engine should begin the transition now. */
    val shouldStart: Boolean,
    val transitionStartMs: Long,
    val transitionEndMs: Long,
    val incomingCueMs: Long,
    val fadeDurationMs: Long,
    val gainCurve: GainCurve = GainCurve.FILTER,
    val style: PlanStyle = PlanStyle.MIX,
    /** Machine-readable cause, for the log and the marker: `smart-duration`, `automix-planned`, `same-album-gapless`... */
    val reason: String,
    /** True for no plan at all; the engine must fall back to its ordinary behaviour. */
    val blocked: Boolean = false,
    /** Whether the progress bar should draw the window. */
    val markerVisible: Boolean = true,
    /** True when the two tracks really overlap. False for gapless and blocked plans. */
    val isRealMix: Boolean = true,
) {
    val isGapless: Boolean get() = style == PlanStyle.GAPLESS

    companion object {
        fun blocked(
            trackId: String,
            reason: String,
        ): AutomixPlan =
            AutomixPlan(
                trackId = trackId,
                shouldStart = false,
                transitionStartMs = 0L,
                transitionEndMs = 0L,
                incomingCueMs = 0L,
                fadeDurationMs = 0L,
                gainCurve = GainCurve.EQUAL_POWER,
                style = PlanStyle.BLOCKED,
                reason = reason,
                blocked = true,
                markerVisible = false,
                isRealMix = false,
            )
    }
}

/**
 * The marker's view of a plan, or null when there is nothing to draw: the plan is blocked, gapless, or has its
 * marker switched off.
 */
fun AutomixPlan.toPlannedMixWindow(): PlannedMixWindow? {
    if (blocked || isGapless || !markerVisible || transitionEndMs <= transitionStartMs) return null
    return PlannedMixWindow(
        trackId = trackId,
        startMs = transitionStartMs,
        endMs = transitionEndMs,
        incomingCueMs = incomingCueMs,
        isRealMix = isRealMix,
        reason = reason,
    )
}
