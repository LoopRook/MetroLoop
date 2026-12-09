/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): measuring and drawing one Kinetic block (T27). Re-implemented from recorded
 * parameters; no Obsidian source copied.
 *
 * A block is measured once per width into a [KineticBlockLayout] (text layouts and positions) and then drawn by hand every frame
 * from the playback position, so the word highlight never recomposes and the draw pass allocates nothing.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsFace
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsTypeRules
import com.metrolist.shared.ui.metroloop.lyrics.core.rememberInterFontFamily

/** The fonts and sizes the blocks are set in: Inter Black (Latin) or the system sans, and a serif italic for connectors. */
@Stable
internal class KineticTypeKit(
    private val inter: FontFamily,
    private val metrics: KineticMetrics,
    val sizeScale: Float,
) {
    fun displayStyle(rawText: String): TextStyle {
        val face = LyricsTypeRules.faceFor(rawText)
        val interFace = face == LyricsFace.INTER
        return TextStyle(
            fontFamily = if (interFace) inter else FontFamily.SansSerif,
            fontWeight = if (interFace) FontWeight.Black else LyricsTypeRules.systemWeightFor(rawText),
            fontSize = (metrics.primarySp * sizeScale).sp,
            lineHeight = (metrics.primaryLineHeightSp * sizeScale).sp,
            letterSpacing = if (interFace) (KineticViewSpec.DISPLAY_LETTER_SPACING_SP * sizeScale).sp else TextUnit.Unspecified,
            textDirection = TextDirection.Content,
            fontFeatureSettings = "liga 0",
        )
    }

    val connectorStyle: TextStyle =
        TextStyle(
            fontFamily = FontFamily.Serif,
            fontStyle = FontStyle.Italic,
            fontWeight = FontWeight.Medium,
            fontSize = (metrics.connectorSp * sizeScale).sp,
            lineHeight = (metrics.connectorSp * 1.25f * sizeScale).sp,
            textDirection = TextDirection.Content,
        )
}

@Composable
internal fun rememberKineticTypeKit(
    metrics: KineticMetrics,
    sizeScale: Float,
): KineticTypeKit {
    val inter = rememberInterFontFamily()
    return remember(inter, metrics, sizeScale) { KineticTypeKit(inter, metrics, sizeScale) }
}

/** One measured word: its text layout, where the text sits and, for a boxed word, its box. */
internal class KineticPlacedWord(
    val token: KineticToken,
    val text: TextLayoutResult,
    val textLeft: Float,
    val textTop: Float,
    val boxLeft: Float,
    val boxTop: Float,
    val boxRight: Float,
    val boxBottom: Float,
    /** The size the row was drawn at (1, or less for a row that had to shrink). */
    val scale: Float,
)

/** A measured block: its size, its words, and where the trailing cursor starts. */
internal class KineticBlockLayout(
    val width: Int,
    val height: Int,
    val words: Array<KineticPlacedWord>,
    val rtl: Boolean,
    /** The cursor's start edge (its left edge, or its right edge in a right-to-left block). */
    val cursorX: Float,
    val cursorCenterY: Float,
    val cursorHeightPx: Float,
    val cursorScale: Float,
    val boxCornerPx: Float,
    val outlineStroke: Stroke,
    val boxIdleStroke: Stroke,
)

/** Remembers the layout of one block for the last width it was measured at. */
internal class KineticBlockLayoutCache {
    private var widthPx = -1
    private var layout: KineticBlockLayout? = null

    /** The last layout measured, or null before the first measure. */
    fun peek(): KineticBlockLayout? = layout

    fun get(
        maxWidthPx: Int,
        measure: () -> KineticBlockLayout,
    ): KineticBlockLayout {
        val cached = layout
        if (cached != null && widthPx == maxWidthPx) return cached
        return measure().also {
            layout = it
            widthPx = maxWidthPx
        }
    }
}

private fun TextUnit.scaled(by: Float): TextUnit = if (isSpecified) this * by else this

private fun TextStyle.scaled(by: Float): TextStyle =
    if (by ==
        1f
    ) {
        this
    } else {
        copy(fontSize = fontSize.scaled(by), lineHeight = lineHeight.scaled(by), letterSpacing = letterSpacing.scaled(by))
    }

private class Measured(
    val token: KineticToken,
    val text: TextLayoutResult,
    val padX: Float,
    val padY: Float,
) {
    val outerWidth: Float get() = text.size.width + 2f * padX
}

/**
 * Lays out [block] in [widthPx]. Each row is measured at full size; a row wider than the room shrinks to fit, never below 55%
 * ([kineticRowFitPx], the pixel form of [KineticRowFit]); a row still too wide at that size flows over more lines, and a single word
 * wider than a line breaks inside the word. The last row keeps room for the trailing cursor, so the cursor never moves text. Rows are
 * start-aligned (right-aligned for a right-to-left block); the words of a line share a baseline.
 */
