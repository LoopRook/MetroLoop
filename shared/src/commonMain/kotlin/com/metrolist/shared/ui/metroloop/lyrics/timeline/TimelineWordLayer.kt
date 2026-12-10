/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the words of the Timeline style (the current word ExtraBold white, the others white
 * tinted toward the phrase colour, a glow pass under the sung word, words coming in one after another as a phrase is
 * revealed). Re-implemented from the original's numbers; no Obsidian source copied. Inter (SIL OFL 1.1) stands in for SF Pro.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsFace

/**
 * The text layouts of one song's words, per face: the Normal layout gives the width the ribbon is laid out with and is what
 * the canvas draws; the ExtraBold layout of a word is made the first time it is the current word. A frame measures at most
 * the one word that just became current. Keep one cache per song and typography (font, size, letter spacing, density).
 * Main thread only.
 */
internal class TimelineTextCache(
    private val measurer: TextMeasurer,
    private val interStyle: TextStyle,
    private val systemStyle: TextStyle,
) {
    private val interBold = interStyle.copy(fontWeight = FontWeight.ExtraBold)
    private val systemBold = systemStyle.copy(fontWeight = FontWeight.ExtraBold)
    private val inter = HashMap<String, TextLayoutResult>()
    private val system = HashMap<String, TextLayoutResult>()
    private val interHeavy = HashMap<String, TextLayoutResult>()
    private val systemHeavy = HashMap<String, TextLayoutResult>()

    fun layout(
        face: LyricsFace,
        text: String,
    ): TextLayoutResult = if (face == LyricsFace.INTER) measure(inter, interStyle, text) else measure(system, systemStyle, text)

    /** The ExtraBold layout the current word is drawn with (the ribbon keeps the Normal width, so it may overhang). */
    fun boldLayout(
        face: LyricsFace,
        text: String,
    ): TextLayoutResult = if (face == LyricsFace.INTER) measure(interHeavy, interBold, text) else measure(systemHeavy, systemBold, text)

    /** True if [text] in [face] is already measured (Normal), so asking for it costs nothing. */
    fun has(
        face: LyricsFace,
        text: String,
    ): Boolean = (if (face == LyricsFace.INTER) inter else system).containsKey(text)

    /** The measured width of [text] in dp. */
    fun widthDp(
        face: LyricsFace,
        text: String,
        density: Float,
    ): Float = layout(face, text).size.width / density

    private fun measure(
        map: HashMap<String, TextLayoutResult>,
        style: TextStyle,
        text: String,
    ): TextLayoutResult =
        map.getOrPut(text) {
            measurer.measure(text = text, style = style, overflow = TextOverflow.Visible, softWrap = false, maxLines = 1)
        }
}

/**
 * Draws the words of the visible lyric phrases as the original: each word hangs from its track, its top edge
 * [TimelineMetrics.railOffsetDp] below it, starting at its slot's left edge and scaled about its own top centre.
 *
 * - The scale is the phrase's (focus 1, then 0.88, 0.8; 0.94 off the focus while browsing) times the sung word's growth
 *   (up to 13%, with its glow) times the reveal's entry scale (0.92 up to 1), and the slot's fit scale.
 * - A word comes in with its phrase's reveal, one after another, from 11 dp below; its alpha is that reveal times the phrase's
 *   connector alpha (1, or 1 to 0.56 for the phrase being left and back for the one being entered).
 * - The current word is drawn ExtraBold in white; every other word in Normal weight, white mixed 36% toward the phrase's
 *   word accent.
 * - Under a glowing word a glow pass draws it again in the phrase colour with a 10 px shadow, added on.
 *
 * Line-only lyrics claim no word (plan §9 Q4): no word is bold, none glows or grows; layout, colours and the reveal are the
 * same. Reads no state, so it only runs in the draw phase.
 */
internal fun DrawScope.drawTimelineWords(
    stage: TimelineStage,
    text: TimelineTextCache,
    faces: Array<LyricsFace>,
    palette: TimelinePaletteBlend,
) {
    val world = stage.world ?: return
    val plan = stage.plan
    if (world.size == 0 || stage.visibleLast < stage.visibleFirst || plan.size != world.size) return
    val lastIndex = world.size - 1
    val first = stage.visibleFirst.coerceIn(0, lastIndex)
    val last = stage.visibleLast.coerceIn(first, lastIndex)
    // Glow pass first (it lies under the words), then the words.
    for (pass in 0..1) {
        for (i in first..last) {
            drawPhraseWords(stage, world, plan.phrases[i], i, text, faces.getOrElse(i) { LyricsFace.SYSTEM }, palette, glowPass = pass == 0)
        }
    }
}

