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

    /** A plan with every awkward join: tight phrases, one-word lines, short and long gaps, instrumentals, a right-to-left line. */
    private fun awkwardPlan() =
        planOf(
            lyric(0, 1000, 4000),
            lyric(1, 4000, 4300, wordCount = 1),
            lyric(2, 4300, 4500, wordCount = 1),
            lyric(3, 5400, 8000),
            lyric(4, 10_500, 12_000, rtl = true),
            instrumental(5, 12_000, 20_000),
            lyric(6, 20_000, 23_000),
            lyric(7, 29_000, 31_000, rtl = true),
            instrumental(8, 31_000, 36_000),
        )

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
    fun theRingNeverStopsAtTheCornersOfTheConnector() {
        val w = world(planOf(lyric(0, 0, 3000), lyric(1, 4000, 6000)))
        var previous = TimelineCamera.ringPose(w, sample(0, 2, 1f, 0.2f)).point
        var minStep = Double.MAX_VALUE
        for (k in 201..800) {
            val p = TimelineCamera.ringPose(w, sample(0, 2, 1f, k / 1000f)).point
            minStep = minOf(minStep, dist(p, previous))
            previous = p
        }
        assertTrue(minStep > 0.0, "moves at every step in the middle of the run")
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

    // --- no jumps while playing ---

    @Test
    fun theRingAndTheCameraNeverJumpBetweenTwoMilliseconds() {
        val plan = awkwardPlan()
        val w = world(plan)
        val interp = TimelineInterpolator(plan.phrases)
        var previousRing: WorldPoint? = null
        var previousCam: WorldPoint? = null
        var worst = 0.0
        var worstAt = 0L
        for (pos in 0L..40_000L) {
            val s = interp.sample(pos)
            val ring = TimelineCamera.ringPose(w, s).point
            val cam = TimelineCamera.cameraTarget(w, s, ring, viewport)
            previousRing?.let {
                val d = maxOf(dist(it, ring), dist(previousCam!!, cam))
                if (d > worst) {
                    worst = d
                    worstAt = pos
                }
            }
            previousRing = ring
            previousCam = cam
        }
        assertTrue(worst < 6.0, "largest step between two milliseconds was $worst dp at $worstAt ms")
    }

    @Test
    fun noJumpAtTheBoundariesOfVeryShortPhrases() {
        val first = lyric(0, 0, 1000)
        val zero = lyric(1, 1000, 1000 + 120, wordCount = 3)
        val plan = planOf(first, zero, lyric(2, 1120, 3000))
        val w = world(plan)
        val interp = TimelineInterpolator(plan.phrases)
        for (boundary in listOf(1000L, 1120L)) {
            val before = TimelineCamera.ringPose(w, interp.sample(boundary - 1)).point
            val after = TimelineCamera.ringPose(w, interp.sample(boundary)).point
            assertTrue(dist(before, after) < 6.0, "jump of ${dist(before, after)} at $boundary")
        }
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

    // --- the follower ---

    private fun stepSteady(
        f: TimelineCameraFollower,
        from: Int,
        frames: Int,
        speedPerFrame: Double = 1.0,
    ): WorldPoint {
        var out = WorldPoint(0.0, 0.0)
        for (i in from until from + frames) {
            val pos = 1000.0 + 16.0 * i
            out = f.step(1000L + 16L * i, pos, WorldPoint(i * speedPerFrame, -i * 0.5), planVersion = 1)
        }
        return out
    }

    @Test
    fun whilePlayingTheCameraIsExactlyTheTarget() {
        val f = TimelineCameraFollower()
        for (i in 0 until 200) {
            val target = WorldPoint(i * 1.5, -i * 0.7)
            val out = f.step(1000L + 16L * i, 1000.0 + 16.0 * i, target, 1)
            assertEquals(target, out)
            assertFalse(f.glidingFromJump)
        }
    }

    @Test
    fun aNearSeekStartsExactlyWhereTheCameraWasAndGlidesToTheNewTarget() {
        val f = TimelineCameraFollower()
        val before = stepSteady(f, 0, 50)
        val newTarget = WorldPoint(before.x + 300.0, before.y - 140.0)
        val first = f.step(1000L + 16L * 50, 31_000.0, newTarget, 1)
        assertTrue(f.glidingFromJump)
        assertTrue(dist(first, before) < 1e-9, "the frame after the seek looks like the frame before")
        var previousGap = dist(first, newTarget)
        for (k in 1..40) {
            val out = f.step(1000L + 16L * 50 + 16L * k, 31_000.0 + 16.0 * k, newTarget, 1)
            val gap = dist(out, newTarget)
            assertTrue(gap <= previousGap + 1e-9, "closes in monotonically")
            previousGap = gap
        }
        assertEquals(newTarget, f.step(1000L + 16L * 50 + 16L * 41, 31_000.0 + 16.0 * 41, newTarget, 1), "settled exactly")
    }

    @Test
    fun aSeekAcrossTheWholeSongSlidesInFromAtMostTheCarryLimit() {
        val f = TimelineCameraFollower(settleMs = 520, maxCarryDp = 900.0)
        stepSteady(f, 0, 10)
        val far = WorldPoint(500_000.0, -250_000.0)
        val out = f.step(2000L, 900_000.0, far, 1)
        assertEquals(900.0, dist(out, far), 1e-6)
    }

    @Test
    fun aBackwardSeekIsDetected() {
        val f = TimelineCameraFollower()
        stepSteady(f, 0, 20)
        f.step(1400L, 500.0, WorldPoint(-200.0, 50.0), 1)
        assertTrue(f.glidingFromJump)
    }

    @Test
    fun aPausedPlayerAndALongFrameHitchAreNotSeeks() {
        val f = TimelineCameraFollower()
        f.step(0L, 5000.0, WorldPoint(10.0, 10.0), 1)
        f.step(16L, 5000.0, WorldPoint(10.0, 10.0), 1)
        assertFalse(f.glidingFromJump)
        f.step(716L, 5000.0, WorldPoint(10.0, 10.0), 1)
        assertFalse(f.glidingFromJump, "a 700 ms stall while paused")
        f.step(1216L, 5500.0, WorldPoint(40.0, 14.0), 1)
        assertFalse(f.glidingFromJump, "playback caught up after a 500 ms hitch")
    }

    @Test
    fun aLyricOffsetChangeGlidesInsteadOfJumping() {
        val f = TimelineCameraFollower()
        val before = stepSteady(f, 0, 30)
        val out = f.step(1000L + 16L * 30, 1000.0 + 16.0 * 30, WorldPoint(before.x + 120.0, before.y - 70.0), planVersion = 2)
        assertTrue(f.glidingFromJump)
        assertTrue(dist(out, before) < 1e-9)
    }

    @Test
    fun aSecondSeekInTheMiddleOfAGlideAlsoStartsWhereTheCameraIs() {
        val f = TimelineCameraFollower()
        val start = stepSteady(f, 0, 10)
        f.step(2000L, 40_000.0, WorldPoint(start.x + 400, start.y), 1)
        val mid = f.step(2100L, 40_100.0, WorldPoint(start.x + 400, start.y), 1)
        val out = f.step(2116L, 5000.0, WorldPoint(start.x - 300, start.y + 80), 1)
        assertTrue(dist(out, mid) < 1e-6, "starts exactly where the camera was")
    }

    @Test
    fun resetPlacesTheCameraOnTheTarget() {
        val f = TimelineCameraFollower()
        stepSteady(f, 0, 10)
        f.reset()
        val t = WorldPoint(1234.0, -55.0)
        assertEquals(t, f.step(9999L, 1.0, t, 7))
    }

    @Test
    fun timeRunningBackwardsNeverCrashes() {
        val f = TimelineCameraFollower()
        f.step(5000L, 100.0, WorldPoint(1.0, 1.0), 1)
        val out = f.step(4000L, 100.0, WorldPoint(1.0, 1.0), 1)
        assertTrue(out.x.isFinite() && out.y.isFinite())
    }

    // --- floating-point stability ---

    @Test
    fun aConnectorFarFromTheOriginHasTheSameShapeAsOneNearIt() {
        val n = 20_000
        val plan = TimelinePlan((0 until n).map { lyric(it, it * 4000L, it * 4000L + 2500, wordCount = 2) })
        val w = TimelineWorldLayout.build(plan, plan.phrases.map { listOf(50f, 50f) }, m)

        fun relative(i: Int): List<WorldPoint> =
            (0..20).map { k ->
                val ring = TimelineCamera.ringPose(w, sample(i, 1, 1f, k / 20f)).point
                WorldPoint(ring.x - w.nodes[i].entryX, ring.y - w.nodes[i].y)
            }
        val near = relative(3)
        val far = relative(n - 2)
        near.zip(far).forEach { (a, b) -> assertTrue(dist(a, b) < 1e-6, "drift ${dist(a, b)}") }
    }

    @Test
    fun theFollowerKeepsSubPixelPrecisionTwoMillionDpFromTheOrigin() {
        val f = TimelineCameraFollower()
        val base = 2_000_000.0
        for (i in 0 until 100) {
            val target = WorldPoint(base + i * 0.1, -base - i * 0.05)
            val out = f.step(16L * i, 16.0 * i, target, 1)
            assertEquals(target.x, out.x, 1e-9)
            assertEquals(target.y, out.y, 1e-9)
        }
    }
}
