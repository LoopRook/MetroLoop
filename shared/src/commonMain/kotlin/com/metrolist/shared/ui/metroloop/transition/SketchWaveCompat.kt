// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); platform plumbing for the
// shaders ported in SketchWaveShaderSource.kt / PrismShaderSource.kt.
package com.metrolist.shared.ui.metroloop.transition

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer

/** Soft edge width of the compat wipe, as a fraction of the layer width. */
internal const val SKETCH_COMPAT_FEATHER = 0.14f

/** Alpha the incoming artwork has before the final crossfade. */
internal const val COMPAT_INCOMING_START_ALPHA = 0.85f

/**
 * How much of each layer shows in the no-shader fallback. The incoming layer sits underneath the outgoing one
 * from the start of mode 1, so the wipe never exposes the backdrop between covers.
 *
 * @param outgoingReveal fraction of the outgoing artwork still visible (1 = all). Apply the wipe with
 *   the opposite direction of the session so it leaves along the sweep.
 * @param incomingReveal fraction of the incoming artwork shown (1 = all, no wipe needed).
 * @param incomingAlpha alpha of the incoming layer.
 */
internal data class SketchWaveCompatState(
    val outgoingReveal: Float,
    val incomingReveal: Float,
    val incomingAlpha: Float,
)

/**
 * Maps the same mode and progress the shader uses onto a wipe: mode 1 wipes the outgoing art away over the
 * incoming art, mode 2 holds the incoming art, mode 3 crossfades it to full alpha.
 */
internal fun sketchWaveCompatState(
    mode: Int,
    progress: Float,
): SketchWaveCompatState {
    val p = progress.coerceIn(0f, 1f)
    return when (mode) {
        0 -> SketchWaveCompatState(1f, 0f, COMPAT_INCOMING_START_ALPHA)
        1 -> SketchWaveCompatState(1f - p, 1f, COMPAT_INCOMING_START_ALPHA)
        2 -> SketchWaveCompatState(0f, 1f, COMPAT_INCOMING_START_ALPHA)
        else -> SketchWaveCompatState(0f, 1f, COMPAT_INCOMING_START_ALPHA + (1f - COMPAT_INCOMING_START_ALPHA) * p)
    }
}

/**
 * Where the feathered edge of the wipe lies, in screen fractions of the layer width (may lie outside 0..1).
 * The side flagged by [opaqueOnLeft] is kept, the other side is cleared, and the band between
 * [featherLeft] and [featherRight] fades from the kept side to the cleared side.
 */
internal data class SketchWaveCompatGeometry(
    val featherLeft: Float,
    val featherRight: Float,
    val opaqueOnLeft: Boolean,
) {
    /** Mask opacity at horizontal position [x] (0..1). */
    fun maskAt(x: Float): Float {
        val t = ((x - featherLeft) / (featherRight - featherLeft)).coerceIn(0f, 1f)
        return if (opaqueOnLeft) 1f - t else t
    }
}

/**
 * Pure wipe geometry. Direction +1 reveals from the left, -1 from the right. Progress 0 hides everything,
 * 1 shows everything. The drawing modifier uses only this.
 */
internal fun sketchWaveCompatGeometry(
    progress: Float,
    direction: Int,
    feather: Float = SKETCH_COMPAT_FEATHER,
): SketchWaveCompatGeometry {
    val front = -feather + (1f + feather) * progress.coerceIn(0f, 1f)
    return if (direction >= 0) {
        SketchWaveCompatGeometry(front, front + feather, opaqueOnLeft = true)
    } else {
        SketchWaveCompatGeometry(1f - front - feather, 1f - front, opaqueOnLeft = false)
    }
}

/** Mask opacity (0..1) at horizontal position [x] (0..1) for a wipe at [progress]. */
internal fun sketchWaveCompatMask(
    x: Float,
    progress: Float,
    direction: Int,
    feather: Float = SKETCH_COMPAT_FEATHER,
): Float = sketchWaveCompatGeometry(progress, direction, feather).maskAt(x)

/**
 * Reveals this layer with a feathered horizontal wipe. [progress] is read in the draw phase only.
 * Use it on the incoming artwork (session direction) and the outgoing artwork (opposite direction).
 *
 * One gradient brush is cached per size; each frame only translates it and draws two rects.
 */
internal fun Modifier.sketchWaveCompatReveal(
    progress: () -> Float,
    direction: Int,
    feather: Float = SKETCH_COMPAT_FEATHER,
): Modifier =
    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val w = size.width
            val h = size.height
            val featherPx = feather * w
            val keepFirst = direction >= 0
            val brush =
                Brush.horizontalGradient(
                    colors =
                        if (keepFirst) {
                            listOf(Color.Black, Color.Transparent)
                        } else {
                            listOf(Color.Transparent, Color.Black)
                        },
                    startX = 0f,
                    endX = featherPx,
                )
            onDrawWithContent {
                drawContent()
                val p = progress()
                if (p < 1f && w > 0f) {
                    val g = sketchWaveCompatGeometry(p, direction, feather)
                    val bandSize = Size(featherPx, h)
                    translate(left = g.featherLeft * w) {
                        drawRect(brush = brush, size = bandSize, blendMode = BlendMode.DstIn)
                    }
                    if (g.opaqueOnLeft) {
                        val clearLeft = (g.featherRight * w).coerceIn(0f, w)
                        translate(left = clearLeft) {
                            drawRect(Color.Black, size = Size(w - clearLeft, h), blendMode = BlendMode.Clear)
                        }
                    } else {
                        val clearRight = (g.featherLeft * w).coerceIn(0f, w)
                        drawRect(Color.Black, size = Size(clearRight, h), blendMode = BlendMode.Clear)
                    }
                }
            }
        }
