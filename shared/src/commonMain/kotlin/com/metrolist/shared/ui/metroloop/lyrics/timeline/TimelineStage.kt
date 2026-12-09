/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the per-frame state of the Timeline view. Re-implemented from recorded parameters;
 * no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Everything one drawn frame of the Timeline needs, worked out once per frame by [step] (in the frame loop, never in
 * composition) and read by the draw code. The fields are plain values; [tick] is the only state, written once per frame, so
 * the canvas redraws every frame and nothing recomposes. One stage per song: the camera follower inside it must not live
 * across songs (TimelineCameraFollower's contract), and a new song makes a new stage.
 */
@Stable
internal class TimelineStage {
    /** Written at the end of every [step]. The canvas reads it, so it redraws once per frame. */
    val tick = mutableLongStateOf(0L)

    /** The phrase the ring is on. A state, but it changes only once per phrase (read by the accessibility text). */
    val activePhraseState = mutableIntStateOf(0)

    var plan: TimelinePlan = TimelinePlan(emptyList())
        private set
    var world: TimelineWorld? = null
        private set
    private var interpolator = TimelineInterpolator(emptyList())
    private var planVersion = 0

    // Viewport, in dp.
    var stageWidthDp = 1.0
        private set
    var stageHeightDp = 1.0
        private set
    var anchorYDp = 0.0
        private set

    private val clock = TimelineFrameClock()
    private var follower = TimelineCameraFollower()
    private var motion = true

    // Results of the last step.
    var frameMs = 0.0
        private set
    var positionMs = 0.0
        private set
    var sample: TimelinePlaybackSample = TimelinePlaybackSample.LeadIn
        private set
    var ringX = 0.0
        private set
    var ringY = 0.0
        private set
    var curveT = 0.0
        private set
    var cameraX = 0.0
        private set
    var cameraY = 0.0
        private set

    /** The focus: the active phrase plus the eased share of the connector the ring has crossed. */
    var connectorEased = 0f
        private set
    var visibleFirst = 0
        private set
    var visibleLast = -1
        private set
    private var cutAtMs = Double.NEGATIVE_INFINITY
    var cutAlpha = 1f
        private set

    // Browse.
    var browsing = false
        private set
    var browseX = 0.0
        private set
    private var browseHint = 0

    /** Takes a new plan and layout (a new song, an offset change, a new size). The follower glides over the change. */
    fun bind(
        plan: TimelinePlan,
        world: TimelineWorld,
        stageWidthDp: Double,
        stageHeightDp: Double,
        anchorYDp: Double,
        sourcePositionMs: Long,
    ) {
        if (world === this.world && plan === this.plan && stageWidthDp == this.stageWidthDp && stageHeightDp == this.stageHeightDp &&
            anchorYDp == this.anchorYDp
        ) {
            return
        }
        val first = this.world == null
        this.plan = plan
        this.world = world
        this.interpolator = TimelineInterpolator(plan.phrases)
        this.stageWidthDp = max(stageWidthDp, 1.0)
        this.stageHeightDp = max(stageHeightDp, 1.0)
        this.anchorYDp = anchorYDp
        planVersion++
        if (first) {
            // Place the first picture at once, so the first frame is already right.
            step(frameNanos = 0L, sourcePositionMs = sourcePositionMs, playing = false, speed = 1f)
        }
    }

    /** Reduced motion: the camera snaps instead of gliding after a jump, and no cut fade is drawn. */
    fun setMotion(enabled: Boolean) {
        if (enabled == motion) return
        motion = enabled
        follower = TimelineCameraFollower(settleMs = if (enabled) TimelineCameraFollower.DEFAULT_SETTLE_MS else 0)
    }

    /**
     * One frame. Returns true when anything moved (the ring, the camera, a glide or fade), so a paused view can stop asking
     * for frames once everything has settled.
     */
    fun step(
        frameNanos: Long,
        sourcePositionMs: Long,
        playing: Boolean,
        speed: Float,
    ): Boolean {
        val world = world ?: return false
        if (world.size == 0) return false
        frameMs = frameNanos / 1_000_000.0
        val oldPosition = positionMs
        val oldCameraX = cameraX
        val oldCameraY = cameraY
        positionMs = clock.advance(frameNanos, sourcePositionMs, playing, speed)
        val s = interpolator.sample(positionMs)
        sample = s
        val index = s.activePhraseIndex.coerceIn(0, world.size - 1)
        val node = world.nodes[index]
        val pose = TimelineCamera.ringPose(world, s)
        curveT = pose.curveT
        val estimated = plan.phrases.getOrNull(index)?.timing == LineTiming.ESTIMATED
        val ring = if (estimated && s.connectorFraction <= 0f) WorldPoint(timelineEstimatedRingX(node, s), node.y) else pose.point
        ringX = ring.x
        ringY = ring.y
        connectorEased = if (s.connectorFraction > 0f && index < world.size - 1) timelineEasedConnector(s.connectorFraction) else 0f
        val target =
            if (browsing) {
                browseHint = timelineNearestPhrase(world, browseX, browseHint)
                TimelineCamera.browseTarget(world, browseX, browseHint)
            } else {
                TimelineCamera.cameraTarget(world, s, ring, stageWidthDp)
            }
        val camera = follower.step(frameMs.toLong(), positionMs, target, planVersion, stageWidthDp)
        cameraX = camera.x
        cameraY = camera.y
        if (follower.lastStep == TimelineCameraStep.CUT && motion) cutAtMs = frameMs
        cutAlpha = if (motion) timelineCutFadeAlpha(frameMs - cutAtMs) else 1f
        cull(world)
        if (activePhraseState.intValue != index) activePhraseState.intValue = index
        tick.longValue = frameNanos
        return positionMs != oldPosition || cameraX != oldCameraX || cameraY != oldCameraY || follower.isGliding || cutAlpha < 1f
    }

    // ---- Browse --------------------------------------------------------------------------------------------------------

    /** A drag began: the camera stays where it is and from now on follows the finger. */
    fun beginBrowse() {
        val world = world ?: return
        if (!browsing) {
            browseHint = sample.activePhraseIndex.coerceIn(0, max(world.size - 1, 0))
            browseX = cameraX
            follower.glideFromHere()
        }
        browsing = true
    }

    /** The finger moved by ([dxDp], [dyDp]) since the last call. */
    fun browseBy(
        dxDp: Double,
        dyDp: Double,
    ) {
        val world = world ?: return
        if (world.size == 0) return
        val node = world.nodes[browseHint.coerceIn(0, world.size - 1)]
        val forward = timelineBrowseForwardDp(dxDp, dyDp, node, world.metrics)
        browseX = timelineBrowseX(world, browseX, forward, node.direction, stageWidthDp)
    }

    /** How far along the ribbon a finger velocity (dp/s) carries per second, for a fling. */
    fun browseVelocity(
        vxDp: Double,
        vyDp: Double,
    ): Double {
        val world = world ?: return 0.0
        if (world.size == 0) return 0.0
        val node = world.nodes[browseHint.coerceIn(0, world.size - 1)]
        return timelineBrowseForwardDp(vxDp, vyDp, node, world.metrics)
    }

    /** Moves the browse camera [forwardDp] along the ribbon (a fling step). */
    fun browseForward(forwardDp: Double) {
        val world = world ?: return
        if (world.size == 0) return
        val node = world.nodes[browseHint.coerceIn(0, world.size - 1)]
        browseX = timelineBrowseX(world, browseX, forwardDp, node.direction, stageWidthDp)
    }

    /** Back to following the ring, gliding from the browsed picture (a far one is a cut). */
    fun endBrowse() {
        if (!browsing) return
        browsing = false
        follower.glideFromHere()
    }

    /** True when the ring is on the stage, so browsing may end soon (the Fluid rule). */
    fun ringOnStage(): Boolean {
        val x = ringX - cameraX + stageWidthDp / 2.0
        val y = ringY - cameraY + anchorYDp
        return x in 0.0..stageWidthDp && y in 0.0..stageHeightDp
    }

    // ---- Hit testing -----------------------------------------------------------------------------------------------------

    /** What a touch at ([xDp], [yDp]) on the stage is on; see [timelineHitTest]. */
    fun hitTest(
        xDp: Double,
        yDp: Double,
        textHeightDp: Double,
    ): Long {
        val world = world ?: return TIMELINE_NO_HIT
        val wx = cameraX + (xDp - stageWidthDp / 2.0)
        val wy = cameraY + (yDp - anchorYDp)
        return timelineHitTest(
            world = world,
            x = wx,
            y = wy,
            first = visibleFirst,
            last = visibleLast,
            textHeightDp = textHeightDp,
            railOffsetDp = world.metrics.railOffsetDp.toDouble(),
            belowDp = world.metrics.drawnRingRadiusDp + world.metrics.lineStrokeDp.toDouble(),
        )
    }

    /**
     * The phrases worth drawing: the stage plus max(0.65 W, 260) dp each side, plus one phrase at both ends. The same window
     * as `TimelineWorld.visibleRange`, without making a range object every frame.
     */
    private fun cull(world: TimelineWorld) {
        val metrics = world.metrics
        val step = max(metrics.stepDropDp.toDouble(), 1e-6)
        val marginX = max(0.65 * stageWidthDp, 260.0) + metrics.edgePaddingDp
        val topWorld = cameraY - anchorYDp - step
        val bottomWorld = cameraY - anchorYDp + stageHeightDp + step
        val last = world.size - 1
        val from = floor(-bottomWorld / step).toInt().coerceIn(0, last)
        val to = ceil(-topWorld / step).toInt().coerceIn(0, last)
        val left = cameraX - stageWidthDp / 2.0 - marginX
        val right = cameraX + stageWidthDp / 2.0 + marginX
        var lo = Int.MAX_VALUE
        var hi = Int.MIN_VALUE
        for (i in from..to) {
            val n = world.nodes[i]
            if (n.maxX >= left && n.minX <= right) {
                lo = min(lo, i)
                hi = max(hi, i)
            }
        }
        if (lo > hi) {
            val closest = ((-cameraY) / step).toInt().coerceIn(0, last)
            visibleFirst = max(0, closest - 2)
            visibleLast = min(last, closest + 2)
        } else {
            visibleFirst = max(0, lo - 1)
            visibleLast = min(last, hi + 1)
        }
    }

    /** Screen x (dp from the stage's left edge) of a world x. Subtracted in Double first, as the world can be far from 0. */
    fun screenXDp(worldX: Double): Double = worldX - cameraX + stageWidthDp / 2.0

    fun screenYDp(worldY: Double): Double = worldY - cameraY + anchorYDp

    /** How far phrase [index] is from the focus. */
    fun focusDistance(index: Int): Float = timelineFocusDistance(index, sample.activePhraseIndex, connectorEased)
}
