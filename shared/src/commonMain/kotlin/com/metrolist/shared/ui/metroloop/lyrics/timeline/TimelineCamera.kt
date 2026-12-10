/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): ring and camera maths for the Timeline style. Re-implemented from the
 * original's numbers (0.76 glide start, connector parts 0.14 / 0.85, 0.62 W phrase share, 0.04 W lead, follow rates 8.2 / 34
 * per second, cut beyond 3.2 steps or 2.4 stage widths); no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import kotlin.math.abs
import kotlin.math.exp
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

    /** Where the parts of a connector end: last word to exit, then the S-curve, then entry to the next first word. */
    const val CONNECTOR_EXIT_END = 0.14
    const val CONNECTOR_CURVE_END = 0.85

    /**
     * The point the ribbon is at for [sample] (the original's node point): the head of the pale sung trail and the place the
     * glow hands from dot to dot.
     * - lead-in: the first word;
     * - in a phrase: the active word's centre, gliding to the next word's centre over the last 24% of the time from its start
     *   to the next word's start;
     * - on a connector, in three eased parts: up to 0.14 from the last word to the phrase exit, up to 0.85 along the S-curve
     *   (by curve parameter), then from the next entry to the next phrase's first word.
     *
     * [TimelineRingPose.curveT] is how far along the S-curve the point is (0 before it, 1 after it).
     */
    fun ringPose(
        world: TimelineWorld,
        sample: TimelinePlaybackSample,
    ): TimelineRingPose {
        if (world.size == 0) return TimelineRingPose(WorldPoint(0.0, 0.0), 0.0)
        val node = world.nodes[sample.activePhraseIndex.coerceIn(0, world.size - 1)]
        if (node.slots.isEmpty()) return TimelineRingPose(node.entryPoint, 0.0)
        if (sample.isLeadInBeforeStart) {
            return TimelineRingPose(
                node.wordCenter(sample.activeWordIndex.coerceIn(0, node.slots.lastIndex)),
                0.0,
            )
        }
        val next = world.nodes.getOrNull(node.phraseIndex + 1)
        if (sample.connectorFraction > 0f && next != null) {
            return connectorPose(world, node, next, sample.connectorFraction.toDouble(), sample.entryWordIndex)
        }
        val wordIndex = sample.activeWordIndex.coerceIn(0, node.slots.lastIndex)
        val here = node.wordCenter(wordIndex)
        val glide = sample.wordGlideFraction.toDouble()
        if (wordIndex < node.slots.lastIndex && glide > GLIDE_START) {
            val t = ease((glide - GLIDE_START) / (1.0 - GLIDE_START))
            val target = sample.nextWordIndex.coerceIn(wordIndex + 1, node.slots.lastIndex)
            return TimelineRingPose(lerp(here, node.wordCenter(target), t), 0.0)
        }
        return TimelineRingPose(here, 0.0)
    }

    private fun connectorPose(
        world: TimelineWorld,
        node: TimelineNode,
        next: TimelineNode,
        fraction: Double,
        entryWord: Int,
    ): TimelineRingPose {
        val f = fraction.coerceIn(0.0, 1.0)
        if (f <= CONNECTOR_EXIT_END) {
            val last = node.wordCenter(node.slots.lastIndex)
            return TimelineRingPose(lerp(last, node.exitPoint, ease(f / CONNECTOR_EXIT_END)), 0.0)
        }
        if (f <= CONNECTOR_CURVE_END) {
            val curve = world.connectorOf(node.phraseIndex) ?: CubicCurve.sConnector(node.exitPoint, next.entryPoint)
            val t = ease((f - CONNECTOR_EXIT_END) / (CONNECTOR_CURVE_END - CONNECTOR_EXIT_END))
            return TimelineRingPose(curve.pointAt(t), t)
        }
        val end = if (next.slots.isEmpty()) next.entryPoint else next.wordCenter(entryWord.coerceIn(0, next.slots.lastIndex))
        return TimelineRingPose(lerp(next.entryPoint, end, ease((f - CONNECTOR_CURVE_END) / (1.0 - CONNECTOR_CURVE_END))), 1.0)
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

    /**
     * While the user browses, the camera follows the finger along x and sits at the ribbon's height there.
     *
     * [browseX] is the **camera's** world x, not the finger's: start from the camera x when the drag begins and move it
     * opposite to the finger ([browseCameraX]), or the content runs at twice the finger's speed. [hintPhrase] (the phrase
     * the camera was on) keeps a mixed left-to-right and right-to-left song from jumping to another row where two
     * phrases overlap in x.
     */
    fun browseTarget(
        world: TimelineWorld,
        browseX: Double,
        hintPhrase: Int? = null,
    ): WorldPoint = WorldPoint(browseX, world.staircaseY(browseX, hintPhrase))

    /** The camera x after dragging a finger by [dragDp] (positive = rightwards) from a drag that began with the camera at [startX]. */
    fun browseCameraX(
        startX: Double,
        dragDp: Double,
    ): Double = startX - dragDp
}

/** What the last [TimelineCameraFollower.step] did. */
enum class TimelineCameraStep {
    /** The camera eased toward its target (the original's exponential follow). */
    TRACKING,

    /** The camera is running the timed return to its target after browsing or a tap ([TimelineCameraFollower.beginReturn]). */
    RETURNING,

    /** The camera was placed on the target at once: the first frame, a [TimelineCameraFollower.cut], or a target too far to follow. */
    CUT,
}