internal fun measureKineticBlock(
    block: KineticBlock,
    measurer: TextMeasurer,
    kit: KineticTypeKit,
    metrics: KineticMetrics,
    density: Density,
    widthPx: Int,
): KineticBlockLayout {
    val px = density.density
    val display = kit.displayStyle(block.rawText)
    val connector = kit.connectorStyle
    val spacing = metrics.wordSpacingDp * kit.sizeScale * px
    val rowGap = metrics.rowSpacingDp * kit.sizeScale * px
    val boxPadX = KineticViewSpec.BOX_PAD_X_DP * kit.sizeScale * px
    val boxPadY = KineticViewSpec.BOX_PAD_Y_DP * kit.sizeScale * px
    val reserve = metrics.cursorReserveDp * px
    val width = widthPx.toFloat()
    val placed = ArrayList<KineticPlacedWord>(block.tokens.size)

    fun styleOf(token: KineticToken) = if (token.role == KineticRole.CONNECTOR_ITALIC) connector else display

    fun measure(
        token: KineticToken,
        scale: Float,
        maxWidth: Float,
    ): Measured {
        val pad = if (token.role == KineticRole.DISPLAY_BOXED) boxPadX * scale else 0f
        val padY = if (token.role == KineticRole.DISPLAY_BOXED) boxPadY * scale else 0f
        val style = styleOf(token).scaled(scale)
        val single = measurer.measure(token.displayText, style, TextOverflow.Clip, softWrap = false, maxLines = 1, density = density)
        if (single.size.width + 2f * pad <= maxWidth || maxWidth <= 2f * pad) return Measured(token, single, pad, padY)
        // Too wide for a whole line even at the smallest size: let it break inside the word.
        val wrapped =
            measurer.measure(
                token.displayText,
                style,
                TextOverflow.Clip,
                softWrap = true,
                constraints = Constraints(maxWidth = (maxWidth - 2f * pad).toInt().coerceAtLeast(1)),
                density = density,
            )
        return Measured(token, wrapped, pad, padY)
    }

    var y = 0f
    var cursorX = 0f
    var cursorCenterY = 0f
    var cursorScale = 1f
    val rows = block.rows
    for (r in rows.indices) {
        val tokens = rows[r].tokens
        if (tokens.isEmpty()) continue
        val available = (if (r == rows.lastIndex) width - reserve else width).coerceAtLeast(width * 0.5f)
        val natural = tokens.map { measure(it, 1f, Float.MAX_VALUE) }
        val naturalWidth = natural.sumOf { it.outerWidth.toDouble() }.toFloat() + spacing * (tokens.size - 1)
        val fit = kineticRowFitPx(naturalWidth, available)
        val words = if (fit.scale == 1f) natural else tokens.map { measure(it, fit.scale, available) }
        val gap = spacing * fit.scale

        // Flow the words over as many lines as they need (one, unless the row is too wide even at the smallest size).
        var start = 0
        while (start < words.size) {
            var end = start
            var lineWidth = words[start].outerWidth
            while (end + 1 < words.size && lineWidth + gap + words[end + 1].outerWidth <= available) {
                end++
                lineWidth += gap + words[end].outerWidth
            }
            var ascent = 0f
            var descent = 0f
            for (i in start..end) {
                val m = words[i]
                ascent = maxOf(ascent, m.text.firstBaseline + m.padY)
                descent = maxOf(descent, m.text.size.height - m.text.firstBaseline + m.padY)
            }
            var x = if (block.isRtl) width else 0f
            for (i in start..end) {
                val m = words[i]
                val outer = m.outerWidth
                val boxLeft = if (block.isRtl) x - outer else x
                val textTop = y + ascent - m.text.firstBaseline
                placed +=
                    KineticPlacedWord(
                        token = m.token,
                        text = m.text,
                        textLeft = boxLeft + m.padX,
                        textTop = textTop,
                        boxLeft = boxLeft,
                        boxTop = textTop - m.padY,
                        boxRight = boxLeft + outer,
                        boxBottom = textTop + m.text.size.height + m.padY,
                        scale = fit.scale,
                    )
                x = if (block.isRtl) boxLeft - gap else boxLeft + outer + gap
            }
            val lineHeight = ascent + descent
            val spacer = metrics.cursorSpacerDp * px * fit.scale
            cursorX = if (block.isRtl) x + gap - spacer else x - gap + spacer
            cursorCenterY = y + lineHeight / 2f
            cursorScale = fit.scale
            y += lineHeight + rowGap
            start = end + 1
        }
    }
    val height = (y - rowGap).coerceAtLeast(0f)
    return KineticBlockLayout(
        width = widthPx,
        height = kotlin.math.ceil(height).toInt(),
        words = placed.toTypedArray(),
        rtl = block.isRtl,
        cursorX = cursorX,
        cursorCenterY = cursorCenterY,
        cursorHeightPx = metrics.cursorHeightDp * kit.sizeScale * px,
        cursorScale = cursorScale,
        boxCornerPx = KineticViewSpec.BOX_CORNER_DP * kit.sizeScale * px,
        outlineStroke = Stroke(width = metrics.strokeDp * kit.sizeScale * px),
        boxIdleStroke = Stroke(width = KineticViewSpec.BOX_IDLE_STROKE_DP * px),
    )
}

