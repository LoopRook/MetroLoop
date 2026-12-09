/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the blurred glow strokes of the linear progress bar.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.slider

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/** `BlurMaskFilter` is only honoured by hardware-accelerated canvases from API 28. */
internal const val GLOW_BLUR_MIN_SDK = 28

internal actual fun createGlowPainter(): GlowPainter = AndroidGlowPainter()

private class AndroidGlowPainter : GlowPainter {
    private val blurSupported = Build.VERSION.SDK_INT >= GLOW_BLUR_MIN_SDK
    private val filters = HashMap<Int, BlurMaskFilter>()
    private val glowPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }
    private val shadowPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

    // One drag spring sweeps the outer pass radius over about 50 whole pixels (12..24 px blur, x2.5), so the cap sits
    // well above that and the cache is not cleared mid-spring. The cap only guards against unbounded growth.
    private fun filterFor(radiusPx: Int): BlurMaskFilter {
        if (filters.size > MAX_CACHED_FILTERS) filters.clear()
        return filters.getOrPut(radiusPx) { BlurMaskFilter(radiusPx.toFloat(), BlurMaskFilter.Blur.NORMAL) }
    }

    override fun DrawScope.drawGlowPass(
        start: Offset,
        end: Offset,
        color: Color,
        strokePx: Float,
        alpha: Float,
        blurRadiusPx: Int,
    ) {
        if (!blurSupported) {
            drawStackedGlowLine(start, end, color, strokePx, alpha)
            return
        }
        glowPaint.color = color.copy(alpha = alpha).toArgb()
        glowPaint.strokeWidth = strokePx
        glowPaint.maskFilter = filterFor(blurRadiusPx)
        drawIntoCanvas { it.nativeCanvas.drawLine(start.x, start.y, end.x, end.y, glowPaint) }
    }

    override fun DrawScope.drawThumbShadow(
        center: Offset,
        radiusPx: Float,
        alpha: Float,
        blurRadiusPx: Int,
    ) {
        // Without a blur mask a hard black disc would look wrong, so older devices skip the shadow.
        if (!blurSupported) return
        shadowPaint.color = Color.Black.copy(alpha = alpha).toArgb()
        shadowPaint.maskFilter = filterFor(blurRadiusPx)
        drawIntoCanvas { it.nativeCanvas.drawCircle(center.x, center.y, radiusPx, shadowPaint) }
    }

    private companion object {
        const val MAX_CACHED_FILTERS = 128
    }
}
