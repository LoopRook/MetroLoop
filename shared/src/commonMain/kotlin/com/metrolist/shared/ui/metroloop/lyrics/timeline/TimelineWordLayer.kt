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
 * The text layouts of one song's words, per face and weight: the Normal layout gives the width the ribbon is laid out with
 * and is what the canvas draws; the ExtraBold layout is the current word's, and its width is the room the sung word is given.
 * The Normal layouts are made when the song is laid out, the ExtraBold ones as the phrases come within reach
 * ([measureTimelineBoldWidths]); the draw measures nothing. Keep one cache per song and typography (font, size, letter
 * spacing, density). Main thread only.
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

    /** The ExtraBold layout the current word is drawn with. */
    fun boldLayout(
        face: LyricsFace,
        text: String,
    ): TextLayoutResult = if (face == LyricsFace.INTER) measure(interHeavy, interBold, text) else measure(systemHeavy, systemBold, text)

    /** True if [text] in [face] is already measured (Normal), so asking for it costs nothing. */
    fun has(
        face: LyricsFace,
        text: String,
    ): Boolean = (if (face == LyricsFace.INTER) inter else system).containsKey(text)

    /** True if [text] in [face] is already measured in ExtraBold. */
    fun hasBold(
        face: LyricsFace,
        text: String,
    ): Boolean = (if (face == LyricsFace.INTER) interHeavy else systemHeavy).containsKey(text)

    /** The measured ExtraBold width of [text] in dp (the room the sung word is given, see [TimelineWordPlacer]). */
    fun boldWidthDp(
        face: LyricsFace,
        text: String,
        density: Float,
    ): Float = boldLayout(face, text).size.width / density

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
 * Gives [stage] the ExtraBold widths of the phrases the next draw can show: the visible range and the active phrase with its
 * neighbours, the active phrase first and then outward. New layouts stop at [budget] once a phrase is finished, and the rest
 * follow on the next frames. Call it after each frame step and bind, before the draw (main thread). Returns true when every
 * phrase in reach has its widths.
 *
 * A phrase is drawn only once its widths are in (T33 review M1): opening a song measures the Normal weight alone, as before
 * T33, and the words never move when the ExtraBold widths arrive. In play a phrase comes within reach well off screen (the
 * visible range runs 0.65 of the stage beyond each edge), so this is a handful of layouts every few seconds; after a seek or
 * a fast drag the phrases nearest the ring come first.
 */
internal fun TimelineTextCache.measureTimelineBoldWidths(
    stage: TimelineStage,
    faces: Array<LyricsFace>,
    density: Float,
    budget: Int = TimelineViewSpec.MEASURE_LAYOUTS_PER_FRAME,
): Boolean {
    val world = stage.world ?: return true
    val plan = stage.plan
    if (world.size == 0 || plan.size != world.size) return true
    val lastIndex = world.size - 1
    val active = stage.sample.activePhraseIndex.coerceIn(0, lastIndex)
    val lo = minOf(stage.visibleFirst, active - 1).coerceIn(0, lastIndex)
    val hi = maxOf(stage.visibleLast, active + 1).coerceIn(0, lastIndex)
    var made = 0
    for (d in 0..maxOf(active - lo, hi - active)) {
        for (side in 0..1) {
            if (d == 0 && side == 1) continue
            val i = if (side == 0) active + d else active - d
            if (i < lo || i > hi || stage.boldWidthsReady(i)) continue
            if (made >= budget) return false
            val phrase = plan.phrases[i]
            val face = faces.getOrElse(i) { LyricsFace.SYSTEM }
            stage.setBoldWidths(i) { k ->
                val word = phrase.words.getOrNull(k)
                if (word == null || phrase.isInstrumental) {
                    Float.NaN
                } else {
                    if (!hasBold(face, word.text)) made++
                    boldWidthDp(face, word.text, density)
                }
            }
        }
    }
    return true
}

/**
 * Draws the words of the visible lyric phrases as the original: each word hangs from its track, its top edge
 * [TimelineMetrics.railOffsetDp] below it, centred where [TimelineWordPlacer] puts it (its slot, unless a growing word
 * needs the room) and scaled about its own top centre. Ours, unlike the original: the sung word never overlaps.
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
    placer: TimelineWordPlacer,
) {
    val world = stage.world ?: return
    val plan = stage.plan
    if (world.size == 0 || stage.visibleLast < stage.visibleFirst || plan.size != world.size) return
    val lastIndex = world.size - 1
    val first = stage.visibleFirst.coerceIn(0, lastIndex)
    val last = stage.visibleLast.coerceIn(first, lastIndex)
    // Each phrase is placed once, then drawn: its glow pass first (it lies under its words), then its words. Phrases sit on
    // separate rows (a step apart, far more than the 10 px glow), so one phrase's glow never reaches another's words.
    for (i in first..last) {
        if (!placer.place(stage, i)) continue
        val face = faces.getOrElse(i) { LyricsFace.SYSTEM }
        drawPhraseWords(stage, world, plan.phrases[i], i, text, face, palette, placer, glowPass = true)
        drawPhraseWords(stage, world, plan.phrases[i], i, text, face, palette, placer, glowPass = false)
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
    placer: TimelineWordPlacer,
    glowPass: Boolean,
) {
    val node = world.nodes[i]
    val d = density
    val phraseAlpha = stage.phraseAlpha(i)
    val top = (stage.screenYDp(node.y) * d).toFloat() + world.metrics.railOffsetDp * d
    val margin = size.width * 0.25f
    val phraseColor = palette.phraseColor(i)
    val tint = lerp(Color.White, palette.wordAccent(i), TimelineViewSpec.WORD_TINT)
    for (k in 0 until placer.count) {
        val word = phrase.words[k]
        if (word.text.isEmpty()) continue
        val appear = placer.appear[k]
        if (appear <= 0.01f) continue
        val g = placer.glow[k]
        val slot = node.slots[k]
        val center = (stage.screenXDp(placer.centerX[k]) * d).toFloat()
        val half = (placer.halfWidth[k] * d).toFloat()
        if (center - half > size.width + margin || center + half < -margin) continue
        val drop = if (appear < 0.998f) (1f - appear) * TimelineViewSpec.ENTRY_DROP_DP * d else 0f
        val scale = placer.scale[k] * slot.scale.toFloat()
        val y = top - TimelineViewSpec.ACTIVE_LIFT_DP * d * g + drop
        if (glowPass) {
            val strength = g * appear * phraseAlpha
            if (strength <= 0.004f) continue
            val layout = text.layout(face, word.text)
            drawWord(layout, center, y, scale) {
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
            val bold = k == placer.current
            val layout = if (bold) text.boldLayout(face, word.text) else text.layout(face, word.text)
            drawWord(layout, center, y, scale) {
                drawText(layout, color = if (bold) Color.White else tint, alpha = (phraseAlpha * appear).coerceIn(0f, 1f))
            }
        }
    }
}

/** Runs [block] with [layout]'s top centre moved to ([centerX], [top]) and the canvas scaled by [scale] about it. */
private inline fun DrawScope.drawWord(
    layout: TextLayoutResult,
    centerX: Float,
    top: Float,
    scale: Float,
    crossinline block: DrawScope.() -> Unit,
) {
    withTransform({
        translate(centerX - layout.size.width * 0.5f, top)
        scale(scale, scale, Offset(layout.size.width * 0.5f, 0f))
    }) { block() }
}
