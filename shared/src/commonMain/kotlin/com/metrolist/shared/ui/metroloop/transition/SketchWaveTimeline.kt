/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Sketch Wave timeline. Re-implemented from
 * recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.transition

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import com.metrolist.shared.ui.metroloop.MetroLoopMotionTokens
import kotlin.math.roundToInt

const val SKETCH_WAVE_DURATION_MS = 2900
const val SKETCH_SWEEP_END_MS = 680
const val SKETCH_RETRACT_END_MS = 1220
const val SKETCH_REVEAL_HOLD_START_MS = 1980
const val SKETCH_REVEAL_END_MS = 2160
const val SKETCH_SETTLE_END_MS = 2810

private const val SKETCH_MAX_ART_ZOOM = 1.032f
private const val SKETCH_REVEAL_START_ZOOM = 1.03f
private const val SKETCH_REVEAL_END_ZOOM = 1.01f
private const val SKETCH_SWEEP_BAND = 0.22f
private const val SKETCH_SETTLE_BAND = 0.2f
private const val SKETCH_SWEEP_GLOW = 0.26f
private const val SKETCH_RETRACT_GLOW = 0.22f
private const val SKETCH_REVEAL_GLOW = 0.28f
const val SKETCH_X_SHIFT_FRACTION = 0.012f
const val SKETCH_REVEAL_X_SHIFT_FRACTION = 0.01f

const val MANUAL_SKIP_ART_WAIT_MAX_MS = 800
const val MANUAL_SKIP_RETRACT_MS = 240
const val MANUAL_SKIP_REMAINDER_FACTOR = 0.72f
const val MANUAL_SKIP_MIN_REMAINDER_MS = 1050

private const val RETARGET_MIN_MS = 110
private const val RETARGET_SWEEP_MS = 320
private const val RETARGET_RETRACT_MS = 280

private val SweepEase = CubicBezierEasing(0.28f, 0f, 0.18f, 1f)
private val SettleEase = FastOutSlowInEasing

// Crossfade progress points and the wall-clock time each maps to.
private val MixPoints = floatArrayOf(0f, 0.24f, 0.48f, 0.72f, 0.77f, 1f)
private val WallPointsMs =
    intArrayOf(
        0,
        SKETCH_SWEEP_END_MS,
        SKETCH_RETRACT_END_MS,
        SKETCH_REVEAL_HOLD_START_MS,
        SKETCH_REVEAL_END_MS,
        SKETCH_WAVE_DURATION_MS,
    )

/** One sampled frame of the Sketch Wave transition. */
data class SketchFrame(
    val mode: Int,
    val artZoom: Float,
    val band: Float,
    val glow: Float,
    val showIncoming: Boolean,
    val xShiftFrac: Float,
    /** Eased progress of the current stage, for the shader's `uProgress`. */
    val progress: Float,
    /** Direction uniform, negated in the sweep stage. */
    val dir: Float,
    /** Automix beat pulse added to the stage glow by the driver. */
    val glowBoost: Float,
)

/** One step of the manual-skip driver: a tween or the wait for incoming art. */
sealed interface ManualSkipStep {
    data class Tween(
        val fromWallMs: Int,
        val toWallMs: Int,
        val durationMs: Int,
    ) : ManualSkipStep

    data class WaitForArt(
        val maxDurationMs: Int,
    ) : ManualSkipStep
}

/**
 * Obsidian's manual-skip driver: fast-forward the two opening stages, wait up
 * to [MANUAL_SKIP_ART_WAIT_MAX_MS] for the incoming artwork, then play the
 * remainder. Crossfade/automix keeps using [mixToWallMs].
 */
val ManualSkipProfile: List<ManualSkipStep> =
    listOf(
        ManualSkipStep.Tween(0, SKETCH_SWEEP_END_MS, MetroLoopMotionTokens.SCREEN_EXIT_MS),
        ManualSkipStep.Tween(SKETCH_SWEEP_END_MS, SKETCH_RETRACT_END_MS, MANUAL_SKIP_RETRACT_MS),
        ManualSkipStep.WaitForArt(MANUAL_SKIP_ART_WAIT_MAX_MS),
        ManualSkipStep.Tween(SKETCH_RETRACT_END_MS, SKETCH_WAVE_DURATION_MS, manualSkipRemainderMs()),
    )

