/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): squiggly progress bar. Re-implemented from
 * recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.slider

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.components.sliders.rememberWavePhase
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin

// Recorded SquigglySlider spec (UI_MAP §2.8): 48 dp tall, played part sampled
// every 4 px as y = mid + sin(x / 25 + phase) * amp, 4 dp stroke with round caps
// and joins, straight remaining line, 8 dp thumb, amplitude tween(600).
private val ObsidianSquigglyTrackHeight = 48.dp
internal val ObsidianSquigglyStrokeWidth = 4.dp
private val ObsidianSquigglyMaxAmplitude = 4.dp
private val ObsidianSquigglyThumbDiameter = 8.dp
internal const val OBSIDIAN_SQUIGGLY_SAMPLE_STEP_PX = 4f
internal const val OBSIDIAN_SQUIGGLY_WAVELENGTH_PX = 25f

// Metrolist's own squiggly wave advances one wavelength every 2.5 s
// (WAVELENGTH_PER_STROKE / PHASE_SPEED_PER_STROKE); reuse that cadence.
private const val OBSIDIAN_SQUIGGLY_PHASE_CYCLE_MILLIS = 2_500L
private const val OBSIDIAN_SQUIGGLY_AMPLITUDE_MILLIS = 600

/** Number of polyline samples along [playedLengthPx], including both ends. */
internal fun obsidianSquigglySampleCount(
    playedLengthPx: Float,
    stepPx: Float = OBSIDIAN_SQUIGGLY_SAMPLE_STEP_PX,
): Int {
    if (playedLengthPx <= 0f || stepPx <= 0f) return 1
    return ceil(playedLengthPx / stepPx).toInt() + 1
}

/** Distance along the played part for sample [index]; the last sample sits exactly on the end. */
internal fun obsidianSquigglySampleOffset(
    index: Int,
    playedLengthPx: Float,
    stepPx: Float = OBSIDIAN_SQUIGGLY_SAMPLE_STEP_PX,
): Float {
    if (playedLengthPx <= 0f || stepPx <= 0f) return 0f
    return min(index * stepPx, playedLengthPx).coerceAtLeast(0f)
}

/** Screen x of a sample. RTL mirrors the same polyline instead of moving the wave. */
internal fun obsidianSquigglySampleX(
    offsetPx: Float,
    fullWidthPx: Float,
    rtl: Boolean,
): Float = if (rtl) fullWidthPx - offsetPx else offsetPx

/** Recorded wave shape; [xPx] and [amplitudePx] are in pixels. */
internal fun obsidianSquigglySampleY(
    xPx: Float,
    midY: Float,
    amplitudePx: Float,
    phase: Float,
): Float = midY + sin(xPx / OBSIDIAN_SQUIGGLY_WAVELENGTH_PX + phase) * amplitudePx

/** Rewrites [path] with the played polyline. The caller owns and reuses the Path. */
internal fun buildObsidianSquigglyPath(
    path: Path,
    playedLengthPx: Float,
    fullWidthPx: Float,
    midY: Float,
    amplitudePx: Float,
    phase: Float,
    rtl: Boolean,
    stepPx: Float = OBSIDIAN_SQUIGGLY_SAMPLE_STEP_PX,
) {
    path.rewind()
    if (playedLengthPx <= 0f) return
    val count = obsidianSquigglySampleCount(playedLengthPx, stepPx)
    for (index in 0 until count) {
        val offset = obsidianSquigglySampleOffset(index, playedLengthPx, stepPx)
        val x = obsidianSquigglySampleX(offset, fullWidthPx, rtl)
        val y = obsidianSquigglySampleY(x, midY, amplitudePx, phase)
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
}

@Composable
internal fun ObsidianSquigglyTrack(
    progress: () -> Float,
    color: Color,
    thumbColor: Color,
    isPlaying: Boolean,
    animate: Boolean,
    showThumb: Boolean,
) {
    val waveFraction by animateFloatAsState(
        targetValue = if (isPlaying && animate) 1f else 0f,
        animationSpec = if (animate) tween(durationMillis = OBSIDIAN_SQUIGGLY_AMPLITUDE_MILLIS) else snap(),
        label = "ObsidianSquigglyAmplitude",
    )
    val phaseFraction by rememberWavePhase(isPlaying && animate, cycleMillis = OBSIDIAN_SQUIGGLY_PHASE_CYCLE_MILLIS)
    val phase = phaseFraction * (2f * PI.toFloat())

    val density = LocalDensity.current
    val strokeWidthPx = with(density) { ObsidianSquigglyStrokeWidth.toPx() }
    val maxAmplitudePx = with(density) { ObsidianSquigglyMaxAmplitude.toPx() }
    val thumbRadiusPx = with(density) { ObsidianSquigglyThumbDiameter.toPx() / 2f }
    val stroke =
        remember(strokeWidthPx) {
            Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        }
    val inactiveColor = color.copy(alpha = color.alpha * (77f / 255f))
    val wavePath = remember { Path() }

    Canvas(Modifier.fillMaxWidth().height(ObsidianSquigglyTrackHeight)) {
        val fullWidth = size.width
        val midY = center.y
        val rtl = layoutDirection == LayoutDirection.Rtl
        val playedLength = (progress().takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f) * fullWidth
        val playedX = obsidianSquigglySampleX(playedLength, fullWidth, rtl)
        val remainingEnd = if (rtl) 0f else fullWidth

        buildObsidianSquigglyPath(
            path = wavePath,
            playedLengthPx = playedLength,
            fullWidthPx = fullWidth,
            midY = midY,
            amplitudePx = maxAmplitudePx * waveFraction,
            phase = phase,
            rtl = rtl,
        )
        if (playedLength > 0f) drawPath(wavePath, color, style = stroke)
        if (remainingEnd != playedX) {
            drawLine(inactiveColor, Offset(playedX, midY), Offset(remainingEnd, midY), strokeWidthPx, StrokeCap.Round)
        }
        if (showThumb) drawCircle(thumbColor, thumbRadiusPx, Offset(playedX, midY))
    }
}
