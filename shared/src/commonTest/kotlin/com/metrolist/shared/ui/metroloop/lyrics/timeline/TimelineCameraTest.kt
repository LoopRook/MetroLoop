// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Timeline ring and camera maths.
package com.metrolist.shared.ui.metroloop.lyrics.timeline

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimelineCameraTest {
    private val m = PhoneMetrics
    private val viewport = 390.0

    private fun world(plan: TimelinePlan) = TimelineWorldLayout.build(plan, widthsOf(plan, 60f), m)

    private fun sample(
        phrase: Int,
        word: Int = 0,
        glide: Float = 0f,
        connector: Float = 0f,
    ) = TimelinePlaybackSample(phrase, word, 0f, glide, 0f, connector, false)

    private fun dist(
        a: WorldPoint,
        b: WorldPoint,
    ) = hypot(a.x - b.x, a.y - b.y)

    // --- ring ---

    @Test
    fun theRingSitsOnTheActiveWordCentre() {
        val w = world(planOf(lyric(0, 0, 3000), lyric(1, 3000, 6000)))
        for (word in 0..2) {
            val pose = TimelineCamera.ringPose(w, sample(0, word))
            assertEquals(w.nodes[0].slots[word].centerX, pose.point.x, 1e-9)
            assertEquals(w.nodes[0].y, pose.point.y, 1e-9)
            assertEquals(0.0, pose.curveT)
        }
    }

    @Test
    fun theLeadInWaitsOnTheFirstWord() {
        val w = world(planOf(lyric(0, 5000, 8000)))
        val pose = TimelineCamera.ringPose(w, TimelinePlaybackSample.LeadIn)
        assertEquals(w.nodes[0].slots[0].centerX, pose.point.x, 1e-9)
    }

    @Test
    fun theRingGlidesToTheNextWordOverTheLastQuarterOfTheWay() {
        val w = world(planOf(lyric(0, 0, 3000)))
        val a = w.nodes[0].slots[0].centerX
        val b = w.nodes[0].slots[1].centerX
        assertEquals(a, TimelineCamera.ringPose(w, sample(0, 0, glide = 0.76f)).point.x, 1e-6)
        assertEquals(a, TimelineCamera.ringPose(w, sample(0, 0, glide = 0.3f)).point.x, 1e-9)
        val half = TimelineCamera.ringPose(w, sample(0, 0, glide = 0.88f)).point.x
        assertTrue(half > a && half < b)
        assertEquals(b, TimelineCamera.ringPose(w, sample(0, 0, glide = 1f)).point.x, 1e-6)
    }

    @Test
    fun theRingOfAConnectorStartsOnTheLastWordAndEndsOnTheNextFirstWord() {
        val w = world(planOf(lyric(0, 0, 3000), lyric(1, 4000, 6000)))
        val last = TimelineCamera.ringPose(w, sample(0, 2, glide = 1f, connector = 0.0001f))
        assertTrue(dist(last.point, w.nodes[0].wordCenter(2)) < 0.5)
        val end = TimelineCamera.ringPose(w, sample(0, 2, glide = 1f, connector = 1f))
        assertEquals(w.nodes[1].slots[0].centerX, end.point.x, 1e-9)
        assertEquals(w.nodes[1].y, end.point.y, 1e-9)
        assertEquals(1.0, end.curveT)
    }

    @Test
    fun theConnectorPassesThroughTheExitTheCurveAndTheEntry() {
        val w = world(planOf(lyric(0, 0, 3000), lyric(1, 4000, 6000)))
        val curve = w.connectorOf(0)!!
        var previousT = 0.0
        var sawCurve = false
        for (k in 0..200) {
            val pose = TimelineCamera.ringPose(w, sample(0, 2, 1f, k / 200f))
            assertTrue(pose.curveT >= previousT - 1e-12, "curveT never goes back")
            previousT = pose.curveT
            if (pose.curveT in 0.01..0.99) {
                sawCurve = true
                assertTrue(dist(pose.point, curve.pointAt(pose.curveT)) < 1e-6, "ring is on the curve")
            }
        }
        assertTrue(sawCurve)
    }

    @Test
    fun theRingRunsTheConnectorInTheOriginalsThreeEasedSegments() {
        // As the original: to the exit by 14% of the connector, along the curve to the next entry by 85%, then to the first
        // word; each segment eased in and out.
        val w = world(planOf(lyric(0, 0, 3000), lyric(1, 4000, 6000)))
        val exit = w.nodes[0].exitPoint
        val entry = w.nodes[1].entryPoint
        assertTrue(dist(TimelineCamera.ringPose(w, sample(0, 2, 1f, 0.14f)).point, exit) < 1e-6)
        assertTrue(dist(TimelineCamera.ringPose(w, sample(0, 2, 1f, 0.85f)).point, entry) < 1e-6)
        var previousY = exit.y
        for (k in 141..850) {
            val p = TimelineCamera.ringPose(w, sample(0, 2, 1f, k / 1000f)).point
            assertTrue(p.y <= previousY + 1e-9, "the ring never climbs back on the curve")
            previousY = p.y
        }
        // eased: slow at the corners, fast in the middle of the curve
        val nearCorner =
            dist(TimelineCamera.ringPose(w, sample(0, 2, 1f, 0.141f)).point, TimelineCamera.ringPose(w, sample(0, 2, 1f, 0.142f)).point)
        val middle =
            dist(TimelineCamera.ringPose(w, sample(0, 2, 1f, 0.495f)).point, TimelineCamera.ringPose(w, sample(0, 2, 1f, 0.496f)).point)
        assertTrue(middle > nearCorner * 5)
    }

    @Test
    fun theRingRunsRightToLeftThroughARightToLeftPhrase() {
        val plan = TimelinePlan(planOf(lyric(0, 0, 3000), lyric(1, 3000, 6000)).phrases.map { it.copy(isRtl = true) })
        val w = world(plan)
        val x = (0..2).map { TimelineCamera.ringPose(w, sample(0, it)).point.x }
        assertTrue(x[0] > x[1] && x[1] > x[2])
    }

    // --- camera target ---

    @Test
    fun aNarrowPhraseIsCentredMoreThanItIsFollowed() {
        val w = world(planOf(lyric(0, 0, 1000, wordCount = 1), lyric(1, 1000, 2000, wordCount = 1)))
        val node = w.nodes[0]
        val ring = WorldPoint(node.midX + 30, node.y)
        val target = TimelineCamera.cameraTarget(w, sample(0), ring, viewport)
        val follow = (node.widthDp / (0.62 * viewport)).coerceIn(0.45, 0.88)
        val expected = node.midX + (ring.x + viewport * 0.04 - node.midX) * follow
        assertEquals(expected, target.x, 1e-9)
        assertEquals(ring.y, target.y)
    }

    @Test
    fun aWidePhraseFollowsTheRingAlmostCompletely() {
        val plan = TimelinePlan(listOf(lyric(0, 0, 9000, wordCount = 8)))
        val w = TimelineWorldLayout.build(plan, listOf(List(8) { 90f }), m)
        val node = w.nodes[0]
        val ring = WorldPoint(node.slots[6].centerX, node.y)
        val target = TimelineCamera.cameraTarget(w, sample(0, 6), ring, viewport)
        assertEquals(ring.x + viewport * 0.04, target.x, abs(ring.x - node.midX) * 0.13 + 1e-6)
    }

    @Test
    fun theCameraLeadsTheRingInTheDirectionTheLineReads() {
        val ltr = world(planOf(lyric(0, 0, 3000)))
        val rtl = world(TimelinePlan(listOf(lyric(0, 0, 3000, rtl = true))))
        val l = TimelineCamera.cameraTarget(ltr, sample(0, 1), ltr.nodes[0].wordCenter(1), viewport)
        val r = TimelineCamera.cameraTarget(rtl, sample(0, 1), rtl.nodes[0].wordCenter(1), viewport)
        assertTrue(l.x > ltr.nodes[0].midX, "leads rightwards when the line reads rightwards")
        assertEquals(-l.x, r.x, 1e-9)
    }

    @Test
    fun theCameraAtTheEndOfAConnectorIsTheCameraOfTheNextPhraseStart() {
        val w = world(planOf(lyric(0, 0, 3000), lyric(1, 4000, 6000)))
        val s1 = sample(0, 2, 1f, 1f)
        val ring1 = TimelineCamera.ringPose(w, s1).point
        val cam1 = TimelineCamera.cameraTarget(w, s1, ring1, viewport)
        val s2 = sample(1, 0, 0f, 0f)
        val ring2 = TimelineCamera.ringPose(w, s2).point
        val cam2 = TimelineCamera.cameraTarget(w, s2, ring2, viewport)
        assertTrue(dist(cam1, cam2) < 1e-9, "no jump when the next phrase takes over")
        assertTrue(dist(ring1, ring2) < 1e-9)
    }

    @Test
    fun browsingFollowsTheFingerAlongTheRibbon() {
        val w = world(planOf(lyric(0, 0, 2000), lyric(1, 2000, 4000)))
        val t = TimelineCamera.browseTarget(w, w.nodes[1].entryX + 5)
        assertEquals(w.nodes[1].entryX + 5, t.x)
        assertEquals(w.nodes[1].y, t.y, 1e-9)
    }

    // --- no jumps while playing (the raw target; the follower is tested below) ---

    /** Realistic timing: every phrase's last word lasts at least 600 ms, gaps of several lengths, instrumentals, RTL lines. */
    private fun relaxedPlan() =
        planOf(
            lyric(0, 1000, 5000),
            lyric(1, 5000, 7400, wordCount = 2),
            lyric(2, 8000, 11_000),
            lyric(3, 12_500, 15_000, wordCount = 4),
            lyric(4, 17_500, 20_000, rtl = true),
            instrumental(5, 20_000, 28_000),
            lyric(6, 28_000, 31_000),
            lyric(7, 37_000, 40_000, rtl = true),
            instrumental(8, 40_000, 45_000),
        )

    /** Phrases of 120 to 400 ms that abut, one-word lines, and a last word of 90 ms. */
    private fun shortPlan() =
        planOf(
            lyric(0, 1000, 4000),
            lyric(1, 4000, 4300, wordCount = 1),
            lyric(2, 4300, 4420, wordCount = 1),
            lyric(3, 4420, 4600, wordCount = 2),
            lyric(4, 4600, 5200, wordCount = 3),
            lyric(5, 5200, 7000),
        )

    private class Scan(
        val maxRingSpeed: Double,
        val maxRingAt: Long,
        val maxCameraSpeed: Double,
        val maxCameraAt: Long,
    )

    private fun scan(plan: TimelinePlan): Scan {
        val w = world(plan)
        val interp = TimelineInterpolator(plan.phrases)
        var previousRing: WorldPoint? = null
        var previousCam: WorldPoint? = null
        var ring = 0.0
        var ringAt = 0L
        var cam = 0.0
        var camAt = 0L
        for (pos in 0L..plan.phrases.last().endMs + 2000) {
            val s = interp.sample(pos)
            val r = TimelineCamera.ringPose(w, s).point
            val c = TimelineCamera.cameraTarget(w, s, r, viewport)
            previousRing?.let {
                if (dist(it, r) > ring) {
                    ring = dist(it, r)
                    ringAt = pos
                }
            }
            previousCam?.let {
                if (dist(it, c) > cam) {
                    cam = dist(it, c)
                    camAt = pos
                }
            }
            previousRing = r
            previousCam = c
        }
        return Scan(ring, ringAt, cam, camAt)
    }

    @Test
    fun theRingAndTheCameraTargetMoveSmoothlyEveryMillisecondOfARealisticSong() {
        val r = scan(relaxedPlan())
        // As the original, the ring runs the S curve in 71% of the connector under an ease-in-out whose peak is about 2.4x its
        // mean speed, so on a tight connector (the last 28% of a 500 ms word) it peaks near 3.6 dp per ms. It is the marker,
        // not the camera; the camera is smoothed (tested below). A teleport would be tens of dp in 1 ms.
        assertTrue(r.maxRingSpeed < 5.0, "ring moved ${r.maxRingSpeed} dp in 1 ms at ${r.maxRingAt} ms")
        // The raw camera target follows that ring; what is drawn is the smoothed camera, held to 16 dp a frame below.
        assertTrue(r.maxCameraSpeed < 5.0, "camera target moved ${r.maxCameraSpeed} dp in 1 ms at ${r.maxCameraAt} ms")
        // and it actually travels: a bound that is never reached would prove nothing
        assertTrue(r.maxRingSpeed > 0.3)
    }

    @Test
    fun shortPhrasesCompressTheConnectorButStayContinuous() {
        // a last word of 90 ms keeps its dwell, so the connector is squeezed into 27 ms: fast (about 20 dp per ms) but never a teleport
        val r = scan(shortPlan())
        assertTrue(r.maxRingSpeed < 30.0, "ring moved ${r.maxRingSpeed} dp in 1 ms at ${r.maxRingAt} ms")
        assertTrue(r.maxCameraSpeed < 30.0, "camera target moved ${r.maxCameraSpeed} dp in 1 ms at ${r.maxCameraAt} ms")
        assertTrue(r.maxRingSpeed > 3.0, "the compression is real: this fixture is the fast case")
    }

    @Test
    fun aShortLastWordKeepsTheRingForMostOfItsTime() {
        val plan = shortPlan()
        val interp = TimelineInterpolator(plan.phrases)
        for (index in 1..4) {
            val p = plan.phrases[index]
            val word = p.words.last()
            val seventy = word.startMs + 0.7 * (word.endMs - word.startMs)
            var pos = word.startMs.toDouble()
            while (pos < seventy - 1) {
                val s = interp.sample(pos)
                assertTrue(s.activePhraseIndex == index && s.connectorFraction == 0f, "phrase $index left its last word early at $pos")
                pos += 1.0
            }
        }
    }

    @Test
    fun noRailOrConnectorFieldJumpsInsideAPhrase() {
        val plan = relaxedPlan()
        val interp = TimelineInterpolator(plan.phrases)
        var previous = interp.sample(0)
        for (pos in 1L..plan.phrases.last().endMs + 1000) {
            val s = interp.sample(pos)
            if (s.activePhraseIndex == previous.activePhraseIndex && !s.isLeadInBeforeStart) {
                assertTrue(abs(s.phraseRailFraction - previous.phraseRailFraction) < 0.02f, "rail jumped at $pos ms")
                assertTrue(abs(s.connectorFraction - previous.connectorFraction) < 0.02f, "connector jumped at $pos ms")
                assertTrue(s.phraseRailFraction >= previous.phraseRailFraction - 1e-6f, "rail went back at $pos ms")
            }
            previous = s
        }
    }

    @Test
    fun noJumpAtTheBoundariesOfVeryShortPhrases() {
        val plan = shortPlan()
        val w = world(plan)
        val interp = TimelineInterpolator(plan.phrases)
        for (boundary in plan.phrases.drop(1).map { it.startMs }) {
            val before = TimelineCamera.ringPose(w, interp.sample(boundary - 1)).point
            val after = TimelineCamera.ringPose(w, interp.sample(boundary)).point
            assertTrue(dist(before, after) < 30.0, "jump of ${dist(before, after)} at $boundary")
        }
    }

    @Test
    fun anEmptyWorldAndOddSamplesNeverCrash() {
        val empty = TimelineWorld(emptyList(), m)
        val pose = TimelineCamera.ringPose(empty, TimelinePlaybackSample.LeadIn)
        assertEquals(WorldPoint(0.0, 0.0), pose.point)
        assertEquals(pose.point, TimelineCamera.cameraTarget(empty, TimelinePlaybackSample.LeadIn, pose.point, viewport))
        val w = world(planOf(lyric(0, 0, 1000)))
        val wild = sample(99, 99, glide = 5f, connector = 3f)
        val p = TimelineCamera.ringPose(w, wild)
        assertTrue(p.point.x.isFinite() && p.point.y.isFinite())
        assertTrue(TimelineCamera.cameraTarget(w, wild, p.point, 0.0).x.isFinite())
    }

    @Test
    fun browsingMovesTheCameraOppositeToTheFinger() {
        assertEquals(400.0, TimelineCamera.browseCameraX(500.0, 100.0))
        assertEquals(600.0, TimelineCamera.browseCameraX(500.0, -100.0))
    }

    // --- cubic curve ---

    @Test
    fun theSubCurveEndsWhereTheCurveIsAtThatParameter() {
        val c = CubicCurve.sConnector(WorldPoint(0.0, 0.0), WorldPoint(100.0, -70.0))
        for (t in listOf(0.0, 0.2, 0.5, 0.9, 1.0)) {
            val sub = c.subCurve(t)
            assertTrue(dist(sub.p3, c.pointAt(t)) < 1e-12)
            assertTrue(dist(sub.pointAt(0.5), c.pointAt(t * 0.5)) < 1e-9, "same shape at t=$t")
        }
        assertTrue(dist(c.subCurve(1.0).pointAt(0.37), c.pointAt(0.37)) < 1e-9)
    }

    @Test
    fun theConnectorLeavesAndArrivesHorizontally() {
        val c = CubicCurve.sConnector(WorldPoint(10.0, 0.0), WorldPoint(110.0, -70.0))
        assertEquals(c.p0.y, c.p1.y)
        assertEquals(c.p3.y, c.p2.y)
        assertEquals(c.p1.x, c.p2.x)
        assertEquals(60.0, c.p1.x)
    }

    @Test
    fun arcLengthIsExactForAStraightLineAndInvertible() {
        val line = CubicCurve(WorldPoint(0.0, 0.0), WorldPoint(10.0, 0.0), WorldPoint(20.0, 0.0), WorldPoint(30.0, 0.0))
        assertEquals(30.0, line.length, 1e-9)
        assertEquals(0.5, line.parameterAtDistance(15.0), 1e-9)
        val s = CubicCurve.sConnector(WorldPoint(0.0, 0.0), WorldPoint(100.0, -70.0))
        var previous = -1.0
        for (k in 0..50) {
            val t = s.parameterAtDistance(s.length * k / 50)
            assertTrue(t >= previous)
            previous = t
        }
        assertEquals(0.0, s.parameterAtDistance(-5.0))
        assertEquals(1.0, s.parameterAtDistance(1e9))
        assertEquals(0.5, s.parameterAtDistance(s.length / 2), 0.02)
    }

    // --- the follower (the original's exponential camera) ---

    private val stepDrop = m.stepDropDp.toDouble()

    private fun follower(at: WorldPoint = WorldPoint(0.0, 0.0)): TimelineCameraFollower =
        TimelineCameraFollower().also { it.step(0.0, at, browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop) }

    @Test
    fun theFirstStepPlacesTheCameraOnItsTarget() {
        val f = TimelineCameraFollower()
        val p = f.step(5000.0, WorldPoint(120.0, -80.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(WorldPoint(120.0, -80.0), p)
        assertEquals(TimelineCameraStep.CUT, f.lastStep)
    }

    @Test
    fun whileTrackingTheCameraClosesTheGapExponentially() {
        val f = follower()
        val p = f.step(16.0, WorldPoint(40.0, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        val share = 1.0 - kotlin.math.exp(-TimelineCameraFollower.FOLLOW_RATE * 0.016)
        assertEquals(40.0 * share, p.x, 1e-9)
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep)
        // and it gets there: after two seconds of frames the gap is 40 exp(-8.2 x 2) dp, well under a thousandth
        var q = p
        for (k in 2..125) q = f.step(16.0 * k, WorldPoint(40.0, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertTrue(abs(q.x - 40.0) < 1e-3, "still ${40.0 - q.x} dp away")
    }

    @Test
    fun browsingFollowsTheFingerAtTheFasterRate() {
        val f = follower()
        val p = f.step(16.0, WorldPoint(40.0, 0.0), browsing = true, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(40.0 * (1.0 - kotlin.math.exp(-TimelineCameraFollower.BROWSE_RATE * 0.016)), p.x, 1e-9)
    }

    @Test
    fun aFarTargetIsACut() {
        // more than 3.2 steps down
        val down = follower()
        down.step(16.0, WorldPoint(0.0, -3.3 * stepDrop), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(TimelineCameraStep.CUT, down.lastStep)
        val nearDown = follower()
        nearDown.step(16.0, WorldPoint(0.0, -3.1 * stepDrop), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(TimelineCameraStep.TRACKING, nearDown.lastStep)
        // more than 2.4 stage widths across
        val across = follower()
        across.step(16.0, WorldPoint(2.5 * viewport, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(TimelineCameraStep.CUT, across.lastStep)
        val nearAcross = follower()
        nearAcross.step(16.0, WorldPoint(2.3 * viewport, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(TimelineCameraStep.TRACKING, nearAcross.lastStep)
    }

    @Test
    fun aFarTargetWhileBrowsingIsFollowedNotCut() {
        val f = follower()
        f.step(16.0, WorldPoint(0.0, -10 * stepDrop), browsing = true, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep)
    }

    @Test
    fun aSongChangeCutsEvenWhenTheNewTargetIsClose() {
        val f = follower()
        f.cut()
        val p = f.step(16.0, WorldPoint(5.0, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(WorldPoint(5.0, 0.0), p)
        assertEquals(TimelineCameraStep.CUT, f.lastStep)
        // only once
        f.step(32.0, WorldPoint(10.0, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep)
    }

    @Test
    fun withReducedMotionTheCameraIsAlwaysOnItsTarget() {
        val f = follower()
        val p = f.step(16.0, WorldPoint(40.0, -20.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop, motion = false)
        assertEquals(WorldPoint(40.0, -20.0), p)
    }

    @Test
    fun theReturnAfterBrowsingStartsWhereTheCameraIsAndArrivesOnTime() {
        val f = follower(WorldPoint(300.0, 0.0))
        f.beginReturn(TimelineCameraFollower.RETURN_AFTER_BROWSE_MS)
        val target = WorldPoint(0.0, 0.0)
        val start = f.step(1000.0, target, browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(300.0, start.x, 1e-9, "the first frame of the return is where the camera was")
        assertEquals(TimelineCameraStep.RETURNING, f.lastStep)
        val half =
            f.step(
                1000.0 + TimelineCameraFollower.RETURN_AFTER_BROWSE_MS / 2,
                target,
                browsing = false,
                stageWidthDp = viewport,
                stepDropDp = stepDrop,
            )
        assertTrue(half.x in 1.0..299.0, "on the way at half time (${half.x})")
        val end =
            f.step(
                1000.0 + TimelineCameraFollower.RETURN_AFTER_BROWSE_MS,
                target,
                browsing = false,
                stageWidthDp = viewport,
                stepDropDp = stepDrop,
            )
        assertEquals(0.0, end.x, 1e-9)
        assertFalse(f.isReturning)
    }

    @Test
    fun aReturnFromFarAwayIsStillAGlideNotACut() {
        val f = follower(WorldPoint(10 * viewport, -10 * stepDrop))
        f.beginReturn(TimelineCameraFollower.RETURN_AFTER_TAP_MS)
        f.step(16.0, WorldPoint(0.0, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(TimelineCameraStep.RETURNING, f.lastStep)
    }

    @Test
    fun resetPlacesTheCameraOnTheTarget() {
        val f = follower()
        f.reset()
        val p = f.step(16.0, WorldPoint(33.0, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(WorldPoint(33.0, 0.0), p)
    }

    @Test
    fun theFrameTimeIsClampedAndTimeRunningBackwardsNeverCrashes() {
        val f = follower()
        f.step(10_000.0, WorldPoint(1.0, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(TimelineCameraFollower.MAX_DT_SECONDS, f.lastDtSeconds)
        f.step(5_000.0, WorldPoint(2.0, 0.0), browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
        assertEquals(TimelineCameraFollower.MIN_DT_SECONDS, f.lastDtSeconds)
    }

    /** The camera at 60 fps over a song, fed the real camera target: the largest move between two frames. */
    private fun maxFrameMoves(plan: TimelinePlan): Pair<Double, Double> {
        val w = world(plan)
        val interp = TimelineInterpolator(plan.phrases)
        val f = TimelineCameraFollower()
        var previousCam: WorldPoint? = null
        var previousTarget: WorldPoint? = null
        var camMax = 0.0
        var targetMax = 0.0
        var t = 0.0
        while (t < plan.phrases.last().endMs + 1500) {
            val s = interp.sample(t.toLong())
            val target = TimelineCamera.cameraTarget(w, s, TimelineCamera.ringPose(w, s).point, viewport)
            val cam = f.step(t, target, browsing = false, stageWidthDp = viewport, stepDropDp = stepDrop)
            previousCam?.let { camMax = maxOf(camMax, dist(it, cam)) }
            previousTarget?.let { targetMax = maxOf(targetMax, dist(it, target)) }
            previousCam = cam
            previousTarget = target
            t += 1000.0 / 60.0
        }
        return camMax to targetMax
    }

    @Test
    fun theSmoothedCameraNeverWhipsOnTightConnectors() {
        // Short phrases squeeze a connector into a few frames, so the raw target leaps; the smoothed camera spreads the leap
        // over the following frames (review part 1, M1: 62.6 dp in one frame before the smoothing).
        // An exponential follower never moves faster than its target, and it spreads a leap: its largest move is well under
        // the target's largest one.
        val (cam, target) = maxFrameMoves(shortPlan())
        assertTrue(target > 30.0, "the fixture is the fast case (target moved $target dp in a frame)")
        assertTrue(cam <= target + 1e-9, "camera $cam dp outran its target $target dp")
        assertTrue(cam < 0.6 * target, "camera moved $cam dp in one frame for a target leap of $target dp")
        val (relaxedCam, relaxedTarget) = maxFrameMoves(relaxedPlan())
        assertTrue(relaxedCam < 16.0, "camera moved $relaxedCam dp in one frame on a relaxed song (target $relaxedTarget dp)")
    }
}
