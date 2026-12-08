/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Sketch Wave timeline. Re-implemented from
 * recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.transition

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import kotlin.math.roundToInt

const val SKETCH_WAVE_DURATION_MS = 2900
const val SKETCH_SWEEP_END_MS = 680
const val SKETCH_RETRACT_END_MS = 1220
const val SKETCH_REVEAL_HOLD_START_MS = 1980
const val SKETCH_REVEAL_END_MS = 2160

private const val SKETCH_MAX_ART_ZOOM = 1.032f
private const val SKETCH_REVEAL_END_ZOOM = 1.01f
private const val SKETCH_SWEEP_BAND = 0.22f
private const val SKETCH_SETTLE_BAND = 0.2f
private const val SKETCH_SWEEP_GLOW = 0.26f
private const val SKETCH_RETRACT_GLOW = 0.22f
private const val SKETCH_REVEAL_GLOW = 0.28f
const val SKETCH_X_SHIFT_FRACTION = 0.012f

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
)

/**
 * Frame at [elapsedMs] of a 2900 ms Sketch Wave session. [dir] is +1 for next
 * and -1 for previous; it only flips the horizontal art shift.
 *
 * Modes: 0 sweep on the old art (0-680), 1 retract (680-1220), 2 reveal on the
 * incoming art (1220-2160, with the zoom hold at 1980-2160), 3 settle
 * (2160-2900).
 */
fun frameAt(
    elapsedMs: Int,
    dir: Int,
): SketchFrame {
    if (elapsedMs >= SKETCH_WAVE_DURATION_MS) {
        return settledFrame()
    }
    val ms = elapsedMs.coerceAtLeast(0)
    val mode =
        when {
            ms < SKETCH_SWEEP_END_MS -> 0
            ms < SKETCH_RETRACT_END_MS -> 1
            ms < SKETCH_REVEAL_END_MS -> 2
            else -> 3
        }
    val zoom =
        when {
            ms < SKETCH_SWEEP_END_MS -> sweepZoomAt(ms)
            ms < SKETCH_RETRACT_END_MS -> SKETCH_MAX_ART_ZOOM
            ms < SKETCH_REVEAL_HOLD_START_MS -> revealZoomAt(ms)
            ms < SKETCH_REVEAL_END_MS -> SKETCH_REVEAL_END_ZOOM
            else -> settleZoomAt(ms)
        }
    val band = if (mode == 3) SKETCH_SETTLE_BAND else SKETCH_SWEEP_BAND
    val glow =
        when (mode) {
            0 -> SKETCH_SWEEP_GLOW
            1 -> SKETCH_RETRACT_GLOW
            2 -> SKETCH_REVEAL_GLOW
            else -> 0f
        }
    val settleProgress = if (mode == 3) settleProgressAt(ms) else 0f
    val shiftSign = if (dir < 0) -1f else 1f
    return SketchFrame(
        mode = mode,
        artZoom = zoom,
        band = band,
        glow = glow,
        showIncoming = ms >= SKETCH_RETRACT_END_MS,
        // The lateral shift fades out during the settle so the final art is centred.
        xShiftFrac = shiftSign * SKETCH_X_SHIFT_FRACTION * (1f - settleProgress),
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
    )

/**
 * Maps a crossfade/automix progress (0..1) to wall-clock time for the same
 * timeline: 0..0.24 -> 0..680, 0.24..0.48 -> 680..1220, 0.48..0.72 ->
 * 1220..1980, 0.72..0.77 -> 1980..2160 (the hold segment), 0.77..1 ->
 * 2160..2900.
 */
fun mixToWallMs(mix: Float): Int {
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
 * Elapsed time to resume from when a new skip lands during a running session.
 * The sweep over the outgoing art (stage 1) is never replayed: a session that is
 * still inside it advances to the retract boundary, and a later session keeps
 * its time. The result is never below 680 ms and never moves backwards.
 */
fun retarget(elapsedMs: Int): Int = elapsedMs.coerceAtLeast(SKETCH_SWEEP_END_MS)

private fun sweepZoomAt(ms: Int): Float = lerp(1f, SKETCH_MAX_ART_ZOOM, SweepEase.transform(ms.toFloat() / SKETCH_SWEEP_END_MS))

private fun revealZoomAt(ms: Int): Float {
    val fraction =
        (ms - SKETCH_RETRACT_END_MS).toFloat() /
            (SKETCH_REVEAL_HOLD_START_MS - SKETCH_RETRACT_END_MS)
    return lerp(SKETCH_MAX_ART_ZOOM, SKETCH_REVEAL_END_ZOOM, SweepEase.transform(fraction))
}

private fun settleProgressAt(ms: Int): Float {
    val fraction =
        (ms - SKETCH_REVEAL_END_MS).toFloat() /
            (SKETCH_WAVE_DURATION_MS - SKETCH_REVEAL_END_MS)
    return SettleEase.transform(fraction)
}

private fun settleZoomAt(ms: Int): Float = lerp(SKETCH_REVEAL_END_ZOOM, 1f, settleProgressAt(ms))

private fun lerp(
    start: Float,
    stop: Float,
    fraction: Float,
): Float = start + (stop - start) * fraction