/** Mixes two colours in sRGB without allocating. */
private fun mix(
    a: Color,
    b: Color,
    t: Float,
): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k,
        alpha = a.alpha + (b.alpha - a.alpha) * k,
    )
}

private val Ink = Color.White
private val OutlineRest = Color.White.copy(alpha = KineticViewSpec.OUTLINE_REST_ALPHA)

/**
 * Draws a measured block at [positionMs]. [lit] shows the trailing cursor. Solid and connector words brighten as they are sung;
 * a boxed word's box fills from its start edge (or, in a block of guessed words, fades in whole with the line) and its text turns
 * to the on-accent colour; an outlined word's stroke turns to the outline colour. There is no gradient or per-letter wipe.
 */
internal fun DrawScope.drawKineticBlock(
    layout: KineticBlockLayout,
    block: KineticBlock,
    positionMs: Long,
    lit: Boolean,
    palette: KineticPaletteState,
    cursorMaxDp: Float,
) {
    val estimated = block.isEstimated
    val accent = palette.accent
    val words = layout.words
    for (i in words.indices) {
        val word = words[i]
        val token = word.token
        val progress = KineticProgress.wordProgress(block, token, positionMs)
        val topLeft = Offset(word.textLeft, word.textTop)
        when (token.role) {
            KineticRole.DISPLAY_BOXED -> {
                val fill = KineticProgress.fillProgress(block, token, positionMs)
                val fillAlpha = kineticBoxFillAlpha(estimated, fill)
                val boxSize = Size(word.boxRight - word.boxLeft, word.boxBottom - word.boxTop)
                val boxTopLeft = Offset(word.boxLeft, word.boxTop)
                val corner = CornerRadius(layout.boxCornerPx * word.scale)
                val idle = KineticViewSpec.BOX_IDLE_ALPHA * (1f - fillAlpha)
                if (idle > 0.001f) {
                    drawRoundRect(accent, boxTopLeft, boxSize, corner, layout.boxIdleStroke, alpha = idle)
                }
                val fillWidth = kineticBoxFillWidth(estimated, fill) * boxSize.width
                if (fillAlpha > 0f && fillWidth > 0f) {
                    val left = if (layout.rtl) word.boxRight - fillWidth else word.boxLeft
                    clipRect(left, word.boxTop, left + fillWidth, word.boxBottom) {
                        drawRoundRect(accent, boxTopLeft, boxSize, corner, alpha = fillAlpha)
                    }
                }
                val onAccent = kineticOnAccentAmount(progress, fill)
                val inkAlpha = kineticInkAlpha(progress)
                drawText(
                    word.text,
                    color = mix(Ink, palette.onAccent, onAccent),
                    topLeft = topLeft,
                    alpha = inkAlpha + (1f - inkAlpha) * onAccent,
                )
            }

            KineticRole.DISPLAY_OUTLINED -> {
                val fill = KineticProgress.fillProgress(block, token, positionMs)
                drawText(
                    word.text,
                    color = mix(OutlineRest, palette.outlineStroke, kineticOutlineAmount(progress, fill)),
                    topLeft = topLeft,
                    drawStyle = layout.outlineStroke,
                )
            }

            KineticRole.DISPLAY_SOLID, KineticRole.CONNECTOR_ITALIC -> {
                drawText(word.text, color = Ink, topLeft = topLeft, alpha = kineticInkAlpha(progress))
            }
        }
    }
    if (lit && words.isNotEmpty()) {
        val widthPx = kineticCursorWidthDp(KineticProgress.cursorProgress(block, positionMs), cursorMaxDp) * density * layout.cursorScale
        val heightPx = layout.cursorHeightPx * layout.cursorScale
        val left = if (layout.rtl) layout.cursorX - widthPx else layout.cursorX
        drawRoundRect(
            color = accent,
            topLeft = Offset(left, layout.cursorCenterY - heightPx / 2f),
            size = Size(widthPx, heightPx),
            cornerRadius = CornerRadius(heightPx / 2f),
        )
    }
}