/**
 * Frame at [elapsedMs] of a 2900 ms Sketch Wave session. [dir] is +1 for next
 * and -1 for previous. [glowBoost] is the automix beat pulse the driver adds to
 * the stage glow.
 *
 * Modes: 0 sweep on the old art (0-680), 1 retract (680-1220), 2 reveal on the
 * incoming art (1220-2160, with the reveal tween ending at 1980), 3 settle
 * (2160-2900, zoom done at 2810).
 */
fun frameAt(
    elapsedMs: Int,
    dir: Int,
    glowBoost: Float = 0f,
): SketchFrame {
    if (elapsedMs >= SKETCH_WAVE_DURATION_MS) {
        return settledFrame()
    }
    val ms = elapsedMs.coerceAtLeast(0)
    val dirSign = if (dir < 0) -1f else 1f
    val mode =
        when {
            ms < SKETCH_SWEEP_END_MS -> 0
            ms < SKETCH_RETRACT_END_MS -> 1
            ms < SKETCH_REVEAL_END_MS -> 2
            else -> 3
        }
    val zoom =
        when (mode) {
            0 -> lerp(1f, SKETCH_MAX_ART_ZOOM, SweepEase.transform(sweepPhase(ms)))
            1 -> SKETCH_MAX_ART_ZOOM
            2 -> lerp(SKETCH_REVEAL_START_ZOOM, SKETCH_REVEAL_END_ZOOM, SweepEase.transform(revealPhase(ms)))
            else -> lerp(SKETCH_REVEAL_END_ZOOM, 1f, SettleEase.transform(settlePhase(ms)))
        }
    val band = if (mode == 3) SKETCH_SETTLE_BAND else SKETCH_SWEEP_BAND
    val baseGlow =
        when (mode) {
            0 -> SKETCH_SWEEP_GLOW
            1 -> SKETCH_RETRACT_GLOW
            2 -> SKETCH_REVEAL_GLOW
            else -> 0f
        }
    return SketchFrame(
        mode = mode,
        artZoom = zoom,
        band = band,
        glow = if (mode == 3) 0f else baseGlow + glowBoost,
        showIncoming = ms >= SKETCH_RETRACT_END_MS,
        xShiftFrac = xShiftAt(ms, mode, dirSign),
        progress = stageProgressAt(ms, mode),
        dir = if (mode == 0) -dirSign else dirSign,
        glowBoost = glowBoost,
    )
}

/** The neutral frame shown once the 2900 ms session has finished. */
fun settledFrame(): SketchFrame =
    SketchFrame(
        mode = 3,
        artZoom = 1f,
        band = SKETCH_SETTLE_BAND,
        glow = 0f,
        showIncoming = true,
        xShiftFrac = 0f,
        progress = 1f,
        dir = 0f,
        glowBoost = 0f,
    )

/**
 * Maps a crossfade/automix progress (0..1) to wall-clock time for the same
 * timeline: 0..0.24 -> 0..680, 0.24..0.48 -> 680..1220, 0.48..0.72 ->
 * 1220..1980, 0.72..0.77 -> 1980..2160 (the hold segment), 0.77..1 ->
 * 2160..2900.
 */
fun mixToWallMs(mix: Float): Int {
    if (mix.isNaN()) {
        return 0
    }
    val clamped = mix.coerceIn(0f, 1f)
    for (index in 0 until MixPoints.lastIndex) {
        val startMix = MixPoints[index]
        val endMix = MixPoints[index + 1]
        if (clamped <= endMix) {
            val fraction = if (endMix > startMix) (clamped - startMix) / (endMix - startMix) else 0f
            val startMs = WallPointsMs[index].toFloat()
            val endMs = WallPointsMs[index + 1].toFloat()
            return lerp(startMs, endMs, fraction).roundToInt()
        }
    }
    return SKETCH_WAVE_DURATION_MS
}

