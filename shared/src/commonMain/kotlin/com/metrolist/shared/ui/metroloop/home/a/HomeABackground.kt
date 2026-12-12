/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: style A's one background (measurements section 1). It is drawn once behind the scrolling page and stays put on the
 * screen while the content scrolls, so there are no seams between parts. Light fades from the tint to the page colour over
 * 620 units, Dark and From the cover over 640, and Custom is flat.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.metrolist.shared.ui.metroloop.home.HomeLook

private const val FADE_LIGHT = 620f
private const val FADE_DARK = 640f

/** How far down the tint fades, in design units; 0 for a flat page (Custom). */
fun homeABackgroundFade(look: HomeLook): Float =
    when {
        look.isCustom -> 0f
        look.isDark -> FADE_DARK
        else -> FADE_LIGHT
    }

/**
 * Draws the page colour and, unless it is flat, the tint [top] fading into it. [top] is read while drawing, so a tint that
 * moves towards [HomeLook.backgroundTop] redraws only the background and recomposes nothing; [scale] is design units to pixels.
 */
fun Modifier.homeABackground(
    look: HomeLook,
    top: () -> Color,
    scale: Float,
): Modifier =
    drawBehind {
        drawRect(look.background)
        val fade = homeABackgroundFade(look) * scale
        if (fade > 0f) {
            drawRect(
                brush = Brush.verticalGradient(listOf(top(), look.background), startY = 0f, endY = fade),
                size = Size(size.width, fade),
            )
        }
    }
