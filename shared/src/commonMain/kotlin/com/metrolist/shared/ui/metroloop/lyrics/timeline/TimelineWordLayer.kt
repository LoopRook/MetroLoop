/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the words of the Timeline style. Re-implemented from recorded parameters (Normal
 * weight 22/30 sp with 0.25 letter spacing, focus scales 1.0 / 0.88 / 0.8, +13% growth and 1.6 dp lift for the sung word);
 * no Obsidian source copied. Inter (SIL OFL 1.1) stands in for SF Pro.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsFace

/**
 * One text layout per word text and face, measured once and kept: the layout gives the width the ribbon is laid out with
 * and is what the canvas draws, so a frame never measures text. Keep it for one typography (font, size, letter spacing,
 * density); make a new one when any of those changes. Main thread only.
 */
internal class TimelineTextCache(
    private val measurer: TextMeasurer,
    private val interStyle: TextStyle,
    private val systemStyle: TextStyle,
) {
    private val inter = HashMap<String, TextLayoutResult>()
    private val system = HashMap<String, TextLayoutResult>()

    fun layout(
        face: LyricsFace,
        text: String,
    ): TextLayoutResult {
        val map = if (face == LyricsFace.INTER) inter else system
        return map.getOrPut(text) {
            measurer.measure(
                text = text,
                style = if (face == LyricsFace.INTER) interStyle else systemStyle,
                overflow = TextOverflow.Visible,
                softWrap = false,
                maxLines = 1,
            )
        }
    }

    /** The measured width of [text] in dp (the layout adds the growth room itself). */
    fun widthDp(
        face: LyricsFace,
        text: String,
        density: Float,
    ): Float = layout(face, text).size.width / density
}

/**
 * Draws the words of the visible lyric phrases. Each word sits on its slot, bottom edge [TimelineMetrics.railOffsetDp] above
 * its track, scaled by its phrase's focus distance (and its slot's fit scale) around that bottom centre.
 *
 * - Genuinely timed words light up from their start and the sung word grows by 13% and lifts 1.6 dp, easing in and out from
 *   the position alone, so seeking shows the same picture as playing.
 * - Estimated words (a line-only lyric) never claim a word: the whole phrase lights when it starts, and nothing grows.
 * - With [snap] (reduced motion) lighting and growth are steps.
 */
internal fun DrawScope.drawTimelineWords(
    stage: TimelineStage,
    text: TimelineTextCache,
    faces: Array<LyricsFace>,
    textColor: Color,
    snap: Boolean,
) {
    val world = stage.world ?: return
    val plan = stage.plan
    if (world.size == 0 || stage.visibleLast < stage.visibleFirst) return
    val d = density
    val railOffset = world.metrics.railOffsetDp * d
    val position = stage.positionMs
    val fade = stage.cutAlpha
    val margin = size.width * 0.25f
    for (i in stage.visibleFirst..stage.visibleLast) {
        val phrase = plan.phrases.getOrNull(i) ?: continue
        if (phrase.isInstrumental) continue
        val node = world.nodes[i]
        val distance = stage.focusDistance(i)
        var phraseScale = timelineFocusScale(distance)
        var phraseAlpha = timelineFocusAlpha(distance) * fade
        if (phrase.isBackground) {
            phraseScale *= TimelineViewSpec.BACKGROUND_SCALE
            phraseAlpha *= TimelineViewSpec.BACKGROUND_ALPHA
        }
        val baseY = (stage.screenYDp(node.y) * d).toFloat() - railOffset
        val face = faces.getOrElse(i) { LyricsFace.SYSTEM }
        val genuine = phrase.hasGenuineWordSync
        for (k in phrase.words.indices) {
            val slot = node.slots.getOrNull(k) ?: break
            val word = phrase.words[k]
            if (word.text.isEmpty()) continue
            val cx = (stage.screenXDp(slot.centerX) * d).toFloat()
            val layout = text.layout(face, word.text)
            val w = layout.size.width.toFloat()
            if (cx + w < -margin || cx - w > size.width + margin) continue
            val h = layout.size.height.toFloat()
            val timed = genuine && !word.estimated
            val growth = if (timed) timelineWordGrowth(position, word.startMs, word.endMs, snap) else 0f
            val light = timelineWordLight(position, if (timed) word.startMs else phrase.startMs, snap)
            val alpha = phraseAlpha * (TimelineViewSpec.UNSUNG_SHARE + (1f - TimelineViewSpec.UNSUNG_SHARE) * light)
            val wordScale = phraseScale * slot.scale.toFloat() * (1f + TimelineWorldLayout.ACTIVE_GROWTH.toFloat() * growth)
            val lift = TimelineViewSpec.ACTIVE_LIFT_DP * d * growth / wordScale
            scale(wordScale, Offset(cx, baseY)) {
                drawText(layout, color = textColor, topLeft = Offset(cx - w / 2f, baseY - h - lift), alpha = alpha)
            }
        }
    }
}
