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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.components.LocalVisualWorkActive
import com.metrolist.shared.ui.components.sliders.rememberWavePhase
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin

// Recorded SquigglySlider spec (UI_MAP §2.8, confirmed against the decomp): 48 dp
// tall, played part sampled every 4 px as y = mid + sin(x / 25 + phase) * amp,
// 4 dp stroke with round caps and joins, straight remaining line, 8 dp radius
// thumb, amplitude tween(600) between 0 and 12 raw px, phase falling 8 rad/s.
private val ObsidianSquigglyTrackHeight = 48.dp
internal val ObsidianSquigglyStrokeWidth = 4.dp
internal const val OBSIDIAN_SQUIGGLY_AMPLITUDE_PX = 12f
private val ObsidianSquigglyThumbRadius = 8.dp
internal const val OBSIDIAN_SQUIGGLY_SAMPLE_STEP_PX = 4f
internal const val OBSIDIAN_SQUIGGLY_WAVELENGTH_PX = 25f

// Obsidian decrements phase by 8 rad/s, so one 2π turn takes 785 ms.
internal const val OBSIDIAN_SQUIGGLY_PHASE_CYCLE_MILLIS = 785L
private const val OBSIDIAN_SQUIGGLY_AMPLITUDE_MILLIS = 600

/** Phase for a 0..1 position in the wave cycle; Obsidian's phase falls, so crests move toward +x. */
internal fun obsidianSquigglyPhase(cycleFraction: Float): Float = -cycleFraction * (2f * PI.toFloat())

/** Amplitude target: full only while playing, visible and with motion enabled. */
internal fun obsidianSquigglyAmplitudeTarget(
    isPlaying: Boolean,
    motionEnabled: Boolean,
    visible: Boolean,
): Float = if (isPlaying && motionEnabled && visible) 1f else 0f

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

/** The squiggly bar draws its wave across the full canvas width, so the marker has no end inset. */
internal const val OBSIDIAN_SQUIGGLY_INSET_PX = 0f

/**
 * Marker span on the squiggly bar, before RTL mirroring, or null when there is no window or it has no width.
 * Same window-to-x mapping as the linear bar, with the squiggly bar's own (zero) inset so the span lines up
 * with the x-range the wave covers.
 */
internal fun obsidianSquigglyMarker(
    window: ClosedFloatingPointRange<Float>?,
    widthPx: Float,
): ObsidianMixMarker? = obsidianMixMarker(window, widthPx, OBSIDIAN_SQUIGGLY_INSET_PX)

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
    mixWindow: ClosedFloatingPointRange<Float>? = null,
    markerColor: Color = color,
) {
    val visible by LocalVisualWorkActive.current.collectAsState()
    val waveFraction by animateFloatAsState(
        targetValue =
            obsidianSquigglyAmplitudeTarget(
                isPlaying = isPlaying,
                motionEnabled = animate,
                visible = visible,
            ),
        animationSpec = if (animate) tween(durationMillis = OBSIDIAN_SQUIGGLY_AMPLITUDE_MILLIS) else snap(),
        label = "ObsidianSquigglyAmplitude",
    )
    // Hold the State without reading it here: phase updates must only request a redraw.
    val phaseFraction = rememberWavePhase(isPlaying && animate && visible, cycleMillis = OBSIDIAN_SQUIGGLY_PHASE_CYCLE_MILLIS)

    val density = LocalDensity.current
    val strokeWidthPx = with(density) { ObsidianSquigglyStrokeWidth.toPx() }
    val thumbRadiusPx = with(density) { ObsidianSquigglyThumbRadius.toPx() }
    val stroke =
        remember(strokeWidthPx) {
            Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        }
    val inactiveColor = color.copy(alpha = color.alpha * (77f / 255f))
    val markerFill = markerColor.copy(alpha = markerColor.alpha * OBSIDIAN_LINEAR_MARKER_ALPHA)
    val wavePath = remember { Path() }

    Canvas(Modifier.fillMaxWidth().height(ObsidianSquigglyTrackHeight)) {
        val fullWidth = size.width
        val midY = center.y
        val rtl = layoutDirection == LayoutDirection.Rtl
        val rawProgress = progress()
        val playedLength = (if (rawProgress.isFinite()) rawProgress else 0f).coerceIn(0f, 1f) * fullWidth
        val playedX = obsidianSquigglySampleX(playedLength, fullWidth, rtl)
        val remainingEnd = if (rtl) 0f else fullWidth

        buildObsidianSquigglyPath(
            path = wavePath,
            playedLengthPx = playedLength,
            fullWidthPx = fullWidth,
            midY = midY,
            amplitudePx = OBSIDIAN_SQUIGGLY_AMPLITUDE_PX * waveFraction,
            phase = obsidianSquigglyPhase(phaseFraction.value),
            rtl = rtl,
        )
        // Mix marker: above the unplayed line, below the played wave. Same look as the linear bar's marker.
        obsidianSquigglyMarker(mixWindow, fullWidth)?.let { marker ->
            val x0 = obsidianLinearMirror(marker.startX, fullWidth, rtl)
            val x1 = obsidianLinearMirror(marker.endX, fullWidth, rtl)
            drawRoundRect(
                color = markerFill,
                topLeft = Offset(min(x0, x1), midY - strokeWidthPx / 2f),
                size = Size(abs(x1 - x0), strokeWidthPx),
                cornerRadius = CornerRadius(strokeWidthPx / 2f),
            )
        }
        if (playedLength > 0f) drawPath(wavePath, color, style = stroke)
        if (remainingEnd != playedX) {
            drawLine(inactiveColor, Offset(playedX, midY), Offset(remainingEnd, midY), strokeWidthPx, StrokeCap.Round)
        }
        if (showThumb) drawCircle(thumbColor, thumbRadiusPx, Offset(playedX, midY))
    }
}
