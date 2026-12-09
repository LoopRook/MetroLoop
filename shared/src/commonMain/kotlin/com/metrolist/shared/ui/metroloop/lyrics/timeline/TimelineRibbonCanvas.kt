/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): drawing the Timeline ribbon (tracks, revealed connectors, instrumental dots, the comet
 * ring). Re-implemented from recorded parameters (7.4 dp tracks coloured by phrase index mod 3, ring radius and stroke, 2.3x
 * comet glow); no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import kotlin.math.max
import kotlin.math.min

/**
 * Paths and strokes the ribbon reuses from frame to frame. A connector's path is built once, in pixels relative to its own
 * start point, and drawn translated to where that point is on screen, so the path never changes while the camera moves.
 * Only the revealed part of the connector the ring is on is rebuilt per frame, into one reused path.
 */
internal class TimelineDrawCache {
    private var world: TimelineWorld? = null
    private var density = 0f
    private val connectors = HashMap<Int, Path>()
    val reveal = Path()

    var trackStroke = Stroke(1f)
        private set
    var connectorStroke = Stroke(1f)
        private set
    var ringStroke = Stroke(1f)
        private set
    var dotStroke = Stroke(1f)
        private set

    /** Rebuilds what depends on the layout or the density; does nothing (and allocates nothing) while both are the same. */
    fun bind(
        world: TimelineWorld,
        density: Float,
    ) {
        if (world === this.world && density == this.density) return
        this.world = world
        this.density = density
        connectors.clear()
        val m = world.metrics
        trackStroke = Stroke(width = m.lineStrokeDp * density, cap = StrokeCap.Round)
        connectorStroke = Stroke(width = m.lineStrokeDp * CONNECTOR_STROKE_SHARE * density, cap = StrokeCap.Round)
        ringStroke = Stroke(width = m.drawnRingStrokeDp * density)
        dotStroke = Stroke(width = DOT_STROKE_DP * density)
    }

    /** The whole connector [index], in pixels relative to its start point. Built the first time it is seen. */
    fun connector(
        index: Int,
        curve: CubicCurve,
    ): Path =
        connectors.getOrPut(index) {
            Path().apply {
                moveTo(0f, 0f)
                cubicTo(
                    relX(curve, curve.p1.x),
                    relY(curve, curve.p1.y),
                    relX(curve, curve.p2.x),
                    relY(curve, curve.p2.y),
                    relX(curve, curve.p3.x),
                    relY(curve, curve.p3.y),
                )
            }
        }

    /** Writes the first [t] of [curve] (de Casteljau) into [reveal], relative to the curve's start, without making objects. */
    fun buildReveal(
        curve: CubicCurve,
        t: Double,
    ) {
        val s = t.coerceIn(0.0, 1.0)
        val x0 = curve.p0.x
        val y0 = curve.p0.y
        val ax = x0 + (curve.p1.x - x0) * s
        val ay = y0 + (curve.p1.y - y0) * s
        val bx = curve.p1.x + (curve.p2.x - curve.p1.x) * s
        val by = curve.p1.y + (curve.p2.y - curve.p1.y) * s
        val cx = curve.p2.x + (curve.p3.x - curve.p2.x) * s
        val cy = curve.p2.y + (curve.p3.y - curve.p2.y) * s
        val abx = ax + (bx - ax) * s
        val aby = ay + (by - ay) * s
        val bcx = bx + (cx - bx) * s
        val bcy = by + (cy - by) * s
        val ex = abx + (bcx - abx) * s
        val ey = aby + (bcy - aby) * s
        reveal.reset()
        reveal.moveTo(0f, 0f)
        reveal.cubicTo(
            ((ax - x0) * density).toFloat(),
            ((ay - y0) * density).toFloat(),
            ((abx - x0) * density).toFloat(),
            ((aby - y0) * density).toFloat(),
            ((ex - x0) * density).toFloat(),
            ((ey - y0) * density).toFloat(),
        )
    }

    private fun relX(
        curve: CubicCurve,
        x: Double,
    ): Float = ((x - curve.p0.x) * density).toFloat()

    private fun relY(
        curve: CubicCurve,
        y: Double,
    ): Float = ((y - curve.p0.y) * density).toFloat()

    companion object {
        const val CONNECTOR_STROKE_SHARE = 0.78f
        const val DOT_STROKE_DP = 1.6f
        const val DOT_RADIUS_DP = 6f
    }
}

/** How strongly a phrase's track is drawn: the ribbon stays readable far from the focus, unlike the words. */
internal fun timelineTrackAlpha(distance: Float): Float = 0.4f + 0.6f * timelineFocusAlpha(distance)

/**
 * Draws the ribbon of the phrases [TimelineStage.visibleFirst]..[TimelineStage.visibleLast] for the stage's last step:
 * every track dimmed with its lit part on top, the connectors (sung ones lit, the one under the ring revealed up to the
 * ring, later ones dimmed), the instrumental dots (filled once the ring reached them) and the ring with its comet glow.
 * Reads no state and allocates nothing but what [TimelineDrawCache] builds the first time a connector is seen.
 */
