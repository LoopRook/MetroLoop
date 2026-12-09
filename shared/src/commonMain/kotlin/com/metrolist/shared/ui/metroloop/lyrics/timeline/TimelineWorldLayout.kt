/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Timeline style's ribbon layout in world space. Re-implemented
 * from recorded parameters (24 dp padding, 96 dp minimum width, 118 dp instrumental node); no Obsidian
 * source copied.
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

/** Where one word sits in the world. [leftX] is the smaller x edge whichever way the phrase runs. */
data class TimelineWordSlot(
    val centerX: Double,
    val leftX: Double,
    val widthDp: Double,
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
) {
    val size: Int get() = nodes.size
    private val sameDirection: Boolean = nodes.isEmpty() || nodes.all { it.direction == nodes[0].direction }

    fun nodeY(index: Int): Double = 0.0 - index.toDouble() * metrics.stepDropDp

    /** The connector between node [index] and the next one: from [TimelineNode.exitPoint] to the next entry. */
    fun connectorOf(index: Int): CubicCurve? {
        val from = nodes.getOrNull(index) ?: return null
        val to = nodes.getOrNull(index + 1) ?: return null
        return CubicCurve.sConnector(from.exitPoint, to.entryPoint)
    }

    /**
     * The y of the ribbon at a world [x]: inside a phrase its own y, between two phrases a smoothstep of their two
     * y values. Used by the browse gesture, where the camera follows a finger along x instead of the ring.
     */
    fun staircaseY(x: Double): Double {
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
        // Mixed directions: x is not ordered, so take the nearest phrase.
        var best = first
        var bestDistance = Double.MAX_VALUE
        for (node in nodes) {
            val distance =
                if (x < node.minX) {
                    node.minX - x
                } else if (x > node.maxX) {
                    x - node.maxX
                } else {
                    0.0
                }
            if (distance < bestDistance) {
                best = node
                bestDistance = distance
            }
        }
        return best.y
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

    /**
     * Lays [plan] out. [wordWidthsDp] gives the measured width of every word, in dp, in the same order as
     * `plan.phrases[i].words` (measure with the ExtraBold style so a growing word does not move its neighbours).
     * A missing or short list counts as width 0 for the words it lacks; instrumental phrases ignore it.
     */
    fun build(
        plan: TimelinePlan,
        wordWidthsDp: List<List<Float>>,
        metrics: TimelineMetrics,
    ): TimelineWorld {
        val nodes = ArrayList<TimelineNode>(plan.size)
        var previousExit = 0.0
        plan.phrases.forEachIndexed { i, phrase ->
            val dir = if (phrase.isRtl) -1 else 1
            val entry = if (i == 0) 0.0 else previousExit + dir * metrics.connectorSpanDp
            val node =
                if (phrase.isInstrumental) {
                    instrumentalNode(i, phrase, entry, dir, metrics)
                } else {
                    lyricNode(i, phrase, entry, dir, wordWidthsDp.getOrNull(i).orEmpty(), metrics)
                }
            nodes += node
            previousExit = node.exitX
        }
        return TimelineWorld(nodes, metrics)
    }

    private fun lyricNode(
        index: Int,
        phrase: TimelinePhrase,
        entry: Double,
        dir: Int,
        widths: List<Float>,
        metrics: TimelineMetrics,
    ): TimelineNode {
        val spacing = metrics.wordSpacingDp.toDouble()
        val w = DoubleArray(phrase.words.size) { widths.getOrNull(it)?.toDouble()?.takeIf { v -> v > 0.0 } ?: 0.0 }
        val content = w.sum() + spacing * max(w.size - 1, 0)
        val width = max(content + 2 * PHRASE_PADDING_DP, MIN_PHRASE_WIDTH_DP)
        var cursor = (width - content) / 2.0
        val slots =
            w.map { wordWidth ->
                val center = entry + dir * (cursor + wordWidth / 2.0)
                val slot = TimelineWordSlot(center, center - wordWidth / 2.0, wordWidth)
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
