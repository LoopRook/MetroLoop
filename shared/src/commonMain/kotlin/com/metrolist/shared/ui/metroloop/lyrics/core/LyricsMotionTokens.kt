/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): easings and durations of the lyric styles.
 * Re-implemented from recorded parameters; no Obsidian source copied. The Fluid and
 * Timeline curves are plain cubic-bezier numbers.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing

/** Easings and durations (milliseconds) shared by the lyric styles. */
object LyricsMotionTokens {
    // Fluid
    val FluidEasing: Easing = CubicBezierEasing(0.41f, 0f, 0.12f, 0.99f)
    const val FLUID_LINE_MS = 400
    const val FLUID_GLOW_MS = 420
    const val FLUID_GLOW_ALPHA = 0.62f
    const val FLUID_GLOW_RADIUS_DP = 6f
    const val FLUID_SCROLL_LEAD_MIN_MS = 350
    const val FLUID_SCROLL_LEAD_MAX_MS = 500
    const val FLUID_STAGGER_STEP = 0.06f
    const val FLUID_STAGGER_STEPS = 3
    const val FLUID_BROWSE_RETURN_MS = 600

    // Kinetic
    val KineticScrollEasing: Easing = CubicBezierEasing(0.28f, 0f, 0.14f, 1f)
    const val KINETIC_SCROLL_LEAD_MIN_MS = 460
    const val KINETIC_SCROLL_LEAD_MAX_MS = 600
    const val KINETIC_SETTLE_MS = 520
    const val KINETIC_STAGGER_STEP = 0.085f
    const val KINETIC_STAGGER_STEPS = 4
    const val KINETIC_ACTIVE_ALPHA_MS = 260
    const val KINETIC_ALPHA_MS = 520
    const val KINETIC_BLUR_MS = 520
    const val KINETIC_RESUME_MS = 4500

    // Timeline
    val TimelineFluidEasing: Easing = CubicBezierEasing(0.32f, 0f, 0.16f, 1f)
    val TimelineDecelEasing: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** How far (0..1) a stagger of [steps] lines delays a line, as a fraction of the scroll time. */
    fun staggerDelayFraction(
        steps: Int,
        maxSteps: Int,
        stepFraction: Float,
    ): Float = steps.coerceIn(0, maxSteps) * stepFraction

    /**
     * The extra vertical offset of a line while a scroll of [delta] px is running, for a line that moves
     * [steps] lines away from the focus. Scrolling by [delta] is done by the list; this is the shift a
     * delayed line has on top of that, so lines far from the focus trail behind and catch up at the end.
     *
     * `delta * (E(t / duration) - E((t - delay) / duration))`, with `t` clamped into the run.
     */
    fun cascadeOffset(
        delta: Float,
        elapsedMs: Float,
        durationMs: Float,
        delayFraction: Float,
        easing: Easing,
    ): Float {
        if (durationMs <= 0f) return 0f
        val now = easing.transform((elapsedMs / durationMs).coerceIn(0f, 1f))
        val delayed = easing.transform(((elapsedMs - delayFraction * durationMs) / durationMs).coerceIn(0f, 1f))
        return delta * (now - delayed)
    }

    /**
     * The whole length of a cascading scroll: the base duration plus the longest delay, so the farthest line
     * has caught up when it ends ([cascadeOffset] is then zero for every line).
     */
    fun cascadeSpanMs(
        durationMs: Float,
        maxSteps: Int,
        stepFraction: Float,
    ): Float = durationMs * (1f + maxSteps * stepFraction)

    /** Fluid scroll lead: the gap to the next line, kept in 350..500 ms. */
    fun fluidScrollLeadMs(gapToNextMs: Long): Int =
        gapToNextMs.coerceIn(FLUID_SCROLL_LEAD_MIN_MS.toLong(), FLUID_SCROLL_LEAD_MAX_MS.toLong()).toInt()

    /** Kinetic scroll lead: the gap to the next block, kept in 460..600 ms. */
    fun kineticScrollLeadMs(gapToNextMs: Long): Int =
        gapToNextMs.coerceIn(KINETIC_SCROLL_LEAD_MIN_MS.toLong(), KINETIC_SCROLL_LEAD_MAX_MS.toLong()).toInt()
}
