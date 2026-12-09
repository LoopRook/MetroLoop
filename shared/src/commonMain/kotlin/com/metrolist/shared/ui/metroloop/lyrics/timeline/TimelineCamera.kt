/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): ring and camera maths for the Timeline style. Re-implemented from
 * recorded parameters (0.76 glide start, 0.62 W phrase share, 0.04 W lead, de Casteljau sub-paths);
 * no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import kotlin.math.hypot
import kotlin.math.max

/** A cubic Bezier in world space. */
class CubicCurve(
    val p0: WorldPoint,
    val p1: WorldPoint,
    val p2: WorldPoint,
    val p3: WorldPoint,
) {
    fun pointAt(t: Double): WorldPoint {
        val u = 1.0 - t
        val a = u * u * u
        val b = 3.0 * u * u * t
        val c = 3.0 * u * t * t
        val d = t * t * t
        return WorldPoint(
            a * p0.x + b * p1.x + c * p2.x + d * p3.x,
            a * p0.y + b * p1.y + c * p2.y + d * p3.y,
        )
    }

    /** The part of the curve from 0 to [t] as its own cubic (de Casteljau). The view strokes it to reveal the connector. */
    fun subCurve(t: Double): CubicCurve {
        val s = t.coerceIn(0.0, 1.0)
        val a = lerp(p0, p1, s)
        val b = lerp(p1, p2, s)
        val c = lerp(p2, p3, s)
        val ab = lerp(a, b, s)
        val bc = lerp(b, c, s)
        return CubicCurve(p0, a, ab, lerp(ab, bc, s))
    }

    private val table: DoubleArray by lazy {
        val out = DoubleArray(ARC_STEPS + 1)
        var previous = pointAt(0.0)
        for (i in 1..ARC_STEPS) {
            val point = pointAt(i.toDouble() / ARC_STEPS)
            out[i] = out[i - 1] + hypot(point.x - previous.x, point.y - previous.y)
            previous = point
        }
        out
    }

    /** The length of the curve (a 32-step polyline, which is exact enough to move a ring along). */
    val length: Double get() = table[ARC_STEPS]

    /** The parameter `t` at which the curve has covered [distance] of its [length]. */
    fun parameterAtDistance(distance: Double): Double {
        val total = length
        if (total <= 0.0) return 0.0
        if (distance <= 0.0) return 0.0
        if (distance >= total) return 1.0
        var lo = 0
        var hi = ARC_STEPS
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (table[mid] <= distance) lo = mid else hi = mid
        }
        val span = table[hi] - table[lo]
        val inner = if (span <= 0.0) 0.0 else (distance - table[lo]) / span
        return (lo + inner) / ARC_STEPS
    }

    companion object {
        private const val ARC_STEPS = 32

        /** The S-shaped connector: leaves [from] and arrives at [to] horizontally, with its control points at the middle x. */
        fun sConnector(
            from: WorldPoint,
            to: WorldPoint,
        ): CubicCurve {
            val midX = (from.x + to.x) / 2.0
            return CubicCurve(from, WorldPoint(midX, from.y), WorldPoint(midX, to.y), to)
        }
    }
}

internal fun lerp(
    a: WorldPoint,
    b: WorldPoint,
    t: Double,
): WorldPoint = WorldPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

/**
 * Where the ring is. [curveT] is how much of the connector cubic it has covered (0 until it reaches the curve, 1 once it
 * has passed it), so the view can reveal exactly the part of the connector the ring has travelled.
 */
data class TimelineRingPose(
    val point: WorldPoint,
    val curveT: Double,
)

object TimelineCamera {
    /** Where the glide from one word to the next begins, as a fraction of the way to the next word. */
    const val GLIDE_START = 0.76

    /** The camera leads the ring by this share of the stage width, in the direction the phrase runs. */
    const val LEAD_SHARE = 0.04

    /** A phrase narrower than this share of the stage is centred more than followed. */
    const val PHRASE_SHARE = 0.62
    const val FOLLOW_MIN = 0.45
    const val FOLLOW_MAX = 0.88

