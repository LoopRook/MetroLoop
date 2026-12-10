/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Timeline style's ribbon layout in world space. Re-implemented
 * from the original's numbers (12 dp padding each side, 96 dp minimum width, 118 dp instrumental node, words from the
 * entry side); no Obsidian source copied. Unlike the original, the sung word never overlaps its neighbours (T33).
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** A point in world space (dp). Doubles, because a long song puts the end of the ribbon tens of thousands of dp away. */
data class WorldPoint(
    val x: Double,
    val y: Double,
)

/**
 * Where one word sits in the world. [leftX] is the smaller x edge whichever way the phrase runs. [widthDp] is the
 * measured Normal width of the word and [boldWidthDp] its ExtraBold width, both times [scale]. The slots keep even gaps
 * between resting words; the sung word's growth is made room for when it is drawn ([TimelineWordPlacer]). [scale] is 1.0
 * for a word that fits; a word too wide for the stage has a smaller scale, and the view draws it with its font size (and
 * measured width) times [scale].
 */
data class TimelineWordSlot(
    val centerX: Double,
    val leftX: Double,
    val widthDp: Double,
    val scale: Double = 1.0,
    val boldWidthDp: Double = widthDp,
)

/**
 * One phrase in the world. The ring enters at [entryX], reads through the words and leaves at [exitX]; [direction]
 * is +1 when that is rightwards and -1 when it is leftwards (a right-to-left phrase). [y] is the same for the whole
 * phrase.
 */
data class TimelineNode(
    val phraseIndex: Int,
    val entryX: Double,
    val exitX: Double,
    val y: Double,
    val widthDp: Double,
    val direction: Int,
    val slots: List<TimelineWordSlot>,
    val isInstrumental: Boolean,
) {
    val minX: Double get() = min(entryX, exitX)
    val maxX: Double get() = max(entryX, exitX)
    val midX: Double get() = (entryX + exitX) / 2.0
    val entryPoint: WorldPoint get() = WorldPoint(entryX, y)
    val exitPoint: WorldPoint get() = WorldPoint(exitX, y)

    fun wordCenter(wordIndex: Int): WorldPoint = WorldPoint(slots[wordIndex.coerceIn(0, slots.lastIndex)].centerX, y)
}

/**
 * The ribbon: phrase `i` sits at `y = -i * stepDrop`, and `entry(i + 1) = exit(i) + direction(i + 1) * connectorSpan`.
 * All numbers are in dp, so the layout does not depend on the screen density (divide a measured px width by the density).
 */
