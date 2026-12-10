/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): drawing the Timeline ribbon (the revealed tracks and connectors in full phrase colour,
 * the pale sung trail, a dot on every word with its glow, the comet on a revealing connector). Re-implemented from the
 * original's numbers; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.max
import kotlin.math.min

/**
 * What the ribbon reuses from frame to frame: the strokes, two paths rebuilt in place every frame (rewinding a path does not
 * allocate), and the glow brushes. A glow brush is made once per phrase colour at a fixed radius around the origin and drawn
 * moved and scaled to each dot, so a frame makes no brush; a brush is rebuilt only when its colour changes (a new song's
 * palette fading in).
 */
internal class TimelineDrawCache {
    private var world: TimelineWorld? = null
    private var density = 0f
    val segment = Path()
    val trail = Path()

    var trackStroke = Stroke(1f)
        private set
    var dotStroke = Stroke(1f)
        private set

    private val haloColors = arrayOfNulls<Color>(SLOTS)
    private val halos = arrayOfNulls<Brush>(SLOTS)
    private val cometColors = arrayOfNulls<Color>(SLOTS)
    private val comets = arrayOfNulls<Brush>(SLOTS)

    /** Rebuilds what depends on the layout or the density; does nothing (and allocates nothing) while both are the same. */
    fun bind(
        world: TimelineWorld,
        density: Float,
    ) {
        if (world === this.world && density == this.density) return
        this.world = world
        this.density = density
        val m = world.metrics
        trackStroke = Stroke(width = m.lineStrokeDp * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        dotStroke = Stroke(width = m.drawnRingStrokeDp * density)
    }

    /** The dot halo for phrase colour [color] (slot [slot]): the original's six stops, white at the centre to the colour. */
    fun halo(
        slot: Int,
        color: Color,
    ): Brush {
        val cached = halos[slot]
        if (cached != null && haloColors[slot] == color) return cached
        val white = Color.White
        return Brush
            .radialGradient(
                0f to white.copy(alpha = 0.98f),
                0.16f to white.copy(alpha = 0.84f),
                0.3f to lerp(white, color, 0.42f).copy(alpha = 0.56f),
                0.46f to lerp(white, color, 0.65f).copy(alpha = 0.3f),
                0.64f to color.copy(alpha = 0.13f),
                0.82f to color.copy(alpha = 0.04f),
                1f to Color.Transparent,
                center = Offset.Zero,
                radius = UNIT_RADIUS,
            ).also {
                halos[slot] = it
                haloColors[slot] = color
            }
    }

    /** The comet at the head of a revealing connector into a phrase of colour [color]: white, the colour at 0.38, clear. */
    fun comet(
        slot: Int,
        color: Color,
    ): Brush {
        val cached = comets[slot]
        if (cached != null && cometColors[slot] == color) return cached
        return Brush
            .radialGradient(
                0f to Color.White.copy(alpha = 0.85f),
                0.38f to color.copy(alpha = 0.42f),
                1f to Color.Transparent,
                center = Offset.Zero,
                radius = UNIT_RADIUS,
            ).also {
                comets[slot] = it
                cometColors[slot] = color
            }
    }

    companion object {
        /** One brush per phrase colour (three) plus one for the line-only marker. */
        const val SLOTS = 4
        const val MARKER_SLOT = 3

        /** The radius the glow brushes are made at; each glow is drawn scaled from it. */
        const val UNIT_RADIUS = 64f
    }
}

/** Draws [brush] (made at [TimelineDrawCache.UNIT_RADIUS] around the origin) as a glow of [radius] at [center], added on. */
private fun DrawScope.drawGlow(
    brush: Brush,
    center: Offset,
    radius: Float,
    alpha: Float,
) {
    if (radius <= 0f || alpha <= 0f) return
    val k = radius / TimelineDrawCache.UNIT_RADIUS
    withTransform({
        translate(center.x, center.y)
        scale(k, k, Offset.Zero)
    }) {
        drawCircle(brush, TimelineDrawCache.UNIT_RADIUS, Offset.Zero, alpha = alpha.coerceIn(0f, 1f), blendMode = BlendMode.Plus)
    }
}

/** The x of a phrase's last dot (where its track ends until the next phrase is revealed). */
private fun endDotX(node: TimelineNode): Double = if (node.slots.isEmpty()) node.exitX else node.slots[node.slots.size - 1].centerX

/**
 * Adds the first [t] of the cubic (x0, y0) .. (x3, y3) to [path] (which must already be at (x0, y0)), by de Casteljau, and
 * returns the end point packed in an [Offset].
 */
private fun appendSubCubic(
    path: Path,
    x0: Float,
    y0: Float,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    x3: Float,
    y3: Float,
    t: Float,
): Offset {
    val ax = x0 + (x1 - x0) * t
    val ay = y0 + (y1 - y0) * t
    val bx = x1 + (x2 - x1) * t
    val by = y1 + (y2 - y1) * t
    val cx = x2 + (x3 - x2) * t
    val cy = y2 + (y3 - y2) * t
    val abx = ax + (bx - ax) * t
    val aby = ay + (by - ay) * t
    val bcx = bx + (cx - bx) * t
    val bcy = by + (cy - by) * t
    val ex = abx + (bcx - abx) * t
    val ey = aby + (bcy - aby) * t
    path.cubicTo(ax, ay, abx, aby, ex, ey)
    return Offset(ex, ey)
}

/**
 * Draws the ribbon of the phrases [TimelineStage.visibleFirst]..[TimelineStage.visibleLast] for the stage's last step, as the
 * original:
 * - every revealed phrase in its full colour as one round-joined stroke: the previous phrase's end from its last dot, the
 *   S-connector into this phrase (drawn out over the first 42% of the reveal, with a comet at its head) and this phrase's
 *   track up to its last dot (from 36% of the reveal); the colour fades in over the first 28%. Phrases not yet revealed are
 *   not drawn at all;
 * - the pale sung trail over it, up to the ribbon point;
 * - a dot on every word: near-black with a ring in the phrase colour, filled pale once sung, white with a halo while it has
 *   the glow; the last word's dot is larger and ringed toward the next phrase's colour; instrumental dots pulse.
 * Reads no state and allocates nothing (the glow brushes are made once per colour).
 */
internal fun DrawScope.drawTimelineRibbon(
    stage: TimelineStage,
    cache: TimelineDrawCache,
    palette: TimelinePaletteBlend,
) {
    val world = stage.world ?: return
    if (world.size == 0 || stage.visibleLast < stage.visibleFirst) return
    val lastIndex = world.size - 1
    // The range is clamped to this world: a rebuilt, shorter plan can never be indexed past its end.
    val first = stage.visibleFirst.coerceIn(0, lastIndex)
    val last = stage.visibleLast.coerceIn(first, lastIndex)
    val reveal = stage.revealEased
    if (reveal.size != world.size) return
    val d = density
    cache.bind(world, d)
    val dotRadius = world.metrics.drawnRingRadiusDp * d
    val s = stage.sample
    val active = s.activePhraseIndex.coerceIn(0, lastIndex)

    // 1. The revealed ribbon, phrase by phrase.
    for (i in first..last) {
        val r = reveal[i]
        if (r <= 0.004f) continue
        val node = world.nodes[i]
        val color = palette.phraseColor(i)
        val y = (stage.screenYDp(node.y) * d).toFloat()
        val entryX = (stage.screenXDp(node.entryX) * d).toFloat()
        val endX = (stage.screenXDp(endDotX(node)) * d).toFloat()
        val path = cache.segment
        path.rewind()
        var tipX = Float.NaN
        var tipY = Float.NaN
        if (i == first) {
            path.moveTo(entryX, y)
        } else {
            val prev = world.nodes[i - 1]
            val py = (stage.screenYDp(prev.y) * d).toFloat()
            val pEnd = (stage.screenXDp(endDotX(prev)) * d).toFloat()
            val pExit = (stage.screenXDp(prev.exitX) * d).toFloat()
            path.moveTo(pEnd, py)
            path.lineTo(pExit, py)
            val half = (entryX - pExit) * 0.5f
            val c = timelineConnectorReveal(r)
            if (c >= 1f) {
                path.cubicTo(pExit + half, py, entryX - half, y, entryX, y)
            } else if (c > 0.002f) {
                val tip = appendSubCubic(path, pExit, py, pExit + half, py, entryX - half, y, entryX, y, c)
                tipX = tip.x
                tipY = tip.y
            } else {
                tipX = pExit
                tipY = py
            }
        }
        if (r >= TimelineViewSpec.TRACK_REVEAL_START || i == first || r >= 0.999f) {
            val headX = entryX + (endX - entryX) * timelineTrackReveal(r)
            path.lineTo(headX, y)
            if (r >= TimelineViewSpec.TRACK_REVEAL_START && r <= 0.985f) {
                tipX = headX
                tipY = y
            }
        }
        val alpha = timelineRevealAlpha(r)
        drawPath(path, color, alpha = alpha, style = cache.trackStroke)
        val comet = timelineCometStrength(r)
        if (comet > 0f && !tipX.isNaN()) {
            drawGlow(cache.comet(i % 3, color), Offset(tipX, tipY), dotRadius * TimelineViewSpec.COMET_RADIUS_FACTOR, comet)
        }
        if (i == lastIndex) {
            // The last phrase has no next one to draw its end: its track runs on to its exit with the reveal.
            val exitX = (stage.screenXDp(node.exitX) * d).toFloat()
            path.rewind()
            path.moveTo(endX, y)
            path.lineTo(endX + (exitX - endX) * r, y)
            drawPath(path, color, alpha = alpha, style = cache.trackStroke)
        }
    }

    // 2. The pale sung trail, from the first visible phrase to the ribbon point.
    if (active >= first) {
        val trail = cache.trail
        trail.rewind()
        val head = (stage.screenXDp(stage.railX) * d).toFloat()
        for (i in first..min(active, last)) {
            val node = world.nodes[i]
            val y = (stage.screenYDp(node.y) * d).toFloat()
            val entryX = (stage.screenXDp(node.entryX) * d).toFloat()
            val exitX = (stage.screenXDp(node.exitX) * d).toFloat()
            if (i == first) {
                trail.moveTo(entryX, y)
            } else {
                val prev = world.nodes[i - 1]
                val py = (stage.screenYDp(prev.y) * d).toFloat()
                val pExit = (stage.screenXDp(prev.exitX) * d).toFloat()
                val half = (entryX - pExit) * 0.5f
                trail.cubicTo(pExit + half, py, entryX - half, y, entryX, y)
            }
            if (i < active) {
                trail.lineTo(exitX, y)
                continue
            }
            val f = s.connectorFraction
            val next = world.nodes.getOrNull(i + 1)
            if (f <= 0f || next == null || f <= TimelineCamera.CONNECTOR_EXIT_END.toFloat()) {
                trail.lineTo(head, y)
            } else {
                trail.lineTo(exitX, y)
                val ny = (stage.screenYDp(next.y) * d).toFloat()
                val nEntry = (stage.screenXDp(next.entryX) * d).toFloat()
                val half = (nEntry - exitX) * 0.5f
                val span = (TimelineCamera.CONNECTOR_CURVE_END - TimelineCamera.CONNECTOR_EXIT_END).toFloat()
                val t = timelineEasedConnector((f - TimelineCamera.CONNECTOR_EXIT_END.toFloat()) / span)
                if (t > 0.002f) appendSubCubic(trail, exitX, y, exitX + half, y, nEntry - half, ny, nEntry, ny, t)
                if (f > TimelineCamera.CONNECTOR_CURVE_END.toFloat()) trail.lineTo(head, ny)
            }
        }
        val pale = lerp(Color(TimelineViewSpec.TRAIL_GREY), palette.phraseColor(active), TimelineViewSpec.TRAIL_TINT)
        drawPath(trail, pale, style = cache.trackStroke)
    }

    // 3. A dot on every word.
    val core = Color(TimelineViewSpec.DOT_CORE)
    val sungGrey = Color(TimelineViewSpec.DOT_SUNG_GREY)
    val seconds = stage.frameMs / 1000.0
    val glow = stage.dotGlow
    val sung = stage.dotSung
    for (i in first..last) {
        val r = reveal[i]
        if (r <= 0.004f) continue
        val node = world.nodes[i]
        val count = node.slots.size
        if (count == 0) continue
        val offset = stage.wordOffset[i]
        val color = palette.phraseColor(i)
        val nextColor = if (i < lastIndex) palette.phraseColor(i + 1) else color
        val pale = lerp(sungGrey, color, TimelineViewSpec.DOT_SUNG_TINT)
        val y = (stage.screenYDp(node.y) * d).toFloat()
        val instrumental = node.isInstrumental
        val pulsing = instrumental && stage.playing
        for (k in 0 until count) {
            val appear = timelineDotReveal(r, k, count)
            if (appear <= 0.01f) continue
            val w = offset + k
            if (w >= glow.size) break
            val g = glow[w]
            val p = sung[w]
            val center = Offset((stage.screenXDp(node.slots[k].centerX) * d).toFloat(), y)
            val isLast = !instrumental && k == count - 1
            val pulse = if (pulsing) timelinePulse(seconds, k) else TimelineViewSpec.PULSE_REST
            val base =
                dotRadius * appear *
                    when {
                        instrumental -> TimelineViewSpec.PULSE_RADIUS_BASE + TimelineViewSpec.PULSE_RADIUS_SPAN * pulse
                        isLast -> TimelineViewSpec.LAST_DOT_SCALE
                        else -> 1f
                    }
            val radius = base * (1f + TimelineViewSpec.DOT_GLOW_GROWTH * g)
            val haloStrength = max(g, if (pulsing && i == active) pulse * TimelineViewSpec.PULSE_GLOW * (1f - p) else 0f)
            if (haloStrength > 0.008f) {
                drawGlow(cache.halo(i % 3, color), center, radius * TimelineViewSpec.HALO_RADIUS_FACTOR, haloStrength)
            }
            drawCircle(lerp(lerp(core, pale, p), Color.White, g), radius, center, alpha = appear)
            val ringAlpha = (max(1f - p, g) * appear).coerceIn(0f, 1f)
            if (ringAlpha > 0.01f) {
                val ring = if (isLast) lerp(Color.White, nextColor, TimelineViewSpec.LAST_DOT_NEXT_TINT) else color
                drawCircle(lerp(ring, Color.White, g * 0.85f), radius, center, alpha = ringAlpha, style = cache.dotStroke)
            }
        }
    }

    // 4. A line-only lyric claims no word: a glowing marker moves evenly along the phrase instead (ours; see the report).
    if (stage.activeIsEstimated && !s.isLeadInBeforeStart) {
        val color = palette.phraseColor(active)
        val center = Offset((stage.screenXDp(stage.ringX) * d).toFloat(), (stage.screenYDp(stage.ringY) * d).toFloat())
        val radius = dotRadius * (1f + TimelineViewSpec.DOT_GLOW_GROWTH)
        drawGlow(cache.halo(TimelineDrawCache.MARKER_SLOT, color), center, radius * TimelineViewSpec.HALO_RADIUS_FACTOR, 1f)
        drawCircle(Color.White, radius, center)
        drawCircle(lerp(color, Color.White, 0.85f), radius, center, style = cache.dotStroke)
    }
}