    private fun ease(t: Double): Double = LyricsMotionTokens.TimelineFluidEasing.transform(t.coerceIn(0.0, 1.0).toFloat()).toDouble()

    /**
     * The ring's place for [sample]:
     * - lead-in: the first word;
     * - in a phrase: the active word's centre, gliding to the next word's centre over the last 24% of the way;
     * - on a connector: one smooth run along (last word, phrase exit, S-curve, next entry, next first word),
     *   timed by the fluid easing over the whole path length, so the ring does not stop at the corners.
     *
     * Continuous: the end of one phrase's connector is the first word centre of the next phrase.
     */
    fun ringPose(
        world: TimelineWorld,
        sample: TimelinePlaybackSample,
    ): TimelineRingPose {
        if (world.size == 0) return TimelineRingPose(WorldPoint(0.0, 0.0), 0.0)
        val node = world.nodes[sample.activePhraseIndex.coerceIn(0, world.size - 1)]
        if (sample.isLeadInBeforeStart) return TimelineRingPose(node.wordCenter(0), 0.0)
        val wordIndex = sample.activeWordIndex.coerceIn(0, node.slots.lastIndex)
        val next = world.nodes.getOrNull(node.phraseIndex + 1)
        if (sample.connectorFraction > 0f && next != null) return connectorPose(node, next, wordIndex, sample.connectorFraction.toDouble())
        val here = node.wordCenter(wordIndex)
        val glide = sample.wordGlideFraction.toDouble()
        if (wordIndex < node.slots.lastIndex && glide > GLIDE_START) {
            val t = ease((glide - GLIDE_START) / (1.0 - GLIDE_START))
            return TimelineRingPose(lerp(here, node.wordCenter(wordIndex + 1), t), 0.0)
        }
        return TimelineRingPose(here, 0.0)
    }

    private fun connectorPose(
        node: TimelineNode,
        next: TimelineNode,
        wordIndex: Int,
        fraction: Double,
    ): TimelineRingPose {
        val start = node.wordCenter(wordIndex)
        val exit = node.exitPoint
        val curve = CubicCurve.sConnector(exit, next.entryPoint)
        val end = next.wordCenter(0)
        val lengthA = hypot(exit.x - start.x, exit.y - start.y)
        val lengthB = curve.length
        val lengthC = hypot(end.x - next.entryX, end.y - next.y)
        val total = lengthA + lengthB + lengthC
        if (total <= 0.0) return TimelineRingPose(end, 1.0)
        val distance = total * ease(fraction)
        return when {
            distance <= lengthA -> {
                TimelineRingPose(if (lengthA <= 0.0) exit else lerp(start, exit, distance / lengthA), 0.0)
            }

            distance <= lengthA + lengthB -> {
                val t = curve.parameterAtDistance(distance - lengthA)
                TimelineRingPose(curve.pointAt(t), t)
            }

            else -> {
                TimelineRingPose(lerp(next.entryPoint, end, (distance - lengthA - lengthB) / max(lengthC, 1e-9)), 1.0)
            }
        }
    }

    /**
     * The point the camera wants to look at while the ring is at [ring]. In a phrase the camera sits between the
     * phrase's middle and the ring (the narrower the phrase, the nearer its middle), a little ahead of the ring. On a
     * connector it blends the two phrases' choices with the fluid easing. The y is always the ring's.
     */
    fun cameraTarget(
        world: TimelineWorld,
        sample: TimelinePlaybackSample,
        ring: WorldPoint,
        viewportWidthDp: Double,
    ): WorldPoint {
        if (world.size == 0) return ring
        val index = sample.activePhraseIndex.coerceIn(0, world.size - 1)
        val node = world.nodes[index]
        val x = followX(node, ring.x, viewportWidthDp)
        val next = world.nodes.getOrNull(index + 1)
        if (sample.connectorFraction <= 0f || next == null || sample.isLeadInBeforeStart) return WorldPoint(x, ring.y)
        val blend = ease(sample.connectorFraction.toDouble())
        return WorldPoint(x + (followX(next, ring.x, viewportWidthDp) - x) * blend, ring.y)
    }