internal fun DrawScope.drawTimelineRibbon(
    stage: TimelineStage,
    cache: TimelineDrawCache,
    palette: TimelinePaletteBlend,
    dotColor: Color,
    motion: Boolean,
) {
    val world = stage.world ?: return
    if (world.size == 0 || stage.visibleLast < stage.visibleFirst) return
    val d = density
    cache.bind(world, d)
    val m = world.metrics
    val s = stage.sample
    val active = s.activePhraseIndex.coerceIn(0, world.size - 1)
    val onConnector = s.connectorFraction > 0f && !s.isLeadInBeforeStart
    val fade = stage.cutAlpha
    val first = stage.visibleFirst
    val last = stage.visibleLast

    // Connectors first, so the tracks and dots sit on top of their ends.
    for (i in first..min(last, world.size - 2)) {
        val curve = world.connectorOf(i) ?: continue
        val color = lerp(palette.phraseColor(i), palette.phraseColor(i + 1), 0.5f)
        val alpha = timelineTrackAlpha(min(stage.focusDistance(i), stage.focusDistance(i + 1))) * fade
        val path = cache.connector(i, curve)
        translate((stage.screenXDp(curve.p0.x) * d).toFloat(), (stage.screenYDp(curve.p0.y) * d).toFloat()) {
            if (i < active) {
                drawPath(path, color, alpha = alpha, style = cache.connectorStroke)
            } else {
                drawPath(path, color, alpha = alpha * TimelineViewSpec.TRACK_DIM_ALPHA, style = cache.connectorStroke)
                if (i == active && onConnector && stage.curveT > 0.0) {
                    cache.buildReveal(curve, stage.curveT)
                    drawPath(cache.reveal, color, alpha = alpha, style = cache.connectorStroke)
                }
            }
        }
    }

    // Tracks: the whole track dimmed, then the lit part up to the ring.
    for (i in first..last) {
        val node = world.nodes[i]
        val y = (stage.screenYDp(node.y) * d).toFloat()
        val x0 = (stage.screenXDp(node.entryX) * d).toFloat()
        val x1 = (stage.screenXDp(node.exitX) * d).toFloat()
        val color = palette.phraseColor(i)
        val alpha = timelineTrackAlpha(stage.focusDistance(i)) * fade
        drawLine(
            color,
            Offset(x0, y),
            Offset(x1, y),
            strokeWidth = cache.trackStroke.width,
            cap = StrokeCap.Round,
            alpha = alpha * TimelineViewSpec.TRACK_DIM_ALPHA,
        )
        val litTo =
            when {
                s.isLeadInBeforeStart -> Double.NaN

                i < active -> node.exitX

                i == active -> clampToNode(node, stage.ringX)

                // The ring has crossed the curve and is running in from the next phrase's entry.
                i == active + 1 && onConnector && stage.curveT >= 1.0 -> clampToNode(node, stage.ringX)

                else -> Double.NaN
            }
        if (!litTo.isNaN()) {
            drawLine(
                color,
                Offset(x0, y),
                Offset((stage.screenXDp(litTo) * d).toFloat(), y),
                strokeWidth = cache.trackStroke.width,
                cap = StrokeCap.Round,
                alpha = alpha,
            )
        }
    }

    // Instrumental dots: the ring passes through them; each fills once the ring has reached it.
    val dotRadius = TimelineDrawCache.DOT_RADIUS_DP * d
    for (i in first..last) {
        val node = world.nodes[i]
        if (!node.isInstrumental) continue
        val y = (stage.screenYDp(node.y) * d).toFloat()
        val color = palette.phraseColor(i)
        val alpha = timelineTrackAlpha(stage.focusDistance(i)) * fade
        for (k in node.slots.indices) {
            val center = Offset((stage.screenXDp(node.slots[k].centerX) * d).toFloat(), y)
            val reached = !s.isLeadInBeforeStart && (i < active || (i == active && k <= s.activeWordIndex) || (i == active && onConnector))
            if (reached) {
                drawCircle(color, dotRadius, center, alpha = alpha)
            } else {
                drawCircle(palette.nodeCore, dotRadius, center, alpha = alpha)
                drawCircle(dotColor, dotRadius - cache.dotStroke.width / 2f, center, alpha = alpha * 0.55f, style = cache.dotStroke)
            }
        }
    }

    // The ring: a breathing comet glow, a dark core and the ring itself.
    val center = Offset((stage.screenXDp(stage.ringX) * d).toFloat(), (stage.screenYDp(stage.ringY) * d).toFloat())
    val radius = m.drawnRingRadiusDp * d
    val glow = palette.haloGlow
    val glowRadius = radius * TimelineViewSpec.GLOW_RADIUS_FACTOR * timelineGlowBreath(stage.frameMs, motion)
    drawCircle(glow, glowRadius, center, alpha = 0.10f * fade)
    drawCircle(glow, glowRadius * 0.74f, center, alpha = 0.14f * fade)
    drawCircle(glow, max(glowRadius * 0.52f, radius), center, alpha = 0.2f * fade)
    drawCircle(palette.nodeCore, radius, center, alpha = fade)
    drawCircle(palette.nodeRing, radius - cache.ringStroke.width / 2f, center, alpha = fade, style = cache.ringStroke)
}

/** [x] kept inside [node]'s x range, whichever way the phrase runs. */
private fun clampToNode(
    node: TimelineNode,
    x: Double,
): Double = x.coerceIn(node.minX, node.maxX)