/**
 * Plan for a skip that lands while a session is running. The driver eases wall
 * time to [targetWallMs] over [durationMs]; when [restart] is true it starts a
 * fresh session from 0 instead. Inside the sweep and retract the fast-forward
 * lasts 110-320 ms and 110-280 ms respectively; once the incoming art is
 * visible the driver restarts with the previous incoming slot as the outgoing
 * one.
 */
data class RetargetPlan(
    val targetWallMs: Int,
    val durationMs: Int,
    val restart: Boolean = false,
)

fun retarget(elapsedMs: Int): RetargetPlan {
    val ms = elapsedMs.coerceIn(0, SKETCH_WAVE_DURATION_MS)
    if (ms >= SKETCH_RETRACT_END_MS) {
        return RetargetPlan(targetWallMs = 0, durationMs = 0, restart = true)
    }
    if (ms >= SKETCH_SWEEP_END_MS) {
        val span = SKETCH_RETRACT_END_MS - SKETCH_SWEEP_END_MS
        val remaining = (SKETCH_RETRACT_END_MS - ms).toFloat() / span
        val duration = (remaining * RETARGET_RETRACT_MS).roundToInt().coerceIn(RETARGET_MIN_MS, RETARGET_RETRACT_MS)
        return RetargetPlan(SKETCH_RETRACT_END_MS, duration)
    }
    val remaining = (SKETCH_SWEEP_END_MS - ms).toFloat() / SKETCH_SWEEP_END_MS
    val duration = (remaining * RETARGET_SWEEP_MS).roundToInt().coerceIn(RETARGET_MIN_MS, RETARGET_SWEEP_MS)
    return RetargetPlan(SKETCH_SWEEP_END_MS, duration)
}

private fun manualSkipRemainderMs(): Int {
    val remainingWallMs = (SKETCH_WAVE_DURATION_MS - SKETCH_RETRACT_END_MS).toFloat()
    return (remainingWallMs * MANUAL_SKIP_REMAINDER_FACTOR).roundToInt().coerceAtLeast(MANUAL_SKIP_MIN_REMAINDER_MS)
}

private fun stageProgressAt(
    ms: Int,
    mode: Int,
): Float =
    when (mode) {
        0 -> SweepEase.transform(sweepPhase(ms))
        1 -> SweepEase.transform(retractPhase(ms))
        2 -> SweepEase.transform(revealPhase(ms))
        else -> SettleEase.transform(settlePhase(ms))
    }

private fun xShiftAt(
    ms: Int,
    mode: Int,
    dirSign: Float,
): Float =
    when (mode) {
        0 -> -dirSign * SKETCH_X_SHIFT_FRACTION * SweepEase.transform(sweepPhase(ms))
        1 -> -dirSign * SKETCH_X_SHIFT_FRACTION
        2 -> dirSign * SKETCH_REVEAL_X_SHIFT_FRACTION * (1f - SweepEase.transform(revealPhase(ms)))
        else -> 0f
    }

private fun sweepPhase(ms: Int): Float = (ms.toFloat() / SKETCH_SWEEP_END_MS).coerceIn(0f, 1f)

private fun retractPhase(ms: Int): Float {
    val span = (SKETCH_RETRACT_END_MS - SKETCH_SWEEP_END_MS).toFloat()
    return ((ms - SKETCH_SWEEP_END_MS).toFloat() / span).coerceIn(0f, 1f)
}

private fun revealPhase(ms: Int): Float {
    val span = (SKETCH_REVEAL_HOLD_START_MS - SKETCH_RETRACT_END_MS).toFloat()
    return ((ms - SKETCH_RETRACT_END_MS).toFloat() / span).coerceIn(0f, 1f)
}

private fun settlePhase(ms: Int): Float {
    val span = (SKETCH_SETTLE_END_MS - SKETCH_REVEAL_END_MS).toFloat()
    return ((ms - SKETCH_REVEAL_END_MS).toFloat() / span).coerceIn(0f, 1f)
}

private fun lerp(
    start: Float,
    stop: Float,
    fraction: Float,
): Float = start + (stop - start) * fraction
