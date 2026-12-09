/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the blurred glow strokes of the linear progress bar.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.slider

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * Draws the soft parts of the linear bar. One instance per bar: implementations keep reusable paint state.
 * Radii are whole pixels, not dp, as recorded.
 */
internal interface GlowPainter {
    /** One glow stroke from [start] to [end]: [alpha] is the final colour alpha, blended with SCREEN where supported. */
    fun DrawScope.drawGlowPass(
        start: Offset,
        end: Offset,
        color: Color,
        strokePx: Float,
        alpha: Float,
        blurRadiusPx: Int,
    )

    /** Blurred black disc under the thumb. */
    fun DrawScope.drawThumbShadow(
        center: Offset,
        radiusPx: Float,
        alpha: Float,
        blurRadiusPx: Int,
    )
}

/** Android: `Paint` with `BlurMaskFilter` and SCREEN. Desktop and iOS: no glow yet (owner decision Q5). */
internal expect fun createGlowPainter(): GlowPainter

/**
 * Glow without blur: a plain wider stroke at the pass alpha. Used on Android below API 28, where a blur mask
 * does not draw on a hardware canvas, so the bar still brightens instead of showing nothing.
 */
internal fun DrawScope.drawStackedGlowLine(
    start: Offset,
    end: Offset,
    color: Color,
    strokePx: Float,
    alpha: Float,
) {
    drawLine(color.copy(alpha = alpha), start, end, strokePx, StrokeCap.Round)
}
