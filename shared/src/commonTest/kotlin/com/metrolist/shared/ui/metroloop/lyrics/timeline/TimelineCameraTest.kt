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
        // a connector crosses about 240 dp; at its fastest the eased ring moves a little over 2 dp per ms
        assertTrue(r.maxRingSpeed < 3.0, "ring moved ${r.maxRingSpeed} dp in 1 ms at ${r.maxRingAt} ms")
        assertTrue(r.maxCameraSpeed < 3.0, "camera target moved ${r.maxCameraSpeed} dp in 1 ms at ${r.maxCameraAt} ms")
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

    // --- the follower ---

    private fun stepSteady(
        f: TimelineCameraFollower,
        from: Int,
        frames: Int,
    ): WorldPoint {
        var out = WorldPoint(0.0, 0.0)
        for (i in from until from + frames) {
            out = f.step(1000L + 16L * i, 1000.0 + 16.0 * i, WorldPoint(i * 1.0, -i * 0.5), planVersion = 1)
        }
        return out
    }

    /** The frame after [last] at a position that jumped: [shift] away from where the camera was. */
    private fun jumpFrame(
        f: TimelineCameraFollower,
        last: WorldPoint,
        shift: WorldPoint,
        planVersion: Int = 1,
    ): WorldPoint = f.step(1000L + 16L * 50, 31_000.0, WorldPoint(last.x + shift.x, last.y + shift.y), planVersion)

    @Test
    fun whilePlayingTheCameraIsExactlyTheTarget() {
        val f = TimelineCameraFollower()
        for (i in 0 until 200) {
            val target = WorldPoint(i * 1.5, -i * 0.7)
            val out = f.step(1000L + 16L * i, 1000.0 + 16.0 * i, target, 1)
            assertEquals(target, out)
            assertEquals(TimelineCameraStep.TRACKING, f.lastStep)
        }
    }

    @Test
    fun aNearSeekStartsExactlyWhereTheCameraWasAndGlidesToTheNewTarget() {
        val f = TimelineCameraFollower()
        val before = stepSteady(f, 0, 50)
        val shift = WorldPoint(100.0, -60.0)
        val newTarget = WorldPoint(before.x + shift.x, before.y + shift.y)
        val first = jumpFrame(f, before, shift)
        assertEquals(TimelineCameraStep.GLIDING, f.lastStep)
        assertTrue(f.isGliding)
        assertTrue(dist(first, before) < 1e-9, "the frame after the seek looks like the frame before")
        var previousGap = dist(first, newTarget)
        for (k in 1..40) {
            val out = f.step(1000L + 16L * 50 + 16L * k, 31_000.0 + 16.0 * k, newTarget, 1)
            val gap = dist(out, newTarget)
            assertTrue(gap <= previousGap + 1e-9, "closes in monotonically")
            previousGap = gap
        }
        assertEquals(newTarget, f.step(1000L + 16L * 50 + 16L * 41, 31_000.0 + 16.0 * 41, newTarget, 1), "settled exactly")
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep)
    }

    @Test
    fun aFarSeekCutsToTheNewTargetSoTheRingIsOnScreenAtOnce() {
        val f = TimelineCameraFollower()
        val before = stepSteady(f, 0, 10)
        val far = WorldPoint(before.x + 500_000.0, before.y - 250_000.0)
        val out = f.step(2000L, 900_000.0, far, 1)
        assertEquals(far, out)
        assertEquals(TimelineCameraStep.CUT, f.lastStep)
        assertFalse(f.isGliding)
        // the next frame is plain tracking again
        assertEquals(far, f.step(2016L, 900_016.0, far, 1))
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep)
    }

    @Test
    fun theLimitBetweenGlidingAndCuttingIsAShareOfTheStageWidth() {
        val narrow = TimelineCameraFollower()
        val wide = TimelineCameraFollower()
        val a = stepSteady(narrow, 0, 10)
        stepSteady(wide, 0, 10)
        val shift = WorldPoint(300.0, 0.0)
        jumpFrame(narrow, a, shift)
        assertEquals(TimelineCameraStep.CUT, narrow.lastStep, "300 dp is more than 0.4 of a 390 dp stage")
        wide.step(1000L + 16L * 50, 31_000.0, WorldPoint(a.x + 300.0, a.y), 1, stageWidthDp = 1000.0)
        assertEquals(TimelineCameraStep.GLIDING, wide.lastStep, "but less than 0.4 of a 1000 dp stage")
    }

    @Test
    fun aSongChangeCutsEvenWhenTheNewTargetIsClose() {
        val f = TimelineCameraFollower()
        val before = stepSteady(f, 0, 30)
        f.cut()
        val target = WorldPoint(before.x + 20.0, before.y)
        assertEquals(target, f.step(1000L + 16L * 30, 1000.0 + 16.0 * 30, target, planVersion = 1))
        assertEquals(TimelineCameraStep.CUT, f.lastStep)
        assertEquals(
            TimelineCameraStep.TRACKING,
            run {
                f.step(1000L + 16L * 31, 1000.0 + 16.0 * 31, target, 1)
                f.lastStep
            },
        )
    }

    @Test
    fun leavingBrowseGlidesBackInsteadOfSnapping() {
        val f = TimelineCameraFollower()
        val before = stepSteady(f, 0, 30)
        // the finger took the camera away (same position, version and no seek)
        val browsed = WorldPoint(before.x - 120.0, before.y)
        assertEquals(browsed, f.step(1000L + 16L * 30, 1000.0 + 16.0 * 30, browsed, 1), "browsing follows exactly")
        val ringTarget = WorldPoint(before.x + 1.0, before.y - 0.5)
        f.glideFromHere()
        val out = f.step(1000L + 16L * 31, 1000.0 + 16.0 * 31, ringTarget, 1)
        assertEquals(TimelineCameraStep.GLIDING, f.lastStep)
        assertTrue(dist(out, browsed) < 1e-9, "starts where the finger left it")
        val later = f.step(1000L + 16L * 31 + 300, 1000.0 + 16.0 * 31 + 300, ringTarget, 1)
        assertTrue(dist(later, ringTarget) < dist(out, ringTarget))
    }

    @Test
    fun leavingBrowseFarAwayCutsInstead() {
        val f = TimelineCameraFollower()
        val before = stepSteady(f, 0, 30)
        f.step(1000L + 16L * 30, 1000.0 + 16.0 * 30, WorldPoint(before.x - 5000.0, before.y), 1)
        f.glideFromHere()
        f.step(1000L + 16L * 31, 1000.0 + 16.0 * 31, before, 1)
        assertEquals(TimelineCameraStep.CUT, f.lastStep)
    }

    @Test
    fun theHostsSeekTokenCountsAsASeekEvenForASmallMove() {
        val f = TimelineCameraFollower()
        val before = stepSteady(f, 0, 30)
        val t = WorldPoint(before.x + 60.0, before.y)
        val out = f.step(1000L + 16L * 30, 1000.0 + 16.0 * 30, t, 1, seekToken = 1)
        assertEquals(TimelineCameraStep.GLIDING, f.lastStep)
        assertTrue(dist(out, before) < 1e-9)
    }

    @Test
    fun aBackwardSeekIsDetected() {
        val f = TimelineCameraFollower()
        stepSteady(f, 0, 20)
        f.step(1400L, 500.0, WorldPoint(-60.0, 10.0), 1)
        assertTrue(f.lastStep != TimelineCameraStep.TRACKING)
    }

    @Test
    fun aPausedPlayerAndALongFrameHitchAreNotSeeks() {
        val f = TimelineCameraFollower()
        f.step(0L, 5000.0, WorldPoint(10.0, 10.0), 1)
        f.step(16L, 5000.0, WorldPoint(10.0, 10.0), 1)
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep)
        f.step(716L, 5000.0, WorldPoint(10.0, 10.0), 1)
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep, "a 700 ms stall while paused")
        f.step(1216L, 5500.0, WorldPoint(40.0, 14.0), 1)
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep, "playback caught up after a 500 ms hitch")
    }

    @Test
    fun aLyricOffsetChangeGlidesInsteadOfJumping() {
        val f = TimelineCameraFollower()
        val before = stepSteady(f, 0, 30)
        val out = f.step(1000L + 16L * 30, 1000.0 + 16.0 * 30, WorldPoint(before.x + 90.0, before.y - 50.0), planVersion = 2)
        assertEquals(TimelineCameraStep.GLIDING, f.lastStep)
        assertTrue(dist(out, before) < 1e-9)
    }

    @Test
    fun aSecondSeekInTheMiddleOfAGlideAlsoStartsWhereTheCameraIs() {
        val f = TimelineCameraFollower()
        val start = stepSteady(f, 0, 10)
        f.step(2000L, 40_000.0, WorldPoint(start.x + 100, start.y), 1)
        val mid = f.step(2100L, 40_100.0, WorldPoint(start.x + 100, start.y), 1)
        val out = f.step(2116L, 5000.0, WorldPoint(start.x - 30, start.y + 20), 1)
        assertEquals(TimelineCameraStep.GLIDING, f.lastStep)
        assertTrue(dist(out, mid) < 1e-6, "starts exactly where the camera was")
    }

    @Test
    fun resetPlacesTheCameraOnTheTarget() {
        val f = TimelineCameraFollower()
        stepSteady(f, 0, 10)
        f.reset()
        val t = WorldPoint(1234.0, -55.0)
        assertEquals(t, f.step(9999L, 1.0, t, 7))
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep)
    }

    @Test
    fun timeRunningBackwardsNeverCrashes() {
        val f = TimelineCameraFollower()
        f.step(5000L, 100.0, WorldPoint(1.0, 1.0), 1)
        val out = f.step(4000L, 100.0, WorldPoint(1.0, 1.0), 1)
        assertTrue(out.x.isFinite() && out.y.isFinite())
    }

    @Test
    fun realisticPlaybackThroughASongIsExactlyTheTarget() {
        val plan = relaxedPlan()
        val w = world(plan)
        val interp = TimelineInterpolator(plan.phrases)
        val f = TimelineCameraFollower()
        for (pos in 0L..plan.phrases.last().endMs) {
            val s = interp.sample(pos)
            val target = TimelineCamera.cameraTarget(w, s, TimelineCamera.ringPose(w, s).point, viewport)
            assertEquals(target, f.step(pos, pos.toDouble(), target, 1))
        }
        assertEquals(TimelineCameraStep.TRACKING, f.lastStep)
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
