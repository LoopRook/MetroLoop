/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): linear glowing progress bar and mix marker.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.slider

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.metrolist.shared.playback.automix.PlannedMixWindow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Recorded linear bar spec (piece 1b spec section 3.1): 48 dp tall canvas, 6 dp end inset, track
// height 3.5 dp idle / 8 dp dragging, thumb radius 0 / 9 dp, glow blur 12 / 24 px, glow alpha 0.4 / 0.8.
internal val MetroLoopLinearBarHeight = 48.dp
internal const val METROLOOP_LINEAR_INSET_DP = 6f
internal const val METROLOOP_LINEAR_TRACK_IDLE_DP = 3.5f
internal const val METROLOOP_LINEAR_TRACK_DRAG_DP = 8f
internal const val METROLOOP_LINEAR_THUMB_DRAG_DP = 9f
internal const val METROLOOP_LINEAR_BLUR_IDLE_PX = 12f
internal const val METROLOOP_LINEAR_BLUR_DRAG_PX = 24f
internal const val METROLOOP_LINEAR_GLOW_ALPHA_IDLE = 0.4f
internal const val METROLOOP_LINEAR_GLOW_ALPHA_DRAG = 0.8f
internal const val METROLOOP_LINEAR_TRACK_ALPHA = 0.15f
internal const val METROLOOP_LINEAR_MARKER_ALPHA = 0.5f

// Springs: track height and thumb use (damping 0.5, stiffness 200); blur and glow alpha use (1.0, 200).
internal const val METROLOOP_LINEAR_BOUNCY_DAMPING = 0.5f
internal const val METROLOOP_LINEAR_SMOOTH_DAMPING = 1f
internal const val METROLOOP_LINEAR_SPRING_STIFFNESS = 200f

// Thumb parts: shadow is black 0.4 blurred 8 px, centred 0.3 r lower with radius 1.2 r; the dot is black 0.15, radius 0.25 r.
internal const val METROLOOP_LINEAR_SHADOW_ALPHA = 0.4f
internal const val METROLOOP_LINEAR_SHADOW_BLUR_PX = 8f
internal const val METROLOOP_LINEAR_SHADOW_OFFSET = 0.3f
internal const val METROLOOP_LINEAR_SHADOW_RADIUS = 1.2f
internal const val METROLOOP_LINEAR_DOT_ALPHA = 0.15f
internal const val METROLOOP_LINEAR_DOT_RADIUS = 0.25f

/** The four animated values of the bar and where each one settles. */
internal data class MetroLoopLinearTargets(
    val trackHeightDp: Float,
    val thumbRadiusDp: Float,
    val blurRadiusPx: Float,
    val glowAlpha: Float,
)

internal fun metroLoopLinearTargets(dragging: Boolean): MetroLoopLinearTargets =
    if (dragging) {
        MetroLoopLinearTargets(
            trackHeightDp = METROLOOP_LINEAR_TRACK_DRAG_DP,
            thumbRadiusDp = METROLOOP_LINEAR_THUMB_DRAG_DP,
            blurRadiusPx = METROLOOP_LINEAR_BLUR_DRAG_PX,
            glowAlpha = METROLOOP_LINEAR_GLOW_ALPHA_DRAG,
        )
    } else {
        MetroLoopLinearTargets(
            trackHeightDp = METROLOOP_LINEAR_TRACK_IDLE_DP,
            thumbRadiusDp = 0f,
            blurRadiusPx = METROLOOP_LINEAR_BLUR_IDLE_PX,
            glowAlpha = METROLOOP_LINEAR_GLOW_ALPHA_IDLE,
        )
    }

/** Width left for the line after the end insets on both sides. */
internal fun metroLoopLinearUsableWidth(
    widthPx: Float,
    insetPx: Float,
): Float = max(widthPx - 2f * insetPx, 0f)

/** Distance from the left edge (before RTL mirroring) of [fraction] of the track. NaN and out-of-range values clamp. */
internal fun metroLoopLinearX(
    fraction: Float,
    widthPx: Float,
    insetPx: Float,
): Float = insetPx + (if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f) * metroLoopLinearUsableWidth(widthPx, insetPx)

/** Mirrors [x] inside [widthPx] for right-to-left layouts. */
internal fun metroLoopLinearMirror(
    x: Float,
    widthPx: Float,
    rtl: Boolean,
): Float = if (rtl) widthPx - x else x

/** The three glow strokes, drawn outer first. */
internal data class MetroLoopGlowPass(
    val strokePx: Float,
    val alpha: Float,
    val blurRadiusPx: Int,
)

