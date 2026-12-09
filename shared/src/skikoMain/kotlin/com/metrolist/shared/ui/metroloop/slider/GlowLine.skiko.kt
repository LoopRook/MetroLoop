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
import androidx.compose.ui.graphics.drawscope.DrawScope

// Desktop and iOS: no glow yet (owner decision Q5). The bar still draws its track, played line and thumb.
internal actual fun createGlowPainter(): GlowPainter = NoGlowPainter

private object NoGlowPainter : GlowPainter {
    override fun DrawScope.drawGlowPass(
        start: Offset,
        end: Offset,
        color: Color,
        strokePx: Float,
        alpha: Float,
        blurRadiusPx: Int,
    ) = Unit

    override fun DrawScope.drawThumbShadow(
        center: Offset,
        radiusPx: Float,
        alpha: Float,
        blurRadiusPx: Int,
    ) = Unit
}