class TimelineWorld(
    val nodes: List<TimelineNode>,
    val metrics: TimelineMetrics,
    /**
     * How many lyric phrases got a width list of the wrong length (their missing widths count as 0). Not 0 means the
     * widths are stale or belong to another plan: re-measure.
     */
    val misalignedPhrases: Int = 0,
) {
    val size: Int get() = nodes.size
    private val connectors = arrayOfNulls<CubicCurve>(nodes.size)
    private val sameDirection: Boolean = nodes.isEmpty() || nodes.all { it.direction == nodes[0].direction }

    fun nodeY(index: Int): Double = 0.0 - index.toDouble() * metrics.stepDropDp

    /**
     * The connector between node [index] and the next one, from [TimelineNode.exitPoint] to the next entry. **`null` for the
     * last phrase** (and for an index out of range), which has no next node: draw connectors for
     * `index < size - 1` only. The curve is built once and reused, so calling this every frame costs nothing.
     */
    fun connectorOf(index: Int): CubicCurve? {
        val from = nodes.getOrNull(index) ?: return null
        val to = nodes.getOrNull(index + 1) ?: return null
        return connectors[index] ?: CubicCurve.sConnector(from.exitPoint, to.entryPoint).also { connectors[index] = it }
    }

    /**
     * The y of the ribbon at a world [x]: inside a phrase its own y, between two phrases a smoothstep of their two
     * y values. Used by the browse gesture, where the camera follows a finger along x instead of the ring.
     *
     * In a song that mixes left-to-right and right-to-left phrases the ribbon doubles back and two phrases can share an x.
     * Pass [hintPhrase] (the phrase the camera was on) and only phrases within three of it are considered, so crossing such
     * a place does not jump to another row (among equally near phrases the one closest to the hint wins). Without a hint the
     * nearest phrase wins, the earliest on a tie.
     */
    fun staircaseY(
        x: Double,
        hintPhrase: Int? = null,
    ): Double {
        if (nodes.isEmpty()) return 0.0
        val first = nodes.first()
        val last = nodes.last()
        if (sameDirection) {
            val dir = first.direction
            val u = x * dir
            if (u <= first.entryX * dir) return first.y
            if (u >= last.exitX * dir) return last.y
            var lo = 0
            var hi = nodes.size - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (nodes[mid].entryX * dir <= u) lo = mid else hi = mid - 1
            }
            val node = nodes[lo]
            if (u <= node.exitX * dir) return node.y
            val next = nodes.getOrNull(lo + 1) ?: return node.y
            return smoothY(node.exitX * dir, next.entryX * dir, node.y, next.y, u)
        }
        // Mixed directions: x is not ordered, so take the nearest phrase (near the hint, if there is one).
        var best = first
        var bestDistance = Double.MAX_VALUE
        val from = if (hintPhrase == null) 0 else (hintPhrase - HINT_WINDOW).coerceIn(0, nodes.lastIndex)
        val to = if (hintPhrase == null) nodes.lastIndex else (hintPhrase + HINT_WINDOW).coerceIn(0, nodes.lastIndex)
        for (i in from..to) {
            val node = nodes[i]
            val distance =
                if (x < node.minX) {
                    node.minX - x
                } else if (x > node.maxX) {
                    x - node.maxX
                } else {
                    0.0
                }
            val nearer = distance < bestDistance - 1e-9
            val tie = abs(distance - bestDistance) <= 1e-9 && hintPhrase != null && abs(i - hintPhrase) < abs(best.phraseIndex - hintPhrase)
            if (nearer || tie) {
                best = node
                bestDistance = distance
            }
        }
        return best.y
    }

    private companion object {
        const val HINT_WINDOW = 3
    }

    private fun smoothY(
        from: Double,
        to: Double,
        yFrom: Double,
        yTo: Double,
        u: Double,
    ): Double {
        val span = to - from
        if (abs(span) < 1e-9) return yTo
        val t = ((u - from) / span).coerceIn(0.0, 1.0)
        val s = t * t * (3.0 - 2.0 * t)
        return yFrom + (yTo - yFrom) * s
    }

    /**
     * The phrases worth drawing for a camera at ([cameraX], [cameraY]) with a stage of [viewportWidthDp] x
     * [viewportHeightDp], whose camera point sits [anchorYDp] below the top of the stage. The window is the
     * stage plus max(0.65 W, 260) dp each side, plus the edge padding, widened by one phrase at both ends. Returns
     * the closest phrase +/- 2 when nothing falls inside.
     */
    fun visibleRange(
        cameraX: Double,
        cameraY: Double,
        viewportWidthDp: Double,
        viewportHeightDp: Double,
        anchorYDp: Double,
    ): IntRange {
        if (nodes.isEmpty()) return IntRange.EMPTY
        val step = max(metrics.stepDropDp.toDouble(), 1e-6)
        val marginX = max(0.65 * viewportWidthDp, 260.0) + metrics.edgePaddingDp
        val marginY = step
        val topWorld = cameraY - anchorYDp - marginY
        val bottomWorld = cameraY - anchorYDp + viewportHeightDp + marginY
        val first = ((-bottomWorld) / step).toInt().coerceIn(0, nodes.lastIndex)
        val last = ceil((-topWorld) / step).toInt().coerceIn(0, nodes.lastIndex)
        var lo = Int.MAX_VALUE
        var hi = Int.MIN_VALUE
        val left = cameraX - viewportWidthDp / 2.0 - marginX
        val right = cameraX + viewportWidthDp / 2.0 + marginX
        for (i in first..last) {
            val n = nodes[i]
            if (n.maxX >= left && n.minX <= right) {
                lo = min(lo, i)
                hi = max(hi, i)
            }
        }
        if (lo > hi) {
            val closest = ((-cameraY) / step).toInt().coerceIn(0, nodes.lastIndex)
            return max(0, closest - 2)..min(nodes.lastIndex, closest + 2)
        }
        return max(0, lo - 1)..min(nodes.lastIndex, hi + 1)
    }
}

object TimelineWorldLayout {
    const val PHRASE_PADDING_DP = 12.0
    const val MIN_PHRASE_WIDTH_DP = 96.0
    const val MIN_INSTRUMENTAL_WIDTH_DP = 118.0
    const val DOT_DIAMETER_DP = 12.0
    private const val INSTRUMENTAL_DOT_SPAN = 3.2

    /** A word may take at most this share of the stage width before it is scaled down to fit. */
    const val MAX_WORD_STAGE_SHARE = 0.8

    /** A word is never scaled below this (below it the planner has already split such words). */
    const val MIN_FIT_SCALE = 0.55