private fun DrawScope.drawPhraseWords(
    stage: TimelineStage,
    world: TimelineWorld,
    phrase: TimelinePhrase,
    i: Int,
    text: TimelineTextCache,
    face: LyricsFace,
    palette: TimelinePaletteBlend,
    glowPass: Boolean,
) {
    if (phrase.isInstrumental) return
    val r = stage.revealEased.getOrElse(i) { 0f }
    if (r <= 0.004f) return
    val node = world.nodes[i]
    val count = minOf(phrase.words.size, node.slots.size)
    if (count == 0) return
    val d = density
    val s = stage.sample
    val phraseScale = stage.phraseScale(i)
    val phraseAlpha = stage.phraseAlpha(i)
    val top = (stage.screenYDp(node.y) * d).toFloat() + world.metrics.railOffsetDp * d
    val offset = stage.wordOffset.getOrElse(i) { 0 }
    val glows = stage.wordGlow
    val margin = size.width * 0.25f
    val current =
        if (phrase.hasGenuineWordSync && i == s.activePhraseIndex && !s.isLeadInBeforeStart && !stage.onConnector) s.activeWordIndex else -1
    val phraseColor = palette.phraseColor(i)
    val tint = lerp(Color.White, palette.wordAccent(i), TimelineViewSpec.WORD_TINT)
    for (k in 0 until count) {
        val word = phrase.words[k]
        if (word.text.isEmpty()) continue
        val appear = timelineWordReveal(r, k, count)
        if (appear <= 0.01f) continue
        val g = if (offset + k < glows.size) glows[offset + k].coerceIn(0f, 1f) else 0f
        val slot = node.slots[k]
        val left = (stage.screenXDp(slot.leftX) * d).toFloat()
        if (left > size.width + margin || left + slot.widthDp * d < -margin) continue
        val entering = appear < 0.998f
        val entryScale = if (entering) TimelineViewSpec.ENTRY_SCALE + (1f - TimelineViewSpec.ENTRY_SCALE) * appear else 1f
        val drop = if (entering) (1f - appear) * TimelineViewSpec.ENTRY_DROP_DP * d else 0f
        val scale = phraseScale * (1f + TimelineViewSpec.ACTIVE_GROWTH * g) * entryScale * slot.scale.toFloat()
        val y = top - TimelineViewSpec.ACTIVE_LIFT_DP * d * g + drop
        if (glowPass) {
            val strength = g * appear * phraseAlpha
            if (strength <= 0.004f) continue
            val layout = text.layout(face, word.text)
            drawWord(layout, left, y, scale) {
                drawText(
                    layout,
                    color =
                        lerp(Color.White, phraseColor, TimelineViewSpec.WORD_TINT).copy(
                            alpha =
                                (
                                    TimelineViewSpec.GLOW_TEXT_ALPHA *
                                        strength
                                ).coerceIn(0f, 1f),
                        ),
                    shadow =
                        Shadow(
                            color =
                                lerp(Color.White, phraseColor, TimelineViewSpec.GLOW_SHADOW_TINT)
                                    .copy(alpha = (TimelineViewSpec.GLOW_SHADOW_ALPHA * strength).coerceIn(0f, 1f)),
                            blurRadius = TimelineViewSpec.GLOW_SHADOW_BLUR_PX,
                        ),
                    blendMode = BlendMode.Plus,
                )
            }
        } else {
            val bold = k == current
            val layout = if (bold) text.boldLayout(face, word.text) else text.layout(face, word.text)
            drawWord(layout, left, y, scale) {
                drawText(layout, color = if (bold) Color.White else tint, alpha = (phraseAlpha * appear).coerceIn(0f, 1f))
            }
        }
    }
}

/** Runs [block] with the canvas moved to ([left], [top]) and scaled by [scale] about the top centre of [layout]. */
private inline fun DrawScope.drawWord(
    layout: TextLayoutResult,
    left: Float,
    top: Float,
    scale: Float,
    crossinline block: DrawScope.() -> Unit,
) {
    withTransform({
        translate(left, top)
        scale(scale, scale, Offset(layout.size.width * 0.5f, 0f))
    }) { block() }
}
