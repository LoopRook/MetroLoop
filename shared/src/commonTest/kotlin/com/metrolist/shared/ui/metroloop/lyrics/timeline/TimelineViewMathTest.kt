package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimelineViewMathTest {
    private fun estimatedLyric(
        index: Int,
        start: Long,
        end: Long,
        wordCount: Int = 4,
    ): TimelinePhrase {
        val base = lyric(index, start, end, wordCount)
        return base.copy(timing = LineTiming.ESTIMATED, words = base.words.map { it.copy(estimated = true) })
    }

    private fun worldOf(plan: TimelinePlan): TimelineWorld = TimelineWorldLayout.build(plan, widthsOf(plan), PhoneMetrics, 390.0)

    // ---- Focus ---------------------------------------------------------------------------------------------------------

    @Test
    fun focusScaleIsFullAtTheFocusAndFallsSmoothlyToTheFloor() {
        assertEquals(1f, timelineFocusScale(0f))
        assertEquals(TimelineViewSpec.FOCUS_SCALE_NEAR, timelineFocusScale(1f), 1e-6f)
        assertEquals(TimelineViewSpec.FOCUS_SCALE_FAR, timelineFocusScale(2f), 1e-6f)
        assertEquals(TimelineViewSpec.FOCUS_SCALE_FAR, timelineFocusScale(7f), 1e-6f)
        var previous = timelineFocusScale(0f)
        var d = 0f
        while (d <= 4f) {
            val s = timelineFocusScale(d)
            assertTrue(s <= previous + 1e-6f, "scale must not grow with distance (d=$d)")
            assertTrue(abs(s - previous) < 0.01f, "scale must be continuous (d=$d)")
            previous = s
            d += 0.01f
        }
    }

    @Test
    fun focusAlphaFallsWithDistanceAndNeverReachesZero() {
        var previous = timelineFocusAlpha(0f)
        assertEquals(TimelineViewSpec.ALPHA_ACTIVE, previous)
        var d = 0f
        while (d <= 6f) {
            val a = timelineFocusAlpha(d)
            assertTrue(a <= previous + 1e-6f)
            assertTrue(a >= TimelineViewSpec.ALPHA_FAR - 1e-6f)
            assertTrue(abs(a - previous) < 0.01f)
            previous = a
            d += 0.01f
        }
        assertTrue(timelineTrackAlpha(10f) > timelineFocusAlpha(10f), "tracks stay more visible than far words")
    }

    @Test
    fun focusMovesToTheNextPhraseAsTheRingCrossesTheConnector() {
        assertEquals(0f, timelineFocusDistance(3, 3, 0f))
        assertEquals(1f, timelineFocusDistance(4, 3, 0f))
        assertEquals(0f, timelineFocusDistance(4, 3, 1f), 1e-6f)
        assertEquals(0.5f, timelineFocusDistance(4, 3, 0.5f), 1e-6f)
        assertEquals(timelineFocusDistance(3, 3, 0.5f), timelineFocusDistance(4, 3, 0.5f), 1e-6f)
        // Out-of-range connector shares are clamped.
        assertEquals(0f, timelineFocusDistance(4, 3, 3f), 1e-6f)
    }

    // ---- Word growth and light -----------------------------------------------------------------------------------------

    @Test
    fun aWordGrowsInsideItsTimeAndSettlesAfterIt() {
        assertEquals(0f, timelineWordGrowth(999.0, 1000, 2000, snap = false))
        assertEquals(1f, timelineWordGrowth(1500.0, 1000, 2000, snap = false), 1e-6f)
        assertEquals(0f, timelineWordGrowth(2000.0 + TimelineViewSpec.GROW_OUT_MS, 1000, 2000, snap = false), 1e-6f)
        var previous = 0f
        var t = 900.0
        while (t < 2600.0) {
            val g = timelineWordGrowth(t, 1000, 2000, snap = false)
            assertTrue(g in 0f..1f)
            assertTrue(abs(g - previous) < 0.03f, "growth must ease, not jump (t=$t)")
            previous = g
            t += 1.0
        }
    }

    @Test
    fun reducedMotionGrowthIsAStepInsideTheWord() {
        assertEquals(0f, timelineWordGrowth(999.0, 1000, 2000, snap = true))
        assertEquals(1f, timelineWordGrowth(1000.0, 1000, 2000, snap = true))
        assertEquals(1f, timelineWordGrowth(1999.0, 1000, 2000, snap = true))
        assertEquals(0f, timelineWordGrowth(2000.0, 1000, 2000, snap = true))
    }

    @Test
    fun aZeroLengthWordStillShowsItsGrowth() {
        assertTrue(timelineWordGrowth(1000.0 + TimelineViewSpec.GROW_IN_MS, 1000, 1000, snap = false) > 0.99f)
        assertEquals(1f, timelineWordGrowth(1010.0, 1000, 1000, snap = true))
    }

    @Test
    fun aWordLightsFromItsStartAndStaysLit() {
        assertEquals(0f, timelineWordLight(999.0, 1000, snap = false))
        assertEquals(1f, timelineWordLight(1000.0 + TimelineViewSpec.LIGHT_IN_MS, 1000, snap = false), 1e-6f)
        assertEquals(1f, timelineWordLight(90_000.0, 1000, snap = false), 1e-6f)
        assertEquals(1f, timelineWordLight(1000.0, 1000, snap = true))
        var previous = 0f
        var t = 990.0
        while (t < 1300.0) {
            val l = timelineWordLight(t, 1000, snap = false)
            assertTrue(l >= previous)
            previous = l
            t += 1.0
        }
    }

    // ---- Estimated (line-only) ring --------------------------------------------------------------------------------------

    @Test
    fun anEstimatedRingRunsLinearlyBetweenWordCentres() {
        val plan = planOf(estimatedLyric(0, 0, 4000), lyric(1, 4100, 6000))
        val world = worldOf(plan)
        val node = world.nodes[0]
        val interp = TimelineInterpolator(plan.phrases)
        // Halfway between the starts of words 0 and 1, the ring is halfway between their centres.
        val half = interp.sample(500L)
        assertEquals(0, half.activeWordIndex)
        val expected = (node.slots[0].centerX + node.slots[1].centerX) / 2.0
        assertEquals(expected, timelineEstimatedRingX(node, half), 1e-6)
        // Equal steps in time give equal steps in x inside one word (no easing, no dwell).
        val a = timelineEstimatedRingX(node, interp.sample(100L))
        val b = timelineEstimatedRingX(node, interp.sample(200L))
        val c = timelineEstimatedRingX(node, interp.sample(300L))
        assertEquals(b - a, c - b, 1e-6)
        assertTrue(b > a)
    }

    @Test
    fun anEstimatedRingIsMonotoneAndEndsWhereTheConnectorStarts() {
        val plan = planOf(estimatedLyric(0, 0, 4000), lyric(1, 4050, 6000))
        val world = worldOf(plan)
        val node = world.nodes[0]
        val interp = TimelineInterpolator(plan.phrases)
        var previous = Double.NEGATIVE_INFINITY
        var t = 0L
        var lastOffConnector = Double.NaN
        while (t < 4050L) {
            val s = interp.sample(t)
            if (s.connectorFraction > 0f) break
            val x = timelineEstimatedRingX(node, s)
            assertTrue(x >= previous - 1e-9, "never moves back (t=$t)")
            previous = x
            lastOffConnector = x
            t++
        }
        // Just before the connector the ring is on the last word, where the connector's path begins.
        assertEquals(node.slots.last().centerX, lastOffConnector, 1e-6)
        val firstOn = TimelineCamera.ringPose(world, interp.sample(t))
        assertTrue(abs(firstOn.point.x - lastOffConnector) < 2.0, "the hand-over to the connector is continuous")
    }

    @Test
    fun theEstimatedRingWaitsOnTheFirstWordInTheLeadIn() {
        val plan = planOf(estimatedLyric(0, 2000, 4000))
        val world = worldOf(plan)
        assertEquals(world.nodes[0].slots[0].centerX, timelineEstimatedRingX(world.nodes[0], TimelinePlaybackSample.LeadIn), 1e-9)
    }

    // ---- Frame clock ---------------------------------------------------------------------------------------------------

    @Test
    fun theFrameClockMovesEvenlyBetweenStaleTimerUpdates() {
        val clock = TimelineFrameClock()
        var source = 10_000L
        var nanos = 1_000_000_000L
        clock.advance(nanos, source, playing = true, speed = 1f)
        var previous = clock.positionMs
        var maxError = 0.0
        for (frame in 1..600) {
            nanos += 16_666_667L
            val trueMs = 10_000.0 + frame * 16.666667
            // The source only updates every third frame (a timer that misses vsync), and it is stale by up to 30 ms.
            if (frame % 3 == 0) source = (trueMs - 10.0).toLong()
            val p = clock.advance(nanos, source, playing = true, speed = 1f)
            assertTrue(p >= previous, "never runs backwards while playing (frame $frame)")
            assertTrue(p - previous < 40.0, "no catch-up leaps (frame $frame)")
            if (frame > 60) maxError = maxOf(maxError, abs(p - trueMs))
            previous = p
        }
        assertTrue(maxError < 60.0, "stays near the source (max error $maxError ms)")
    }

    @Test
    fun theFrameClockTakesASeekAtOnce() {
        val clock = TimelineFrameClock()
        var nanos = 0L
        clock.advance(nanos, 5_000, playing = true, speed = 1f)
        nanos += 16_666_667L
        clock.advance(nanos, 5_016, playing = true, speed = 1f)
        nanos += 16_666_667L
        assertEquals(60_000.0, clock.advance(nanos, 60_000, playing = true, speed = 1f))
        nanos += 16_666_667L
        assertEquals(2_000.0, clock.advance(nanos, 2_000, playing = true, speed = 1f))
    }

    @Test
    fun pausedTheFrameClockIsTheSourceAndResumesWithoutAJump() {
        val clock = TimelineFrameClock()
        assertEquals(7_000.0, clock.advance(1_000_000_000L, 7_000, playing = false, speed = 1f))
        // A long pause, then play: the first playing frame is the source, not the source plus the paused time.
        assertEquals(7_000.0, clock.advance(9_000_000_000L, 7_000, playing = true, speed = 1f))
        val next = clock.advance(9_016_666_667L, 7_016, playing = true, speed = 1f)
        assertTrue(next in 7_000.0..7_030.0)
    }

    @Test
    fun theFrameClockFollowsThePlaybackSpeed() {
        val clock = TimelineFrameClock()
        var nanos = 0L
        var source = 0.0
        clock.advance(nanos, 0, playing = true, speed = 2f)
        repeat(300) {
            nanos += 16_666_667L
            source += 16.666667 * 2.0
            clock.advance(nanos, source.toLong(), playing = true, speed = 2f)
        }
        assertTrue(abs(clock.positionMs - source) < 20.0)
    }

    // ---- Hit testing ---------------------------------------------------------------------------------------------------

    @Test
    fun aTapFindsTheWordUnderIt() {
        val plan = planOf(lyric(0, 0, 3000, wordCount = 3), lyric(1, 3500, 6000, wordCount = 2))
        val world = worldOf(plan)
        val node = world.nodes[1]
        val textAbove = node.y - PhoneMetrics.railOffsetDp - 10.0
        val hit = timelineHitTest(world, node.slots[1].centerX, textAbove, 0, 1, 30.0, PhoneMetrics.railOffsetDp.toDouble(), 12.0)
        assertEquals(1, timelineHitPhrase(hit))
        assertEquals(1, timelineHitWord(hit))
        // On the track itself (below the words) it is still that phrase and word.
        val onTrack = timelineHitTest(world, node.slots[0].centerX, node.y, 0, 1, 30.0, PhoneMetrics.railOffsetDp.toDouble(), 12.0)
        assertEquals(timelineHit(1, 0), onTrack)
    }

    @Test
    fun aTapBesideTheWordsGivesThePhraseOrNothing() {
        val plan = planOf(lyric(0, 0, 3000, wordCount = 1))
        val world = worldOf(plan)
        val node = world.nodes[0]
        val rail = PhoneMetrics.railOffsetDp.toDouble()
        // The phrase is at least 96 dp wide, so a 60 dp word leaves padding at the entry.
        val padding = timelineHitTest(world, node.minX + 1.0, node.y - rail - 5.0, 0, 0, 30.0, rail, 12.0)
        assertEquals(timelineHit(0, -1), padding)
        assertEquals(TIMELINE_NO_HIT, timelineHitTest(world, node.maxX + 200.0, node.y, 0, 0, 30.0, rail, 12.0))
        assertEquals(TIMELINE_NO_HIT, timelineHitTest(world, node.midX, node.y - rail - 200.0, 0, 0, 30.0, rail, 12.0))
        // Only the phrases asked for are searched.
        assertEquals(TIMELINE_NO_HIT, timelineHitTest(world, node.midX, node.y, 1, 3, 30.0, rail, 12.0))
    }

    @Test
    fun anInstrumentalIsHitAsAWhole() {
        val plan = planOf(lyric(0, 0, 2000), instrumental(1, 2000, 8000), lyric(2, 8000, 10_000))
        val world = worldOf(plan)
        val node = world.nodes[1]
        val hit = timelineHitTest(world, node.slots[1].centerX, node.y, 0, 2, 30.0, PhoneMetrics.railOffsetDp.toDouble(), 12.0)
        assertEquals(timelineHit(1, -1), hit)
        assertEquals(2000L, timelineSeekTargetMs(plan.phrases[1], timelineHitWord(hit)))
    }

    @Test
    fun hitsPackAndUnpack() {
        for ((p, w) in listOf(0 to -1, 0 to 0, 12 to 3, 20_000 to 41, Int.MAX_VALUE to -1)) {
            val hit = timelineHit(p, w)
            assertEquals(p, timelineHitPhrase(hit))
            assertEquals(w, timelineHitWord(hit))
            assertTrue(hit != TIMELINE_NO_HIT)
        }
    }

    // ---- Seek and share ------------------------------------------------------------------------------------------------

    @Test
    fun aTapSeeksToATimedWordButToThePhraseStartOtherwise() {
        val timed = lyric(0, 1000, 4000, wordCount = 3)
        assertEquals(timed.words[2].startMs, timelineSeekTargetMs(timed, 2))
        assertEquals(1000L, timelineSeekTargetMs(timed, -1))
        assertEquals(1000L, timelineSeekTargetMs(timed, 9))
        val estimated = estimatedLyric(1, 5000, 9000)
        assertEquals(5000L, timelineSeekTargetMs(estimated, 2))
    }

    @Test
    fun aLongPressSharesTheWholeSourceLine() {
        val piece = lyric(0, 0, 1000).copy(text = "second half")
        assertEquals("the first half the second half", timelineShareText(piece, "  the first half the second half "))
        assertEquals("second half", timelineShareText(piece, null))
        assertEquals("second half", timelineShareText(piece, "   "))
        assertNull(timelineShareText(instrumental(1, 0, 5000), "anything"))
        assertNull(timelineShareText(piece.copy(text = " "), null))
    }

    // ---- Browse --------------------------------------------------------------------------------------------------------

    @Test
    fun movingTheFingerAgainstTheReadingDirectionOrDownBrowsesForward() {
        val plan = planOf(lyric(0, 0, 2000), lyric(1, 2500, 4000, rtl = true))
        val world = worldOf(plan)
        val ltr = world.nodes[0]
        val rtl = world.nodes[1]
        assertTrue(timelineBrowseForwardDp(-50.0, 0.0, ltr, PhoneMetrics) > 0.0)
        assertTrue(timelineBrowseForwardDp(50.0, 0.0, ltr, PhoneMetrics) < 0.0)
        assertTrue(timelineBrowseForwardDp(50.0, 0.0, rtl, PhoneMetrics) > 0.0)
        assertTrue(timelineBrowseForwardDp(0.0, 40.0, ltr, PhoneMetrics) > 0.0)
        assertTrue(timelineBrowseForwardDp(0.0, -40.0, rtl, PhoneMetrics) < 0.0)
        // A vertical drag of one step moves about one phrase (its width plus a connector), within the clamp.
        val oneStep = timelineBrowseForwardDp(0.0, PhoneMetrics.stepDropDp.toDouble(), ltr, PhoneMetrics)
        assertTrue(oneStep in PhoneMetrics.stepDropDp * 1.5..PhoneMetrics.stepDropDp * 6.0 + 1e-6)
    }

    @Test
    fun browsingStaysNearTheRibbon() {
        val plan = planOf(lyric(0, 0, 2000), lyric(1, 2500, 4000), lyric(2, 4500, 6000))
        val world = worldOf(plan)
        val lo = world.nodes.minOf { it.minX }
        val hi = world.nodes.maxOf { it.maxX }
        val overrun = 390.0 * TimelineViewSpec.BROWSE_OVERRUN_SHARE
        assertEquals(hi + overrun, timelineBrowseX(world, 0.0, 1e9, 1, 390.0), 1e-6)
        assertEquals(lo - overrun, timelineBrowseX(world, 0.0, -1e9, 1, 390.0), 1e-6)
        assertEquals(50.0, timelineBrowseX(world, 30.0, 20.0, 1, 390.0), 1e-9)
        assertEquals(10.0, timelineBrowseX(world, 30.0, 20.0, -1, 390.0), 1e-9)
    }

    @Test
    fun theNearestPhraseIsTheOneUnderTheCamera() {
        val plan = planOf(lyric(0, 0, 2000), lyric(1, 2500, 4000), lyric(2, 4500, 6000), lyric(3, 6500, 8000))
        val world = worldOf(plan)
        for (i in 0..3) assertEquals(i, timelineNearestPhrase(world, world.nodes[i].midX, hint = 0))
        // Far outside the hint window the search stays within three phrases of the hint.
        assertEquals(3, timelineNearestPhrase(world, 1e9, hint = 3))
        assertEquals(0, timelineNearestPhrase(world, -1e9, hint = 1))
    }

    // ---- Small curves --------------------------------------------------------------------------------------------------

    @Test
    fun aCutFadesBackIn() {
        assertEquals(TimelineViewSpec.CUT_FADE_FROM, timelineCutFadeAlpha(0.0), 1e-6f)
        assertEquals(1f, timelineCutFadeAlpha(TimelineViewSpec.CUT_FADE_MS))
        assertEquals(1f, timelineCutFadeAlpha(Double.POSITIVE_INFINITY))
        var previous = 0f
        var t = 0.0
        while (t <= TimelineViewSpec.CUT_FADE_MS) {
            val a = timelineCutFadeAlpha(t)
            assertTrue(a >= previous)
            previous = a
            t += 5.0
        }
    }

    @Test
    fun theGlowBreathesOnlyWithMotion() {
        for (ms in listOf(0.0, 450.0, 900.0, 1234.5, 99_999.0)) {
            assertEquals(1f, timelineGlowBreath(ms, motion = false))
            val b = timelineGlowBreath(ms, motion = true)
            assertTrue(b in 1f..(1f + TimelineViewSpec.GLOW_BREATH + 1e-6f))
        }
        assertFalse(timelineGlowBreath(0.0, motion = true) == timelineGlowBreath(TimelineViewSpec.GLOW_PERIOD_MS / 2.0, motion = true))
    }

    // ---- The stage, frame by frame ---------------------------------------------------------------------------------------

    private fun songPlan(): TimelinePlan =
        planOf(
            lyric(0, 1000, 3000, wordCount = 4),
            lyric(1, 3200, 5000, wordCount = 3),
            instrumental(2, 5000, 11_000),
            estimatedLyric(3, 11_000, 14_000),
            lyric(4, 14_500, 17_000, wordCount = 5, rtl = true),
            lyric(5, 17_100, 19_000, wordCount = 2),
        )

    private fun boundStage(plan: TimelinePlan): TimelineStage {
        val stage = TimelineStage()
        stage.bind(plan, worldOf(plan), 390.0, 560.0, 560.0 * TimelineViewSpec.ANCHOR_Y_FRACTION, 0L)
        return stage
    }

    @Test
    fun playingThroughASongTheRingStaysOnStageAndTheCameraNeverJumps() {
        val plan = songPlan()
        val stage = boundStage(plan)
        var nanos = 1_000_000_000L
        var lastX = Double.NaN
        var lastY = Double.NaN
        var t = 0.0
        while (t < 20_000.0) {
            nanos += 16_666_667L
            t += 16.666667
            stage.step(nanos, t.toLong(), playing = true, speed = 1f)
            if (!lastX.isNaN()) {
                // A jump (a cut) moves hundreds of dp. The fastest honest move here is the 100 ms connector from the RTL phrase 4
                // to phrase 5, which T28 compresses into the last word (about 63 dp in one frame at 60 fps).
                val move = hypot(stage.cameraX - lastX, stage.cameraY - lastY)
                assertTrue(move < 100.0, "camera moved $move dp in one frame at $t ms")
            }
            assertTrue(stage.ringOnStage(), "ring off stage at $t ms")
            val active = stage.sample.activePhraseIndex
            assertTrue(active in stage.visibleFirst..stage.visibleLast, "active phrase culled at $t ms")
            assertTrue(stage.cutAlpha == 1f, "steady playback never cuts ($t ms)")
            lastX = stage.cameraX
            lastY = stage.cameraY
        }
    }

    @Test
    fun aBrowseFollowsTheFingerAndGlidesBack() {
        val plan = songPlan()
        val stage = boundStage(plan)
        var nanos = 1_000_000_000L
        val position = 2_000L
        repeat(10) {
            nanos += 16_666_667L
            stage.step(nanos, position, playing = false, speed = 1f)
        }
        val before = stage.cameraX
        stage.beginBrowse()
        stage.browseBy(-120.0, 0.0)
        repeat(40) {
            nanos += 16_666_667L
            stage.step(nanos, position, playing = false, speed = 1f)
        }
        assertEquals(before + 120.0, stage.cameraX, 1.0)
        stage.endBrowse()
        var lastX = stage.cameraX
        repeat(60) {
            nanos += 16_666_667L
            stage.step(nanos, position, playing = false, speed = 1f)
            assertTrue(abs(stage.cameraX - lastX) < 30.0, "the return glides")
            lastX = stage.cameraX
        }
        assertEquals(before, stage.cameraX, 0.5)
    }

    @Test
    fun aPausedStageSettlesSoTheFrameLoopCanSleep() {
        val stage = boundStage(songPlan())
        var nanos = 1_000_000_000L
        var moving = true
        repeat(120) {
            nanos += 16_666_667L
            moving = stage.step(nanos, 4_000L, playing = false, speed = 1f)
        }
        assertFalse(moving)
    }

    @Test
    fun aFarSeekCutsAndFadesBackIn() {
        val stage = boundStage(songPlan())
        var nanos = 1_000_000_000L
        var t = 1_000L
        repeat(30) {
            nanos += 16_666_667L
            t += 17
            stage.step(nanos, t, playing = true, speed = 1f)
        }
        nanos += 16_666_667L
        stage.step(nanos, 18_000L, playing = true, speed = 1f)
        assertTrue(stage.cutAlpha < 1f, "a seek across the song is a cut, drawn with a short fade")
        repeat(30) {
            nanos += 16_666_667L
            stage.step(nanos, 18_000L + it * 17L, playing = true, speed = 1f)
        }
        assertEquals(1f, stage.cutAlpha)
    }

    @Test
    fun reducedMotionNeverFadesAndSnapsTheCamera() {
        val stage = boundStage(songPlan())
        stage.setMotion(false)
        var nanos = 1_000_000_000L
        stage.step(nanos, 2_000L, playing = true, speed = 1f)
        nanos += 16_666_667L
        stage.step(nanos, 18_000L, playing = true, speed = 1f)
        assertEquals(1f, stage.cutAlpha)
        val target = stage.cameraX
        nanos += 16_666_667L
        stage.step(nanos, 18_017L, playing = true, speed = 1f)
        assertTrue(abs(stage.cameraX - target) < 10.0)
    }

    @Test
    fun aTapOnTheStageMapsThroughTheCamera() {
        val plan = songPlan()
        val stage = boundStage(plan)
        var nanos = 1_000_000_000L
        repeat(5) {
            nanos += 16_666_667L
            stage.step(nanos, 1_200L, playing = false, speed = 1f)
        }
        val world = stage.world!!
        val node = world.nodes[0]
        val slot = node.slots[1]
        val x = stage.screenXDp(slot.centerX)
        val y = stage.screenYDp(node.y - PhoneMetrics.railOffsetDp - 8.0)
        assertEquals(timelineHit(0, 1), stage.hitTest(x, y, 30.0))
    }
}
