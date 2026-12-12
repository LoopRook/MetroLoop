/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: style B's one background for the whole page (the round 9 ".St .mus" gradient). It is drawn once, in page
 * coordinates, so it scrolls with the scenes, and ends in the deep colour for the rest of the page.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import com.metrolist.shared.ui.metroloop.home.HomeLook

// Design units, from measurements section 1.
private const val WALL_END = 456f
private const val FLOOR_AT = 588f
private const val DEEP_AT = 760f
private const val GLOW_X = 196f
private const val GLOW_Y = 277f
private const val GLOW_RX = 470f
private const val GLOW_RY = 429f
private const val GLOW_STOP = 0.72f
private const val SIDE_X = 164.6f
private const val SIDE_Y = 904f
private const val SIDE_RX = 470f
private const val SIDE_RY = 354f
private const val SIDE_STOP = 0.76f

/** Draws the page background behind everything that follows; [scale] is [HomeBMetrics.scale] times the density. */
fun Modifier.homeBBackground(
    look: HomeLook,
    scale: Float,
): Modifier =
    drawBehind {
        drawRect(look.deep)
        val gradientEnd = DEEP_AT * scale
        drawRect(
            brush =
                Brush.verticalGradient(
                    0f to look.background,
                    WALL_END / DEEP_AT to look.background,
                    FLOOR_AT / DEEP_AT to look.floor,
                    1f to look.deep,
                    startY = 0f,
                    endY = gradientEnd,
                ),
            size = Size(size.width, gradientEnd),
        )
        // The second glow is listed below the first in the mockup, so it is painted first.
        ellipseGlow(look.background, SIDE_X * scale, SIDE_Y * scale, SIDE_RX * scale, SIDE_RY * scale, SIDE_STOP)
        ellipseGlow(look.wallLight, GLOW_X * scale, GLOW_Y * scale, GLOW_RX * scale, GLOW_RY * scale, GLOW_STOP)
    }

/** An elliptical glow: [color] at the centre fading to nothing at [stop] of the radii. */
internal fun DrawScope.ellipseGlow(
    color: Color,
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    stop: Float,
) {
    val radius = rx * stop
    withTransform({ scale(1f, ry / rx, pivot = Offset(cx, cy)) }) {
        drawCircle(
            brush = Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = Offset(cx, cy), radius = radius),
            radius = radius,
            center = Offset(cx, cy),
        )
    }
}
