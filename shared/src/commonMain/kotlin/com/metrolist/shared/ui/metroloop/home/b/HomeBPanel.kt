/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: the panel look of style B: radius 2, a soft long shadow, a close one and a light edge on top.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.metroloop.home.HomeLook

private val PanelShape = RoundedCornerShape(2.dp)
private val ShadowLight = Color(0x703A3D44)
private val ShadowDark = Color(0xA6000000)
private val Highlight = Color(0x80FFFFFF)

/** The shadow colour of this look (`--sh`). */
fun homeBShadow(look: HomeLook): Color = if (look.isDark) ShadowDark else ShadowLight

/** A style B panel: [dark] uses the look's dark panel, [highlight] draws the light edge along the top. */
fun Modifier.homeBPanel(
    look: HomeLook,
    dark: Boolean = false,
    highlight: Boolean = true,
    /** T57: a colour of its own for the panel (the red play button); null is the look's panel or dark panel. */
    fill: Color? = null,
): Modifier {
    val shadow = homeBShadow(look)
    return this
        .shadow(elevation = 14.dp, shape = PanelShape, clip = false, ambientColor = shadow, spotColor = shadow)
        .background(fill ?: if (dark) look.panelDark else look.panel, PanelShape)
        .then(
            if (highlight) {
                Modifier.drawWithContent {
                    drawContent()
                    drawLine(Highlight, Offset(0f, 0.5f), Offset(size.width, 0.5f), strokeWidth = 1f)
                }
            } else {
                Modifier
            },
        )
}