// Stroke multipliers of trackHeight, colour alpha multipliers of the glow alpha, blur multipliers of the blur radius.
internal const val METROLOOP_GLOW_OUTER_STROKE = 3f
internal const val METROLOOP_GLOW_MIDDLE_STROKE = 2f
internal const val METROLOOP_GLOW_CORE_STROKE = 1.2f
internal const val METROLOOP_GLOW_OUTER_ALPHA = 0.2f
internal const val METROLOOP_GLOW_MIDDLE_ALPHA = 0.5f
internal const val METROLOOP_GLOW_CORE_ALPHA_IDLE = 0.9f
internal const val METROLOOP_GLOW_CORE_ALPHA_DRAG = 1f
internal const val METROLOOP_GLOW_OUTER_BLUR = 2.5f
internal const val METROLOOP_GLOW_MIDDLE_BLUR = 1f
internal const val METROLOOP_GLOW_CORE_BLUR = 0.3f

/**
 * The glow pass table for the current animated values. The core pass takes its alpha from the drag state
 * (0.9 x glowAlpha idle, 1.0 dragging); the other two scale with [glowAlpha]. Blur radii are in pixels and
 * rounded to whole pixels, with a floor of 1 so a blur filter always has a valid radius.
 */
internal fun metroLoopGlowPasses(
    trackHeightPx: Float,
    blurRadiusPx: Float,
    glowAlpha: Float,
    dragging: Boolean,
): List<MetroLoopGlowPass> =
    listOf(
        MetroLoopGlowPass(
            strokePx = METROLOOP_GLOW_OUTER_STROKE * trackHeightPx,
            alpha = (METROLOOP_GLOW_OUTER_ALPHA * glowAlpha).coerceIn(0f, 1f),
            blurRadiusPx = (METROLOOP_GLOW_OUTER_BLUR * blurRadiusPx).roundToInt().coerceAtLeast(1),
        ),
        MetroLoopGlowPass(
            strokePx = METROLOOP_GLOW_MIDDLE_STROKE * trackHeightPx,
            alpha = (METROLOOP_GLOW_MIDDLE_ALPHA * glowAlpha).coerceIn(0f, 1f),
            blurRadiusPx = (METROLOOP_GLOW_MIDDLE_BLUR * blurRadiusPx).roundToInt().coerceAtLeast(1),
        ),
        MetroLoopGlowPass(
            strokePx = METROLOOP_GLOW_CORE_STROKE * trackHeightPx,
            alpha = (if (dragging) METROLOOP_GLOW_CORE_ALPHA_DRAG else METROLOOP_GLOW_CORE_ALPHA_IDLE * glowAlpha).coerceIn(0f, 1f),
            blurRadiusPx = (METROLOOP_GLOW_CORE_BLUR * blurRadiusPx).roundToInt().coerceAtLeast(1),
        ),
    )

/** Where the mix marker sits, before RTL mirroring. */
internal data class MetroLoopMixMarker(
    val startX: Float,
    val endX: Float,
)

/** Marker span on the track, or null when there is no window or it has no width. */
internal fun metroLoopMixMarker(
    window: ClosedFloatingPointRange<Float>?,
    widthPx: Float,
    insetPx: Float,
): MetroLoopMixMarker? {
    window ?: return null
    val x0 = metroLoopLinearX(window.start, widthPx, insetPx)
    val x1 = metroLoopLinearX(window.endInclusive, widthPx, insetPx)
    return if (x1 > x0) MetroLoopMixMarker(x0, x1) else null
}

/**
 * Turns the absolute-ms window into the slider's 0..1 fractions. Null when there is no window, it belongs to
 * another track, the duration is unknown or the clamped span is empty.
 */
internal fun metroLoopMixWindowFractions(
    window: PlannedMixWindow?,
    currentSongId: String?,
    durationMs: Long,
): ClosedFloatingPointRange<Float>? {
    if (window == null || currentSongId == null || window.trackId != currentSongId || durationMs <= 0L) return null
    val start = (window.startMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f)
    val end = (window.endMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f)
    return if (end > start) start..end else null
}

private fun <T> linearSpec(
    animate: Boolean,
    damping: Float,
): AnimationSpec<T> = if (animate) spring(dampingRatio = damping, stiffness = METROLOOP_LINEAR_SPRING_STIFFNESS) else snap()