/**
 * The original's camera: every frame it moves a share `1 - exp(-k * dt)` of the way to its target, with k = [FOLLOW_RATE]
 * (8.2 per second) while it follows the song and [BROWSE_RATE] (34 per second) while a finger drags it; dt is the frame time
 * in seconds, kept to 1..50 ms (16 ms on the first frame). A target more than [CUT_STEPS] staircase steps away in y or more
 * than [CUT_WIDTHS] stage widths away in x (a far seek) is not followed but cut to at once, and so is the first frame and the
 * frame after [cut] (a new song). After browsing or a tap the camera does not follow but returns on a timed curve
 * ([beginReturn]: the fluid easing over the given time, from where it was), and is never cut on the way.
 *
 * One follower per song, as before: a new song makes a new one (or calls [cut]).
 *
 * Deterministic: the result depends only on what is passed in.
 */
class TimelineCameraFollower {
    private var initialised = false
    private var pendingCut = false
    private var lastNowMs = 0.0
    private var x = 0.0
    private var y = 0.0

    private var returning = false
    private var returnStartMs = 0.0
    private var returnMs = 0.0
    private var returnFromX = 0.0
    private var returnFromY = 0.0

    /** What the last [step] did. */
    var lastStep: TimelineCameraStep = TimelineCameraStep.CUT
        private set

    val isReturning: Boolean get() = returning

    /** The frame time of the last [step], in seconds, as used for the follow (1..50 ms; 16 ms on the first frame). */
    var lastDtSeconds: Double = FIRST_DT_SECONDS
        private set

    /**
     * One frame. [nowMs] is the frame time (any monotonic clock), [target] the camera target, [browsing] whether a finger is
     * dragging the camera, [stageWidthDp] and [stepDropDp] the sizes that make a target "far", and [motion] false for reduced
     * motion (the camera is then always on its target).
     */
    fun step(
        nowMs: Double,
        target: WorldPoint,
        browsing: Boolean,
        stageWidthDp: Double,
        stepDropDp: Double,
        motion: Boolean = true,
    ): WorldPoint {
        val dt = if (!initialised) FIRST_DT_SECONDS else ((nowMs - lastNowMs) / 1000.0).coerceIn(MIN_DT_SECONDS, MAX_DT_SECONDS)
        lastDtSeconds = dt
        lastNowMs = nowMs
        val far =
            abs(target.y - y) > CUT_STEPS * max(stepDropDp, 1.0) ||
                abs(target.x - x) > CUT_WIDTHS * max(stageWidthDp, 1.0)
        when {
            !initialised || pendingCut || !motion || (!returning && !browsing && far) -> {
                lastStep = if (!motion && initialised && !pendingCut && !far) TimelineCameraStep.TRACKING else TimelineCameraStep.CUT
                initialised = true
                pendingCut = false
                returning = false
                x = target.x
                y = target.y
            }

            returning && !browsing -> {
                if (returnStartMs.isNaN()) {
                    returnStartMs = nowMs
                    returnFromX = x
                    returnFromY = y
                }
                val t = if (returnMs <= 0.0) 1.0 else ((nowMs - returnStartMs) / returnMs).coerceIn(0.0, 1.0)
                val e = ease(t)
                x = returnFromX + (target.x - returnFromX) * e
                y = returnFromY + (target.y - returnFromY) * e
                lastStep = TimelineCameraStep.RETURNING
                if (t >= 1.0) returning = false
            }

            else -> {
                returning = false
                val share = followShare(if (browsing) BROWSE_RATE else FOLLOW_RATE, dt)
                x += (target.x - x) * share
                y += (target.y - y) * share
                lastStep = TimelineCameraStep.TRACKING
            }
        }
        return WorldPoint(x, y)
    }

    /** A song change: the next [step] places the camera on its target at once ([TimelineCameraStep.CUT]). */
    fun cut() {
        pendingCut = true
    }

    /**
     * The camera returns to its target over [durationMs] with the fluid easing, starting from where it is at the next [step]
     * (the original: 680 ms after browsing, 460 ms after a tap).
     */
    fun beginReturn(durationMs: Double) {
        if (!initialised) return
        returning = true
        returnStartMs = Double.NaN
        returnMs = durationMs
    }

    /** Forget everything: the next [step] places the camera exactly on its target, as the first one does. */
    fun reset() {
        initialised = false
        pendingCut = false
        returning = false
    }

    companion object {
        const val FOLLOW_RATE = 8.2
        const val BROWSE_RATE = 34.0

        /** The rate at which the sung trail's head follows the ring across a connector. */
        const val RAIL_RATE = 22.0
        const val CUT_STEPS = 3.2
        const val CUT_WIDTHS = 2.4
        const val FIRST_DT_SECONDS = 0.016
        const val MIN_DT_SECONDS = 0.001
        const val MAX_DT_SECONDS = 0.05

        /**
         * The original's Resume Sync button glides back in this long. That view has no timed return of its own; ours (Kinetic's
         * rule, see TimelineLyricsView) reuses this glide.
         */
        const val RESUME_SYNC_RETURN_MS = 680.0

        /** The glide back after a tap on a word seeks there. */
        const val RETURN_AFTER_TAP_MS = 460.0

        /** The share of the remaining way a value moves in [dtSeconds] at [rate] per second: `1 - exp(-rate * dt)`. */
        fun followShare(
            rate: Double,
            dtSeconds: Double,
        ): Double = (1.0 - exp(-rate * dtSeconds)).coerceIn(0.0, 1.0)

        private fun ease(t: Double): Double = LyricsMotionTokens.TimelineFluidEasing.transform(t.coerceIn(0.0, 1.0).toFloat()).toDouble()
    }
}
