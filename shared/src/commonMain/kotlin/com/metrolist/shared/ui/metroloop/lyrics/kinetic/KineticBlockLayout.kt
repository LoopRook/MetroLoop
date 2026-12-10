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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsFace
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsTypeRules
import com.metrolist.shared.ui.metroloop.lyrics.core.ScriptProfile
import com.metrolist.shared.ui.metroloop.lyrics.core.rememberInterFontFamily
import kotlin.math.ceil

/**
 * The fonts and sizes the blocks are set in. Latin display words: Inter Black (the licensed stand-in for the recorded display face),
 * -1.1 sp. Other scripts: the system sans, ExtraBold (Bold for CJK and Hangul), line height 1.38 x the size, centred in the line.
 * Connectors: a serif italic, Medium, 0.2 sp, line height 1.15 x the size. Sizes follow Metrolist's text-size setting.
 */
@Stable
internal class KineticTypeKit(
    private val inter: FontFamily,
    private val metrics: KineticMetrics,
    val sizeScale: Float,
) {
    private val primarySp = metrics.primarySp * sizeScale

    private val interStyle =
        TextStyle(
            fontFamily = inter,
            fontWeight = FontWeight.Black,
            fontSize = primarySp.sp,
            lineHeight = (metrics.primaryLineHeightSp * sizeScale).sp,
            letterSpacing = (KineticViewSpec.DISPLAY_LETTER_SPACING_SP * sizeScale).sp,
            textDirection = TextDirection.Content,
            fontFeatureSettings = "liga 0",
        )

    private fun systemStyle(weight: FontWeight) =
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = weight,
            fontSize = primarySp.sp,
            lineHeight = (primarySp * KineticViewSpec.SYSTEM_LINE_HEIGHT).sp,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            textDirection = TextDirection.Content,
        )

    private val systemExtraBold = systemStyle(FontWeight.ExtraBold)
    private val systemBold = systemStyle(FontWeight.Bold)

    fun displayStyle(token: KineticToken): TextStyle =
        when {
            token.script == ScriptProfile.LATIN && LyricsTypeRules.faceFor(token.displayText) == LyricsFace.INTER -> interStyle
            token.script == ScriptProfile.CJK_HANGUL -> systemBold
            else -> systemExtraBold
        }

    val connectorStyle: TextStyle =
        TextStyle(
            fontFamily = FontFamily.Serif,
            fontStyle = FontStyle.Italic,
            fontWeight = FontWeight.Medium,
            fontSize = (metrics.connectorSp * sizeScale).sp,
            lineHeight = (metrics.connectorSp * KineticViewSpec.CONNECTOR_LINE_HEIGHT * sizeScale).sp,
            letterSpacing = (KineticViewSpec.CONNECTOR_LETTER_SPACING_SP * sizeScale).sp,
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

/** One measured word: its text layout, where the text sits and the box around it (the word's own cell). */
internal class KineticPlacedWord(
    val token: KineticToken,
    val text: TextLayoutResult,
    val textLeft: Float,
    val textTop: Float,
    val boxLeft: Float,
    val boxTop: Float,
    val boxRight: Float,
    val boxBottom: Float,
    /** Stroke the outline (Latin and combining-mark words); other outlined words are filled in the outline colour. */
    val strokeOutline: Boolean,
)

/** A measured block: its size (padding included), its words, and the trailing cursor's box. */
internal class KineticBlockLayout(
    val width: Int,
    val height: Int,
    val words: Array<KineticPlacedWord>,
    val cursorLeft: Float,
    val cursorTop: Float,
    val cursorBoxWidth: Float,
    val cursorHeight: Float,
    val cursorCorner: Float,
    val boxCornerPx: Float,
    val outlineStroke: Stroke,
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

private fun TextStyle.scaled(by: Float): TextStyle {
    if (by == 1f) return this
    return copy(fontSize = fontSize.scaled(by), lineHeight = lineHeight.scaled(by), letterSpacing = letterSpacing.scaled(by))
}

private class Measured(
    val token: KineticToken,
    val text: TextLayoutResult,
    /** Space around the text inside the word's cell: the box padding, or the connector's top padding. */
    val padX: Float,
    val padTop: Float,
    val padBottom: Float,
) {
    val outerWidth: Float get() = text.size.width + 2f * padX
    val outerHeight: Float get() = text.size.height + padTop + padBottom
}

/**
 * Lays out [block] in [widthPx], padding included (8 dp at the sides, 12 dp above and below). Each row is measured at full size; a
 * row wider than the room shrinks to fit, never below 55% ([kineticRowFitPx]); a row still too wide at that size flows over more
 * lines, and a single word wider than a line breaks inside the word.
 *
 * As recorded: every row is centred and so is each of its lines. The words of a line sit at the top of the line, with
 * [KineticMetrics.wordSpacingDp] between them and [KineticMetrics.rowSpacingDp] between lines and rows. The last row is fitted in
 * the row width less the cursor reserve (at least 110 dp), and that row, a 10 dp (8 landscape) spacer and the cursor's 52 dp (42)
 * box are centred together, the cursor after the text (before it in a right-to-left block). Box padding, cursor and corners are
 * fixed dp, as recorded.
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
    val padX = KineticViewSpec.BLOCK_PAD_X_DP * px
    val padY = KineticViewSpec.BLOCK_PAD_Y_DP * px
    val rowWidth = (widthPx - 2f * padX).coerceAtLeast(1f)
    val spacing = metrics.wordSpacingDp * px
    val rowGap = metrics.rowSpacingDp * px
    val cursorSpacer = metrics.cursorSpacerDp * px
    val cursorBox = metrics.cursorMaxWidthDp * px
    val cursorHeight = metrics.cursorHeightDp * px
    val lastRowWidth = kineticLastRowWidthDp(rowWidth / px, metrics.cursorReserveDp) * px
    val connectorTop = KineticViewSpec.CONNECTOR_TOP_PAD_DP * px
    val placed = ArrayList<KineticPlacedWord>(block.tokens.size)

    fun measure(
        token: KineticToken,
        scale: Float,
        maxWidth: Float,
    ): Measured {
        val boxed = token.role == KineticRole.DISPLAY_BOXED
        val connector = token.role == KineticRole.CONNECTOR_ITALIC
        val boxPadX = if (boxed) kineticBoxPadXDp(token) * px else 0f
        val boxPadY = if (boxed) kineticBoxPadYDp(token) * px else 0f
        val top = if (connector) connectorTop else boxPadY
        val style = (if (connector) kit.connectorStyle else kit.displayStyle(token)).scaled(scale)
        val single = measurer.measure(token.displayText, style, TextOverflow.Clip, softWrap = false, maxLines = 1, density = density)
        if (single.size.width + 2f * boxPadX <= maxWidth || maxWidth <= 2f * boxPadX) {
            return Measured(token, single, boxPadX, top, boxPadY)
        }
        // Too wide for a whole line even at the smallest size: let it break inside the word.
        val wrapped =
            measurer.measure(
                token.displayText,
                style,
                TextOverflow.Clip,
                softWrap = true,
                constraints = Constraints(maxWidth = (maxWidth - 2f * boxPadX).toInt().coerceAtLeast(1)),
                density = density,
            )
        return Measured(token, wrapped, boxPadX, top, boxPadY)
    }

    var y = padY
    var cursorLeft = 0f
    var cursorTop = 0f
    val rows = block.rows
    val lastRow = rows.indexOfLast { it.tokens.isNotEmpty() }
    var first = true
    for (r in rows.indices) {
        val tokens = rows[r].tokens
        if (tokens.isEmpty()) continue
        if (!first) y += rowGap
        first = false
        val isLast = r == lastRow
        val available = if (isLast) lastRowWidth else rowWidth
        val natural = tokens.map { measure(it, 1f, Float.MAX_VALUE) }
        val naturalWidth = natural.sumOf { it.outerWidth.toDouble() }.toFloat() + spacing * (tokens.size - 1)
        val fit = kineticRowFitPx(naturalWidth, available)
        val words = if (fit.scale == 1f) natural else tokens.map { measure(it, fit.scale, available) }

        // Break the row into lines (one, unless it is too wide even at the smallest size), then centre each line in the row's flow.
        val lineStarts = ArrayList<Int>(2)
        val lineWidths = ArrayList<Float>(2)
        var start = 0
        while (start < words.size) {
            var end = start
            var lineWidth = words[start].outerWidth
            while (end + 1 < words.size && lineWidth + spacing + words[end + 1].outerWidth <= available) {
                end++
                lineWidth += spacing + words[end].outerWidth
            }
            lineStarts += start
            lineWidths += lineWidth
            start = end + 1
        }
        val flowWidth = lineWidths.max()
        val groupWidth = if (isLast) flowWidth + cursorSpacer + cursorBox else flowWidth
        val groupLeft = padX + (rowWidth - groupWidth) / 2f
        val flowLeft = if (isLast && block.isRtl) groupLeft + cursorBox + cursorSpacer else groupLeft
        val rowTop = y
        for (l in lineStarts.indices) {
            val from = lineStarts[l]
            val to = if (l + 1 < lineStarts.size) lineStarts[l + 1] - 1 else words.lastIndex
            var lineHeight = 0f
            for (i in from..to) lineHeight = maxOf(lineHeight, words[i].outerHeight)
            var x = flowLeft + (flowWidth - lineWidths[l]) / 2f
            // A right-to-left block reads its words from the right.
            val order = if (block.isRtl) (to downTo from) else (from..to)
            for (i in order) {
                val m = words[i]
                placed +=
                    KineticPlacedWord(
                        token = m.token,
                        text = m.text,
                        textLeft = x + m.padX,
                        textTop = y + m.padTop,
                        boxLeft = x,
                        boxTop = y,
                        boxRight = x + m.outerWidth,
                        boxBottom = y + m.outerHeight,
                        strokeOutline = kineticIsLatinLook(m.token),
                    )
                x += m.outerWidth + spacing
            }
            y += lineHeight
            if (l < lineStarts.lastIndex) y += rowGap
        }
        if (isLast) {
            cursorLeft = if (block.isRtl) groupLeft else flowLeft + flowWidth + cursorSpacer
            cursorTop = rowTop + (y - rowTop - cursorHeight) / 2f
        }
    }
    val height = y + padY
    return KineticBlockLayout(
        width = widthPx,
        height = ceil(height).toInt(),
        words = placed.toTypedArray(),
        cursorLeft = cursorLeft,
        cursorTop = cursorTop,
        cursorBoxWidth = cursorBox,
        cursorHeight = cursorHeight,
        cursorCorner = KineticViewSpec.CURSOR_CORNER_DP * px,
        boxCornerPx = KineticViewSpec.BOX_CORNER_DP * px,
        outlineStroke = Stroke(width = metrics.strokeDp * px, join = StrokeJoin.Round),
    )
}

private val Ink = Color.White
private val ConnectorInk = Color.White.copy(alpha = KineticViewSpec.CONNECTOR_ALPHA)
private val OutlineRest = Color.White.copy(alpha = KineticViewSpec.OUTLINE_REST_ALPHA)

/**
 * Draws a measured block at [positionMs].
 *
 * [active]: the block being sung. [live]: the active block or the focus block (the only ones whose words move). [done]: a block
 * above the focus. Solid words are white, connectors white at 0.92. A boxed word's accent box grows from its left edge with the
 * eased fill and its text turns to the on-accent colour once the word is 35% in and the box 42% full; an outlined word's stroke
 * (round joins) is white at 0.72 until the word is 20% in and the box 15% full, then the outline colour. In a live block each word
 * pops: it scales 0.95 -> 1.02 over the first 35% of its progress, about its own centre. The cursor is a 3 dp-cornered bar that
 * grows from the left of its box.
 *
 * T34 (a deliberate difference from the recording): on a line with real word times every word is drawn at a share of that ink
 * ([kineticWordLevel]: dimmer before it is sung, full while it is the current word, in between after), and the current word has a
 * soft white glow ([kineticWordGlow]). A line with guessed words keeps one level.
 */
internal fun DrawScope.drawKineticBlock(
    layout: KineticBlockLayout,
    block: KineticBlock,
    positionMs: Long,
    live: Boolean,
    active: Boolean,
    done: Boolean,
    palette: KineticPaletteState,
) {
    val estimated = block.isEstimated
    val accent = palette.accent
    val corner = CornerRadius(layout.boxCornerPx)
    val dip = KineticViewSpec.PRE_BEAT_DIP_SYNCED
    val words = layout.words
    val tokenCount = block.tokens.size
    val glowRadius = KineticFocusSpec.GLOW_RADIUS_DP * density
    for (i in words.indices) {
        val word = words[i]
        val token = word.token
        val progress = kineticWordProgress(block, token, positionMs, live)
        val fill = kineticWordFill(block, token, positionMs, active, done)
        val connector = token.role == KineticRole.CONNECTOR_ITALIC
        val pop = kineticPopAmount(progress, live, dip)
        val tokenIndex = token.indexInBlock
        val focused = tokenIndex in 0 until tokenCount
        val level = if (focused) kineticWordLevel(block, tokenIndex, positionMs) else 1f
        val glow = if (focused) kineticWordGlow(block, tokenIndex, positionMs) else 0f
        val alpha = kineticPopAlpha(pop) * level
        val shadow =
            if (glow > 0.01f) {
                Shadow(Color.White.copy(alpha = KineticFocusSpec.GLOW_ALPHA * glow), Offset.Zero, glowRadius)
            } else {
                null
            }
        val scale = kineticPopScale(progress, live)
        val rise = kineticPopRiseDp(pop, connector) * density
        val pivot = Offset((word.boxLeft + word.boxRight) / 2f, (word.boxTop + word.boxBottom) / 2f)
        withTransform({
            if (rise != 0f) translate(0f, rise)
            if (scale != 1f) scale(scale, scale, pivot)
        }) {
            val topLeft = Offset(word.textLeft, word.textTop)
            when (token.role) {
                KineticRole.DISPLAY_BOXED -> {
                    val boxWidth = (word.boxRight - word.boxLeft) * kineticBoxWidth(estimated, fill)
                    val boxAlpha = kineticBoxAlpha(estimated, fill)
                    if (boxWidth > 0f && boxAlpha > 0.01f) {
                        drawRoundRect(
                            color = accent,
                            topLeft = Offset(word.boxLeft, word.boxTop),
                            size = Size(boxWidth, word.boxBottom - word.boxTop),
                            cornerRadius = corner,
                            alpha = boxAlpha * alpha,
                        )
                    }
                    val onAccent = KineticProgress.boxedTextOnAccent(progress, fill)
                    // The box itself marks a boxed word, so its text takes no glow.
                    drawText(word.text, color = if (onAccent) palette.onAccent else Ink, topLeft = topLeft, alpha = alpha)
                }

                KineticRole.DISPLAY_OUTLINED -> {
                    val color = if (KineticProgress.outlineLit(progress, fill)) palette.outlineStroke else OutlineRest
                    if (word.strokeOutline) {
                        drawText(
                            word.text,
                            color = color,
                            topLeft = topLeft,
                            alpha = alpha,
                            shadow = shadow,
                            drawStyle = layout.outlineStroke,
                        )
                    } else {
                        drawText(word.text, color = color, topLeft = topLeft, alpha = alpha, shadow = shadow)
                    }
                }

                KineticRole.CONNECTOR_ITALIC -> {
                    drawText(word.text, color = ConnectorInk, topLeft = topLeft, alpha = alpha, shadow = shadow)
                }

                KineticRole.DISPLAY_SOLID -> {
                    drawText(word.text, color = Ink, topLeft = topLeft, alpha = alpha, shadow = shadow)
                }
            }
        }
    }
    if (words.isEmpty()) return
    val t = kineticCursorProgress(block, positionMs, active, done)
    val minWidth = KineticMetrics.CURSOR_MIN_WIDTH_DP * density
    drawRoundRect(
        color = accent,
        topLeft = Offset(layout.cursorLeft, layout.cursorTop),
        size = Size(minWidth + (layout.cursorBoxWidth - minWidth) * t, layout.cursorHeight),
        cornerRadius = CornerRadius(layout.cursorCorner),
    )
}