    /**
     * Lays [plan] out.
     *
     * **Measuring.** [wordWidthsDp] is the measured width of every word, in dp, in the order of `plan.phrases[i].words`.
     * Measure the drawn style: the recorded Normal weight at `metrics.primaryTextSp` with its letter spacing, in the font
     * that text will use. [boldWidthsDp] is the same in ExtraBold (the current word's weight); without it the bold width is
     * taken as the Normal one. The slots keep even gaps; the sung word's growth is made room for when it is drawn
     * ([TimelineWordPlacer]), so the ring and the camera never move for it. A width is a
     * function of (text, style, density) only, so it survives a plan rebuild: a lyric offset change must not re-measure
     * (use [TimelineWidthCache], or the `measure` overload below). A list of the wrong length for a phrase counts that
     * phrase as 0-wide for the words it lacks and is reported in [TimelineWorld.misalignedPhrases].
     *
     * **Fitting.** With a finite [stageWidthDp], a word wider than [MAX_WORD_STAGE_SHARE] of it gets a slot scaled to fit
     * (down to [MIN_FIT_SCALE]) and [TimelineWordSlot.scale] says by how much; the view draws that word at that scale.
     */
    fun build(
        plan: TimelinePlan,
        wordWidthsDp: List<List<Float>>,
        metrics: TimelineMetrics,
        stageWidthDp: Double = Double.POSITIVE_INFINITY,
        boldWidthsDp: List<List<Float>>? = null,
    ): TimelineWorld {
        val nodes = ArrayList<TimelineNode>(plan.size)
        var previousExit = 0.0
        var misaligned = 0
        val maxWord = stageWidthDp * MAX_WORD_STAGE_SHARE
        plan.phrases.forEachIndexed { i, phrase ->
            val dir = if (phrase.isRtl) -1 else 1
            val entry = if (i == 0) 0.0 else previousExit + dir * metrics.connectorSpanDp
            val node =
                if (phrase.isInstrumental) {
                    instrumentalNode(i, phrase, entry, dir, metrics)
                } else {
                    val widths = wordWidthsDp.getOrNull(i).orEmpty()
                    if (widths.size != phrase.words.size) misaligned++
                    val bold = boldWidthsDp?.getOrNull(i)?.takeIf { it.size == widths.size }
                    lyricNode(i, phrase, entry, dir, widths, bold, metrics, maxWord)
                }
            nodes += node
            previousExit = node.exitX
        }
        return TimelineWorld(nodes, metrics, misaligned)
    }

    /** As [build], measuring each word with [widthOf] (give it a [TimelineWidthCache]'s `widthOf`). A word is measured once per text. */
    fun build(
        plan: TimelinePlan,
        metrics: TimelineMetrics,
        stageWidthDp: Double,
        widthOf: (String) -> Float,
    ): TimelineWorld = build(plan, plan.phrases.map { p -> p.words.map { widthOf(it.text) } }, metrics, stageWidthDp)

    private fun lyricNode(
        index: Int,
        phrase: TimelinePhrase,
        entry: Double,
        dir: Int,
        widths: List<Float>,
        boldWidths: List<Float>?,
        metrics: TimelineMetrics,
        maxWordDp: Double,
    ): TimelineNode {
        val spacing = metrics.wordSpacingDp.toDouble()
        val scales = DoubleArray(phrase.words.size)
        val w =
            DoubleArray(phrase.words.size) {
                val measured = widths.getOrNull(it)?.toDouble()?.takeIf { v -> v > 0.0 && v.isFinite() } ?: 0.0
                scales[it] = if (measured > maxWordDp && measured > 0.0) (maxWordDp / measured).coerceAtLeast(MIN_FIT_SCALE) else 1.0
                measured * scales[it]
            }
        val content = w.sum() + spacing * max(w.size - 1, 0)
        val width = max(content + 2 * PHRASE_PADDING_DP, MIN_PHRASE_WIDTH_DP)
        // The words start 12 dp from the entry; a short phrase keeps its spare room on the exit side.
        var cursor = PHRASE_PADDING_DP
        val slots =
            w.mapIndexed { k, wordWidth ->
                val center = entry + dir * (cursor + wordWidth / 2.0)
                val bold =
                    boldWidths
                        ?.getOrNull(k)
                        ?.toDouble()
                        ?.takeIf { v -> v > 0.0 && v.isFinite() }
                        ?.times(scales[k]) ?: wordWidth
                val slot = TimelineWordSlot(center, center - wordWidth / 2.0, wordWidth, scales[k], bold)
                cursor += wordWidth + spacing
                slot
            }
        return TimelineNode(index, entry, entry + dir * width, 0.0 - index.toDouble() * metrics.stepDropDp, width, dir, slots, false)
    }

    private fun instrumentalNode(
        index: Int,
        phrase: TimelinePhrase,
        entry: Double,
        dir: Int,
        metrics: TimelineMetrics,
    ): TimelineNode {
        val n = phrase.words.size
        val spacing = metrics.dotSpacingDp.toDouble()
        val width = max(INSTRUMENTAL_DOT_SPAN * PHRASE_PADDING_DP + max(n - 1, 0) * spacing, MIN_INSTRUMENTAL_WIDTH_DP)
        val mid = entry + dir * width / 2.0
        val slots =
            List(n) { i ->
                val center = mid + dir * (i - (n - 1) / 2.0) * spacing
                TimelineWordSlot(center, center - DOT_DIAMETER_DP / 2.0, DOT_DIAMETER_DP)
            }
        return TimelineNode(index, entry, entry + dir * width, 0.0 - index.toDouble() * metrics.stepDropDp, width, dir, slots, true)
    }
}

/**
 * Remembers measured word widths by text for one typography (font, size, letter spacing, density). Keep it across plan
 * rebuilds of a song (a lyric offset change moves times, not text) and across songs; create a new one when the style,
 * font scale or density changes. Not thread-safe: use it on the thread that measures.
 */
class TimelineWidthCache(
    private val measure: (String) -> Float,
) {
    private val widths = HashMap<String, Float>()

    fun widthOf(text: String): Float = widths.getOrPut(text) { measure(text) }

    fun clear() = widths.clear()

    val size: Int get() = widths.size
}
