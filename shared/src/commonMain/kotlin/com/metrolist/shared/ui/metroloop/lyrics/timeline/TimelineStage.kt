/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the per-frame state of the Timeline view (camera, the sung trail's head, the phrase
 * reveals and the dot and word glows). Re-implemented from the original's numbers; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Everything one drawn frame of the Timeline needs, worked out once per frame by [step] (in the frame loop, never in
 * composition) and read by the draw code. The fields are plain values; [tick] is the only state, written once per frame, so
 * the canvas redraws every frame and nothing recomposes. One stage per song: a new song makes a new stage, whose first frame
 * places the camera at once.
 *
 * As the original, the stage animates per frame:
 * - the camera, easing toward its target ([TimelineCameraFollower]);
 * - the head of the pale sung trail ([railX]), which follows the ribbon point exactly in a phrase and at 22 per second on a
 *   connector;
 * - each phrase's reveal ([revealEased]): the phrases up to the active one and the next one are drawn, later ones are hidden;
 * - per word: the glow of its dot ([dotGlow]), how far its dot is filled as sung ([dotSung]) and the glow of the word
 *   itself ([wordGlow]).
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

    // Viewport, in dp.
    var stageWidthDp = 1.0
        private set
    var stageHeightDp = 1.0
        private set
    var anchorYDp = 0.0
        private set

    private val clock = TimelineFrameClock()
    private val follower = TimelineCameraFollower()
    var motion = true
        private set
    var playing = false
        private set

    // Results of the last step.
    var frameMs = 0.0
        private set
    var positionMs = 0.0
        private set
    var sample: TimelinePlaybackSample = TimelinePlaybackSample.LeadIn
        private set

    /** The ribbon point for the position (the original's node point): x and y in world dp. */
    var ringX = 0.0
        private set
    var ringY = 0.0
        private set

    /** How far along the active connector's S-curve the ribbon point is (0 before it, 1 after it). */
    var curveT = 0.0
        private set

    /** The head of the pale sung trail (world x). */
    var railX = 0.0
        private set
    var cameraX = 0.0
        private set
    var cameraY = 0.0
        private set

    /** True while the ribbon point is on a connector to the next phrase; [connectorEased] is that connector, eased. */
    var onConnector = false
        private set
    var connectorEased = 0f
        private set

    /** The phrase the words are scaled around: the active one, or while browsing the one nearest the camera. */
    var focusIndex = 0
        private set

    /** True when the active phrase has no word timing of its own (a line-only lyric): no word claims the glow. */
    var activeIsEstimated = false
        private set
    var visibleFirst = 0
        private set
    var visibleLast = -1
        private set

    // Per phrase and per word, sized when a world is bound (never per frame).
    var revealEased = FloatArray(0)
        private set
    private var revealLinear = FloatArray(0)
    var wordOffset = IntArray(0)
        private set
    var dotGlow = FloatArray(0)
        private set
    var dotSung = FloatArray(0)
        private set
    var wordGlow = FloatArray(0)
        private set

    /**
     * Each word's ExtraBold width in dp, before its fit scale, once measured (NaN until then); see [setBoldWidths]. The view
     * measures them a few phrases at a time as the phrases come within reach, not when the song opens (T33).
     */
    var boldWidthDp = FloatArray(0)
        private set
    private var boldReady = BooleanArray(0)
    private var estimated = BooleanArray(0)

    // The word pass covers only the phrases that can move or be seen (see [animate]). Every other phrase holds its exact
    // resting values: all 0 after the active phrase, sung 1 with no glow before it.
    private var pendingFirst = Int.MAX_VALUE
    private var pendingLast = Int.MIN_VALUE
    private var lastIndex = -1
    private val passRanges = IntArray(6)

    /** Phrases whose words the last frame stepped (for tests: the pass stays near the ring and the screen). */
    var animatedPhrases = 0
        private set

    /** Tests only: step every phrase's words each frame, the reference the limited pass must match exactly. */
    internal var animateEveryPhrase = false

    // Browse.
    var browsing = false
        private set
    var browseX = 0.0
        private set
    private var browseHint = 0

    /**
     * Takes a new plan and layout (a new song, an offset change, a new size) and works out the frame for it at once, so the
     * very next draw shows the new layout with the right ring, camera and visible range (even while paused, when no frame
     * step may come). Returns true when anything changed, so a sleeping frame loop can be woken.
     */
    fun bind(
        plan: TimelinePlan,
        world: TimelineWorld,
        stageWidthDp: Double,
        stageHeightDp: Double,
        anchorYDp: Double,
        sourcePositionMs: Long,
    ): Boolean {
        if (world === this.world && plan === this.plan && stageWidthDp == this.stageWidthDp && stageHeightDp == this.stageHeightDp &&
            anchorYDp == this.anchorYDp
        ) {
            return false
        }
        val newWorld = world !== this.world
        val first = this.world == null
        this.plan = plan
        this.world = world
        this.interpolator = TimelineInterpolator(plan.phrases)
        this.stageWidthDp = max(stageWidthDp, 1.0)
        this.stageHeightDp = max(stageHeightDp, 1.0)
        this.anchorYDp = anchorYDp
        if (newWorld) allocate(plan, world)
        if (world.size == 0) {
            visibleFirst = 0
            visibleLast = -1
            return true
        }
        val position = if (frameMs == 0.0 && positionMs == 0.0) sourcePositionMs.toDouble() else positionMs
        // A rebuild of the same song (an offset change, a new size) keeps the next phrase shown; a new song reveals it.
        compute(frameMs, position, settle = newWorld, showNext = !first)
        tick.longValue = tick.longValue + 1
        return true
    }

    private fun allocate(
        plan: TimelinePlan,
        world: TimelineWorld,
    ) {
        val n = world.size
        revealEased = FloatArray(n)
        revealLinear = FloatArray(n)
        wordOffset = IntArray(n)
        estimated = BooleanArray(n)
        var total = 0
        for (i in 0 until n) {
            wordOffset[i] = total
            total += world.nodes[i].slots.size
            val phrase = plan.phrases.getOrNull(i)
            estimated[i] = phrase != null && !phrase.isInstrumental && (phrase.timing == LineTiming.ESTIMATED || !phrase.hasGenuineWordSync)
        }
        dotGlow = FloatArray(total)
        dotSung = FloatArray(total)
        wordGlow = FloatArray(total)
        boldWidthDp = FloatArray(total) { Float.NaN }
        boldReady = BooleanArray(n)
        // Fresh arrays are not yet at rest for the position: the first pass covers every phrase.
        pendingFirst = 0
        pendingLast = n - 1
        lastIndex = -1
    }

    /**
     * Reduced motion: the camera, the reveals and the dot glows go straight to where they are heading. The word glows still
     * ease (about 60 ms in, 180 ms out), so the room the sung word takes changes smoothly and the line never hops (T33).
     */
    fun setMotion(enabled: Boolean) {
        motion = enabled
    }

    /**
     * One frame. Returns true when anything moved (the ring, the camera, a reveal or a glow), so a paused view can stop
     * asking for frames once everything has settled.
     */
    fun step(
        frameNanos: Long,
        sourcePositionMs: Long,
        playing: Boolean,
        speed: Float,
    ): Boolean {
        val world = world ?: return false
        if (world.size == 0) return false
        this.playing = playing
        frameMs = frameNanos / 1_000_000.0
        val oldPosition = positionMs
        val oldCameraX = cameraX
        val oldCameraY = cameraY
        val position = clock.advance(frameNanos, sourcePositionMs, playing, speed)
        val settling = compute(frameMs, position, settle = false, showNext = false)
        tick.longValue = frameNanos
        return positionMs != oldPosition || abs(cameraX - oldCameraX) > 0.01 || abs(cameraY - oldCameraY) > 0.01 ||
            follower.isReturning || settling
    }

    /**
     * Works out the frame at [nowMs] for [position]. With [settle] every animated value is put where it is heading, as after a
     * camera cut (the original then shows the phrases up to the active one and reveals the next one; [showNext] shows it too).
     */
    private fun compute(
        nowMs: Double,
        position: Double,
        settle: Boolean,
        showNext: Boolean,
    ): Boolean {
        val world = world ?: return false
        positionMs = position
        val s = interpolator.sample(position)
        sample = s
        val last = world.size - 1
        val index = s.activePhraseIndex.coerceIn(0, last)
        val node = world.nodes[index]
        val pose = TimelineCamera.ringPose(world, s)
        curveT = pose.curveT
        onConnector = s.connectorFraction > 0f && !s.isLeadInBeforeStart && index < last
        connectorEased = if (onConnector) timelineEasedConnector(s.connectorFraction) else 0f
        activeIsEstimated = estimated.getOrElse(index) { false }
        val ring =
            if (activeIsEstimated && !onConnector && !s.isLeadInBeforeStart) {
                WorldPoint(timelineEstimatedRingX(node, s), node.y)
            } else {
                pose.point
            }
        ringX = ring.x
        ringY = ring.y
        val target =
            if (browsing) {
                browseHint = timelineNearestPhrase(world, browseX, browseHint)
                TimelineCamera.browseTarget(world, browseX, browseHint)
            } else {
                TimelineCamera.cameraTarget(world, s, ring, stageWidthDp)
            }
        val camera = follower.step(nowMs, target, browsing, stageWidthDp, world.metrics.stepDropDp.toDouble(), motion)
        cameraX = camera.x
        cameraY = camera.y
        val dt = follower.lastDtSeconds
        val cut = settle || follower.lastStep == TimelineCameraStep.CUT
        val snapped = cut || !motion
        railX =
            if (snapped || !onConnector) {
                ring.x
            } else {
                railX + (ring.x - railX) * TimelineCameraFollower.followShare(TimelineCameraFollower.RAIL_RATE, dt)
            }
        focusIndex = if (browsing) timelineNearestPhrase(world, cameraX, browseHint) else index
        cull(world)
        val settling = animate(world, s, index, dt, snapped, cut, showNext || !motion)
        if (activePhraseState.intValue != index) activePhraseState.intValue = index
        return settling
    }

    /**
     * One frame of the reveals and glows (or, with [snap], straight to their targets). True while anything still moves.
     * The word glows snap only with [snapWords] (a cut or a settle): under reduced motion they still ease, because they set
     * how much room the sung word takes and so where its neighbours stand ([TimelineWordPlacer]); snapping them would make
     * the line hop at every word.
     *
     * The reveals are one value per phrase and are stepped for all of them. The words are stepped only for the phrases that can
     * change or be seen: the visible range, the active phrase with its neighbours, every phrase not yet at rest, and, when the
     * active phrase changes, every phrase between the old and the new one. Any other phrase already holds its resting values
     * exactly ([timelineApproach] lands on 0 and 1), and a full pass would leave them as they are, so the picture is the same as
     * stepping every word of the song.
     */
    private fun animate(
        world: TimelineWorld,
        s: TimelinePlaybackSample,
        index: Int,
        dt: Double,
        snap: Boolean,
        snapWords: Boolean,
        showNext: Boolean,
    ): Boolean {
        var moving = false
        val last = world.size - 1
        for (i in 0..last) {
            val before = revealEased[i]
            if (snap) {
                val shown = browsing || i <= index || (showNext && i == index + 1)
                revealLinear[i] = if (shown) 1f else 0f
            } else {
                revealLinear[i] = timelineRevealStep(revealLinear[i], i, index, browsing, dt)
            }
            revealEased[i] = timelineRevealEased(revealLinear[i])
            if (abs(revealEased[i] - before) > 5e-4f) moving = true
        }

        // A new active phrase changes the resting values of every phrase between the old and the new one.
        if (lastIndex >= 0 && lastIndex != index) {
            pendingFirst = min(pendingFirst, min(lastIndex, index) - 1)
            pendingLast = max(pendingLast, max(lastIndex, index) + 1)
        }
        lastIndex = index
        val ranges = passRanges
        if (animateEveryPhrase) {
            ranges[0] = 0
            ranges[1] = last
        } else {
            ranges[0] = visibleFirst
            ranges[1] = visibleLast
        }
        ranges[2] = index - 1
        ranges[3] = index + 1
        ranges[4] = pendingFirst
        ranges[5] = pendingLast
        sortRangePairs(ranges)
        var restlessFirst = Int.MAX_VALUE
        var restlessLast = Int.MIN_VALUE
        var done = -1
        var count = 0
        for (r in 0 until 3) {
            val from = max(max(ranges[2 * r], 0), done + 1)
            val to = min(ranges[2 * r + 1], last)
            for (i in from..to) {
                if (animateWords(world, s, index, i, dt, snap, snapWords)) moving = true
                count++
                if (!wordsAtRest(world, i, index)) {
                    restlessFirst = min(restlessFirst, i)
                    restlessLast = max(restlessLast, i)
                }
            }
            if (to > done) done = to
        }
        animatedPhrases = count
        pendingFirst = restlessFirst
        pendingLast = restlessLast
        return moving
    }

    /** True when phrase [i]'s words hold their resting values for active phrase [index] (the active phrase never does). */
    private fun wordsAtRest(
        world: TimelineWorld,
        i: Int,
        index: Int,
    ): Boolean {
        if (i == index) return false
        val sungRest = if (i < index) 1f else 0f
        val offset = wordOffset[i]
        for (w in offset until offset + world.nodes[i].slots.size) {
            if (dotGlow[w] != 0f || wordGlow[w] != 0f || dotSung[w] != sungRest) return false
        }
        return true
    }

    /** One frame of phrase [i]'s dot glow, sung fill and word glow ([snapWords] snaps the word glow). True when any moved. */
    private fun animateWords(
        world: TimelineWorld,
        s: TimelinePlaybackSample,
        index: Int,
        i: Int,
        dt: Double,
        snap: Boolean,
        snapWords: Boolean,
    ): Boolean {
        val node = world.nodes[i]
        val count = node.slots.size
        if (count == 0) return false
        var moving = false
        val radius = world.metrics.drawnRingRadiusDp.toDouble()
        val leadIn = s.isLeadInBeforeStart
        val offset = wordOffset[i]
        val est = estimated[i]
        val lastWord = count - 1
        val activeWord = s.activeWordIndex.coerceIn(0, lastWord)
        val nextWord = s.nextWordIndex.coerceIn(activeWord + 1, max(lastWord, activeWord + 1))
        // The glow hands to the next word near the end of a word, or as the ribbon point comes close to its dot.
        var handoff = false
        if (i == index && !est && activeWord < lastWord) {
            val share = if (node.isInstrumental) TimelineViewSpec.HANDOFF_SHARE_INSTRUMENTAL else TimelineViewSpec.HANDOFF_SHARE
            val nextRadius =
                radius * (if (!node.isInstrumental && nextWord == lastWord) TimelineViewSpec.LAST_DOT_HANDOFF_SCALE else 1f)
            handoff =
                s.wordGlideFraction >= share ||
                abs(ringX - node.slots[nextWord].centerX) <= TimelineViewSpec.HANDOFF_RADII * nextRadius
        }
        for (k in 0 until count) {
            val w = offset + k
            val centre = node.slots[k].centerX
            val passed =
                if (node.direction >
                    0
                ) {
                    ringX >= centre - TimelineViewSpec.SUNG_RADII * radius
                } else {
                    ringX <= centre + TimelineViewSpec.SUNG_RADII * radius
                }
            val sung =
                when {
                    i < index -> true
                    i > index || leadIn -> false
                    onConnector -> true
                    est -> passed
                    k <= activeWord -> true
                    else -> passed
                }
            val glow =
                when {
                    est -> {
                        false
                    }

                    i != index || leadIn || s.connectorFraction > TimelineViewSpec.OWN_DOT_UNTIL -> {
                        i == index + 1 && k == s.entryWordIndex && !leadIn && s.connectorFraction >= TimelineViewSpec.NEXT_DOT_FROM
                    }

                    handoff -> {
                        k == nextWord
                    }

                    else -> {
                        k == activeWord
                    }
                }
            val wordLit = !est && !node.isInstrumental && i == index && !leadIn && !onConnector && k == activeWord
            // Paused before the song starts, the first dot breathes (the original's lead-in cue).
            val breathe = !glow && !playing && leadIn && i == 0 && k == activeWord
            val breath =
                if (breathe) {
                    TimelineViewSpec.LEAD_IN_GLOW_BASE + TimelineViewSpec.LEAD_IN_GLOW_SPAN * timelinePulse(frameMs / 1000.0, 0)
                } else {
                    0f
                }
            val g0 = dotGlow[w]
            val p0 = dotSung[w]
            val q0 = wordGlow[w]
            if (snapWords) {
                wordGlow[w] = if (wordLit) 1f else 0f
            } else {
                wordGlow[w] =
                    when {
                        wordLit -> timelineApproach(q0, 1f, TimelineViewSpec.WORD_GLOW_RISE, dt)
                        sung -> timelineApproach(q0, 0f, TimelineViewSpec.WORD_GLOW_FALL, dt)
                        else -> 0f
                    }
            }
            if (snap) {
                dotGlow[w] = if (glow) 1f else breath
                dotSung[w] = if (sung && !glow) 1f else 0f
            } else {
                dotGlow[w] =
                    when {
                        glow -> timelineApproach(g0, 1f, TimelineViewSpec.DOT_GLOW_RISE, dt)
                        breathe -> timelineApproach(g0, breath, TimelineViewSpec.DOT_GLOW_RISE, dt)
                        sung -> timelineApproach(g0, 0f, TimelineViewSpec.DOT_GLOW_FALL, dt)
                        else -> 0f
                    }
                dotSung[w] =
                    when {
                        !sung -> 0f
                        glow -> timelineApproach(p0, 0f, TimelineViewSpec.SUNG_FALL, dt)
                        else -> timelineApproach(p0, 1f, TimelineViewSpec.SUNG_RISE, dt)
                    }
            }
            if (abs(dotGlow[w] - g0) > 5e-4f || abs(dotSung[w] - p0) > 5e-4f || abs(wordGlow[w] - q0) > 5e-4f) moving = true
        }
        return moving
    }

    /** Sorts the three (first, last) pairs in [r] by first, in place (no allocation per frame). */
    private fun sortRangePairs(r: IntArray) {
        for (a in 1 until 3) {
            var b = a
            while (b > 0 && r[2 * b] < r[2 * (b - 1)]) {
                val f = r[2 * b]
                val l = r[2 * b + 1]
                r[2 * b] = r[2 * (b - 1)]
                r[2 * b + 1] = r[2 * (b - 1) + 1]
                r[2 * (b - 1)] = f
                r[2 * (b - 1) + 1] = l
                b--
            }
        }
    }

    // ---- Browse --------------------------------------------------------------------------------------------------------

    /** A drag began: the camera stays where it is and from now on follows the finger. */
    fun beginBrowse() {
        val world = world ?: return
        if (!browsing) {
            browseHint = sample.activePhraseIndex.coerceIn(0, max(world.size - 1, 0))
            browseX = cameraX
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

    /**
     * Back to following the ring on the original's timed curve: 460 ms after a tap on a word, otherwise the 680 ms of its
     * Resume Sync button (our timed return after a browse uses that glide).
     */
    fun endBrowse(afterTap: Boolean = false) {
        val wasBrowsing = browsing
        browsing = false
        if (wasBrowsing || afterTap) {
            follower.beginReturn(
                if (!motion) {
                    0.0
                } else if (afterTap) {
                    TimelineCameraFollower.RETURN_AFTER_TAP_MS
                } else {
                    TimelineCameraFollower.RESUME_SYNC_RETURN_MS
                },
            )
        }
    }

    /** True when the ring is on the stage. */
    fun ringOnStage(): Boolean {
        val x = ringX - cameraX + stageWidthDp / 2.0
        val y = ringY - cameraY + anchorYDp
        return x in 0.0..stageWidthDp && y in 0.0..stageHeightDp
    }

    // ---- ExtraBold widths ------------------------------------------------------------------------------------------------

    /** True once phrase [i]'s ExtraBold widths are in ([setBoldWidths]). Its words are drawn only then, so they never move for them. */
    fun boldWidthsReady(i: Int): Boolean = boldReady.getOrElse(i) { false }

    /** Takes phrase [i]'s ExtraBold widths (dp, before the fit scale), word by word: [widthOf] is asked for each slot. */
    fun setBoldWidths(
        i: Int,
        widthOf: (Int) -> Float,
    ) {
        val world = world ?: return
        val node = world.nodes.getOrNull(i) ?: return
        if (i >= boldReady.size) return
        val offset = wordOffset[i]
        for (k in node.slots.indices) boldWidthDp[offset + k] = widthOf(k)
        boldReady[i] = true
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
            aboveDp = world.metrics.drawnRingRadiusDp * TimelineViewSpec.LAST_DOT_SCALE + world.metrics.lineStrokeDp.toDouble(),
            drawn = hitWords,
        )
    }

    // The words as drawn this frame, for the hit test (its own placer: taps come between frames, never during a draw).
    private val hitPlacer = TimelineWordPlacer()
    private val hitWords: (Int) -> TimelineWordPlacer? = { i -> if (hitPlacer.place(this, i)) hitPlacer else null }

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

    /** The scale of phrase [index]'s words; see [timelinePhraseScale]. */
    fun phraseScale(index: Int): Float = timelinePhraseScale(index, focusIndex, sample.activePhraseIndex, connectorEased, browsing)

    /** The alpha of phrase [index]'s words apart from their reveal; see [timelinePhraseAlpha]. */
    fun phraseAlpha(index: Int): Float = timelinePhraseAlpha(index, sample.activePhraseIndex, connectorEased, onConnector, browsing)
}
