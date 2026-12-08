// MetroLoop (Metrolist fork), GPL-3.0.
// Visual design derived from Obsidian Music (Varun7009), reimplemented for MetroLoop.
package com.metrolist.shared.ui.obsidian.transition

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer

/** Soft edge width of the compat wipe, as a fraction of the layer width. */
internal const val SKETCH_COMPAT_FEATHER = 0.14f

/** Alpha the incoming artwork has before the final crossfade. */
private const val COMPAT_INCOMING_START_ALPHA = 0.85f

/**
 * How much of each layer shows in the no-shader fallback.
 *
 * @param outgoingReveal fraction of the outgoing artwork still visible (1 = all). Apply the wipe with
 *   the opposite direction of the session so it leaves along the sweep.
 * @param incomingReveal fraction of the incoming artwork revealed (apply with the session direction).
 * @param incomingAlpha alpha of the incoming layer.
 */
internal data class SketchWaveCompatState(
    val outgoingReveal: Float,
    val incomingReveal: Float,
    val incomingAlpha: Float,
)

/**
 * Maps the same mode and progress the shader uses onto a wipe: mode 1 wipes the outgoing art away, mode 2
 * wipes the incoming art in, mode 3 crossfades the incoming art to full alpha.
 */
internal fun sketchWaveCompatState(
    mode: Int,
    progress: Float,
): SketchWaveCompatState {
    val p = progress.coerceIn(0f, 1f)
    return when (mode) {
        0 -> SketchWaveCompatState(1f, 0f, COMPAT_INCOMING_START_ALPHA)
        1 -> SketchWaveCompatState(1f - p, 0f, COMPAT_INCOMING_START_ALPHA)
        2 -> SketchWaveCompatState(0f, p, COMPAT_INCOMING_START_ALPHA)
        else -> SketchWaveCompatState(0f, 1f, COMPAT_INCOMING_START_ALPHA + (1f - COMPAT_INCOMING_START_ALPHA) * p)
    }
}

/**
 * Mask opacity (0..1) at horizontal position [x] (0..1) for a wipe at [progress].
 * Direction +1 reveals from the left, -1 from the right. Progress 0 hides everything, 1 shows everything.
 */
internal fun sketchWaveCompatMask(
    x: Float,
    progress: Float,
    direction: Int,
    feather: Float = SKETCH_COMPAT_FEATHER,
): Float {
    val p = progress.coerceIn(0f, 1f)
    val front = -feather + (1f + feather) * p
    val pos = if (direction >= 0) x else 1f - x
    return (1f - (pos - front) / feather).coerceIn(0f, 1f)
}

/**
 * Reveals this layer with a feathered horizontal wipe. [progress] is read in the draw phase only.
 * Use it on the incoming artwork (session direction) and the outgoing artwork (opposite direction).
 */
internal fun Modifier.sketchWaveCompatReveal(
    progress: () -> Float,
    direction: Int,
    feather: Float = SKETCH_COMPAT_FEATHER,
): Modifier =
    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val p = progress().coerceIn(0f, 1f)
            if (p < 1f) {
                val front = -feather + (1f + feather) * p
                val edgeStart = front.coerceIn(0f, 1f)
                val edgeEnd = (front + feather).coerceIn(0f, 1f)
                val leftToRight = direction >= 0
                val brush =
                    if (leftToRight) {
                        Brush.horizontalGradient(
                            0f to Color.Black,
                            edgeStart to Color.Black,
                            edgeEnd to Color.Transparent,
                            1f to Color.Transparent,
                            startX = 0f,
                            endX = size.width,
                        )
                    } else {
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            1f - edgeEnd to Color.Transparent,
                            1f - edgeStart to Color.Black,
                            1f to Color.Black,
                            startX = 0f,
                            endX = size.width,
                        )
                    }
                drawRect(brush = brush, blendMode = BlendMode.DstIn)
            }
        }