@Composable
internal fun MetroLoopLinearTrack(
    progress: () -> Float,
    color: Color,
    thumbColor: Color,
    isDragging: Boolean,
    animate: Boolean,
    showThumb: Boolean,
    mixWindow: ClosedFloatingPointRange<Float>? = null,
    markerColor: Color = color,
) {
    val targets = metroLoopLinearTargets(isDragging)
    // The animated values stay as State and are read in the draw lambda, so a spring frame redraws without recomposing.
    val trackHeightDp =
        animateFloatAsState(
            targetValue = targets.trackHeightDp,
            animationSpec = linearSpec(animate, METROLOOP_LINEAR_BOUNCY_DAMPING),
            label = "MetroLoopLinearTrackHeight",
        )
    val thumbRadiusDp =
        animateFloatAsState(
            targetValue = targets.thumbRadiusDp,
            animationSpec = linearSpec(animate, METROLOOP_LINEAR_BOUNCY_DAMPING),
            label = "MetroLoopLinearThumbRadius",
        )
    val blurRadiusPx =
        animateFloatAsState(
            targetValue = targets.blurRadiusPx,
            animationSpec = linearSpec(animate, METROLOOP_LINEAR_SMOOTH_DAMPING),
            label = "MetroLoopLinearBlur",
        )
    val glowAlpha =
        animateFloatAsState(
            targetValue = targets.glowAlpha,
            animationSpec = linearSpec(animate, METROLOOP_LINEAR_SMOOTH_DAMPING),
            label = "MetroLoopLinearGlowAlpha",
        )
    val glow = remember { createGlowPainter() }
    val trackColor = color.copy(alpha = color.alpha * METROLOOP_LINEAR_TRACK_ALPHA)
    val markerFill = markerColor.copy(alpha = markerColor.alpha * METROLOOP_LINEAR_MARKER_ALPHA)

    Canvas(Modifier.fillMaxWidth().height(MetroLoopLinearBarHeight)) {
        val width = size.width
        val midY = center.y
        val insetPx = METROLOOP_LINEAR_INSET_DP.dp.toPx()
        val rtl = layoutDirection == LayoutDirection.Rtl
        val heightPx = max(trackHeightDp.value, 0f).dp.toPx()
        val startX = metroLoopLinearMirror(insetPx, width, rtl)
        val trackEndX = metroLoopLinearMirror(width - insetPx, width, rtl)
        val rawProgress = progress()
        val playedFraction = if (rawProgress.isFinite()) rawProgress.coerceIn(0f, 1f) else 0f
        val playedX = metroLoopLinearMirror(metroLoopLinearX(playedFraction, width, insetPx), width, rtl)

        // 1. Unplayed track.
        drawLine(trackColor, Offset(startX, midY), Offset(trackEndX, midY), heightPx, StrokeCap.Round)

        // 2. Mix marker: above the track, below the glow and the played line.
        metroLoopMixMarker(mixWindow, width, insetPx)?.let { marker ->
            val x0 = metroLoopLinearMirror(marker.startX, width, rtl)
            val x1 = metroLoopLinearMirror(marker.endX, width, rtl)
            drawRoundRect(
                color = markerFill,
                topLeft = Offset(min(x0, x1), midY - heightPx / 2f),
                size = Size(abs(x1 - x0), heightPx),
                cornerRadius = CornerRadius(heightPx / 2f),
            )
        }

        // 3. Glow, then the played line. Both only once something is played.
        if (playedFraction > 0f) {
            val passes = metroLoopGlowPasses(heightPx, blurRadiusPx.value, glowAlpha.value, isDragging)
            for (pass in passes) {
                with(glow) {
                    drawGlowPass(
                        start = Offset(startX, midY),
                        end = Offset(playedX, midY),
                        color = color,
                        strokePx = pass.strokePx,
                        alpha = color.alpha * pass.alpha,
                        blurRadiusPx = pass.blurRadiusPx,
                    )
                }
            }
            drawLine(color, Offset(startX, midY), Offset(playedX, midY), heightPx, StrokeCap.Round)
        }

        // 4. Thumb, only while it has a radius.
        val thumbRadius = if (showThumb) max(thumbRadiusDp.value, 0f).dp.toPx() else 0f
        if (thumbRadius > 0.01f) {
            with(glow) {
                drawThumbShadow(
                    center = Offset(playedX, midY + METROLOOP_LINEAR_SHADOW_OFFSET * thumbRadius),
                    radiusPx = METROLOOP_LINEAR_SHADOW_RADIUS * thumbRadius,
                    alpha = METROLOOP_LINEAR_SHADOW_ALPHA,
                    blurRadiusPx = METROLOOP_LINEAR_SHADOW_BLUR_PX.roundToInt(),
                )
            }
            drawCircle(thumbColor, thumbRadius, Offset(playedX, midY))
            drawCircle(
                Color.Black.copy(alpha = METROLOOP_LINEAR_DOT_ALPHA),
                METROLOOP_LINEAR_DOT_RADIUS * thumbRadius,
                Offset(playedX, midY),
            )
        }
    }
}
