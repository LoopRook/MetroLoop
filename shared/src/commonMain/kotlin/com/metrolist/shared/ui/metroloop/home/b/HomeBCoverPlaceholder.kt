/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T55: placeholder for an artist cover with no picture: a plain panel-coloured square with the artist's initial letter
 * in soft ink, centred, and no shadow.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily

private const val INITIAL_SIZE_FRACTION = 0.42f
private val LightPanelSoftInk = Color(0x99141517)
private val DarkPanelSoftInk = Color(0x9CF1F1EF)

/** The artist's initial letter for a cover with no picture, or empty when the name is blank. */
fun artistCoverInitial(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.length >= 2 && trimmed[0].isHighSurrogate() && trimmed[1].isLowSurrogate()) {
        return trimmed.substring(0, 2)
    }
    return trimmed.substring(0, 1).uppercase()
}

internal fun coverPlaceholderInk(look: HomeLook): Color = if (look.panel.luminance() > 0.5f) LightPanelSoftInk else DarkPanelSoftInk

/** Plain panel-coloured square with the artist's initial letter in soft ink, centred, with no shadow. */
@Composable
internal fun HomeBMissingCover(
    name: String,
    look: HomeLook,
    shape: Shape,
    boxSize: Dp,
    modifier: Modifier = Modifier,
) {
    val initial = remember(name) { artistCoverInitial(name) }
    val fontSize = with(LocalDensity.current) { (boxSize * INITIAL_SIZE_FRACTION).toSp() }
    Box(modifier.background(look.panel, shape), contentAlignment = Alignment.Center) {
        if (initial.isNotEmpty()) {
            Text(
                text = initial,
                modifier = Modifier.clearAndSetSemantics { },
                color = coverPlaceholderInk(look),
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Medium,
                fontSize = fontSize,
                lineHeight = fontSize,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Painter version of [HomeBMissingCover], for canvas covers (Cubes) and image error fallbacks. Pre-measures the glyph
 * once at [referencePx] so drawing on every animation frame allocates nothing.
 */
@Composable
internal fun rememberMissingCoverPainter(
    name: String,
    look: HomeLook,
    referencePx: Float,
): Painter {
    val initial = remember(name) { artistCoverInitial(name) }
    val panelColor = look.panel
    val inkColor = coverPlaceholderInk(look)
    val fontFamily = homeFontFamily()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val refPx = referencePx.coerceAtLeast(100f)
    val layout =
        remember(initial, inkColor, fontFamily, refPx, density.density, density.fontScale) {
            if (initial.isEmpty()) {
                null
            } else {
                val fontSize = with(density) { (refPx * INITIAL_SIZE_FRACTION).toSp() }
                textMeasurer.measure(
                    text = initial,
                    style =
                        TextStyle(
                            color = inkColor,
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = fontSize,
                            lineHeight = fontSize,
                        ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    return remember(panelColor, layout, refPx) { MissingCoverPainter(panelColor, layout, refPx) }
}

private class MissingCoverPainter(
    private val panelColor: Color,
    private val layout: TextLayoutResult?,
    private val referencePx: Float,
) : Painter() {
    private var currentAlpha = 1f

    override val intrinsicSize: Size = Size.Unspecified

    override fun applyAlpha(alpha: Float): Boolean {
        currentAlpha = alpha
        return true
    }

    override fun DrawScope.onDraw() {
        drawRect(color = panelColor, alpha = currentAlpha)
        val textLayout = layout ?: return
        val scale = size.minDimension / referencePx
        withTransform({
            translate(size.width / 2f, size.height / 2f)
            scale(scale, scale, Offset.Zero)
        }) {
            drawText(
                textLayoutResult = textLayout,
                topLeft = Offset(-textLayout.size.width / 2f, -textLayout.size.height / 2f),
                alpha = currentAlpha,
            )
        }
    }
}