    private fun followX(
        node: TimelineNode,
        ringX: Double,
        viewportWidthDp: Double,
    ): Double {
        val width = max(viewportWidthDp, 1.0)
        val follow = (node.widthDp / (PHRASE_SHARE * width)).coerceIn(FOLLOW_MIN, FOLLOW_MAX)
        val ahead = ringX + node.direction * width * LEAD_SHARE
        return node.midX + (ahead - node.midX) * follow
    }

    /** While the user browses, the camera follows a finger along x and the ribbon's own height at that x. */
    fun browseTarget(
        world: TimelineWorld,
        browseX: Double,
    ): WorldPoint = WorldPoint(browseX, world.staircaseY(browseX))
}

/**
 * Keeps the camera from jumping when the position does: a seek, a lyric-offset change, a new plan (a new song, a
 * re-measured layout). While playback is steady the camera is exactly the target the maths gives, with no lag. When
 * something discontinuous happens, the difference between where the camera was and where it now wants to be is kept
 * as a residual that fades out over [settleMs] with the decelerating easing, so the frame after the seek looks just like
 * the frame before it and the camera then glides to the new place.
 *
 * Deterministic: the result depends only on the values passed to [step], never on a clock.
 *
 * @param maxCarryDp A residual longer than this is shortened to it, so a seek across the whole song slides in from at
 *   most this far away instead of whipping past every phrase in between.
 */
class TimelineCameraFollower(
    private val settleMs: Int = DEFAULT_SETTLE_MS,
    private val maxCarryDp: Double = DEFAULT_MAX_CARRY_DP,
) {
    private var initialised = false
    private var lastNowMs = 0L
    private var lastPositionMs = 0.0
    private var lastVersion = 0
    private var lastX = 0.0
    private var lastY = 0.0
    private var residualX = 0.0
    private var residualY = 0.0
    private var residualStartMs = 0L

    /** True when the last [step] started a glide (a seek or a plan change). */
    var glidingFromJump: Boolean = false
        private set

    /**
     * One frame. [nowMs] is the frame time (any monotonic clock), [positionMs] the lyric position the target was
     * computed from, [target] the camera target, [planVersion] a number that changes whenever the plan or the layout
     * is rebuilt (a lyric offset change does).
     */
    fun step(
        nowMs: Long,
        positionMs: Double,
        target: WorldPoint,
        planVersion: Int,
    ): WorldPoint {
        if (!initialised) {
            initialised = true
            residualX = 0.0
            residualY = 0.0
            glidingFromJump = false
        } else {
            val dt = max(nowMs - lastNowMs, 0L).toDouble()
            val dPos = positionMs - lastPositionMs
            val jumped = planVersion != lastVersion || dPos < -SEEK_SLACK_MS || dPos > 2.0 * dt + SEEK_SLACK_MS
            glidingFromJump = jumped
            if (jumped) {
                var rx = lastX - target.x
                var ry = lastY - target.y
                val length = hypot(rx, ry)
                if (length > maxCarryDp && length > 0.0) {
                    rx *= maxCarryDp / length
                    ry *= maxCarryDp / length
                }
                residualX = rx
                residualY = ry
                residualStartMs = nowMs
            }
        }
        val t = if (settleMs <= 0) 1.0 else ((nowMs - residualStartMs).toDouble() / settleMs).coerceIn(0.0, 1.0)
        val keep = 1.0 - LyricsMotionTokens.TimelineDecelEasing.transform(t.toFloat()).toDouble()
        val x = target.x + residualX * keep
        val y = target.y + residualY * keep
        lastNowMs = nowMs
        lastPositionMs = positionMs
        lastVersion = planVersion
        lastX = x
        lastY = y
        return WorldPoint(x, y)
    }

    /** Forget everything: the next [step] places the camera exactly on its target. */
    fun reset() {
        initialised = false
        glidingFromJump = false
    }

    companion object {
        const val DEFAULT_SETTLE_MS = 520
        const val DEFAULT_MAX_CARRY_DP = 900.0

        /** A position change this far from what the frame time allows counts as a seek. */
        const val SEEK_SLACK_MS = 250.0
    }
}
