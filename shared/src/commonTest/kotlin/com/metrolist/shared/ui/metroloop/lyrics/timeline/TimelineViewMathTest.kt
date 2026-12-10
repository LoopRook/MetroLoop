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

    // ---- Phrase scale and alpha ---------------------------------------------------------------------------------------

    @Test
    fun thePhraseScaleIsTheOriginalsFocusTable() {
        assertEquals(1f, timelinePhraseScale(3, 3, 3, 0f, browsing = false))
        assertEquals(0.88f, timelinePhraseScale(4, 3, 3, 0f, browsing = false))
        assertEquals(0.88f, timelinePhraseScale(2, 3, 3, 0f, browsing = false))
        assertEquals(0.8f, timelinePhraseScale(5, 3, 3, 0f, browsing = false))
        assertEquals(0.8f, timelinePhraseScale(0, 3, 3, 0f, browsing = false))
    }

    @Test
    fun onAConnectorTheTwoPhrasesTradeScale() {
        assertEquals(0.94f, timelinePhraseScale(3, 3, 3, 0.5f, browsing = false), 1e-6f)
        assertEquals(0.94f, timelinePhraseScale(4, 3, 3, 0.5f, browsing = false), 1e-6f)
        assertEquals(0.88f, timelinePhraseScale(3, 3, 3, 1f, browsing = false), 1e-6f)
        assertEquals(1f, timelinePhraseScale(4, 3, 3, 1f, browsing = false), 1e-6f)
    }

    @Test
    fun whileBrowsingOnlyThePhraseUnderTheCameraIsFullSize() {
        assertEquals(1f, timelinePhraseScale(6, 6, 3, 0.5f, browsing = true))
        assertEquals(0.94f, timelinePhraseScale(3, 6, 3, 0.5f, browsing = true))
        assertEquals(0.94f, timelinePhraseScale(20, 6, 3, 0f, browsing = true))
    }

    @Test
    fun thePhraseAlphaIsOneExceptForTheTwoPhrasesOfAConnector() {
        for (i in 0..6) assertEquals(1f, timelinePhraseAlpha(i, 3, 0f, onConnector = false, browsing = false))
        assertEquals(0.56f, timelinePhraseAlpha(3, 3, 1f, onConnector = true, browsing = false), 1e-6f)
        assertEquals(1f, timelinePhraseAlpha(4, 3, 1f, onConnector = true, browsing = false), 1e-6f)
        assertEquals(0.78f, timelinePhraseAlpha(3, 3, 0.5f, onConnector = true, browsing = false), 1e-6f)
        assertEquals(0.78f, timelinePhraseAlpha(4, 3, 0.5f, onConnector = true, browsing = false), 1e-6f)
        assertEquals(1f, timelinePhraseAlpha(5, 3, 0.5f, onConnector = true, browsing = false))
        assertEquals(1f, timelinePhraseAlpha(3, 3, 0.5f, onConnector = true, browsing = true))
    }

    // ---- Reveal --------------------------------------------------------------------------------------------------------

    @Test
    fun theWordsOfARevealingPhraseComeInOneAfterAnother() {
        val n = 4
        assertEquals(0f, timelineWordReveal(0.38f, 0, n))
        assertEquals(1f, timelineWordReveal(0.998f, 3, n))
        for (r in listOf(0.5f, 0.6f, 0.7f, 0.8f, 0.9f)) {
            for (k in 1 until n) {
                assertTrue(
                    timelineWordReveal(r, k, n) <= timelineWordReveal(r, k - 1, n),
                    "word $k ahead of ${k - 1} at $r",
                )
            }
        }
        // word k starts at 0.38 + 0.42 k / (n + 1)
        val start = 0.38f + 0.42f * 2 / 5
        assertEquals(0f, timelineWordReveal(start, 2, n))
        assertTrue(timelineWordReveal(start + 0.05f, 2, n) > 0f)
    }

    @Test
    fun theDotsStartSlightlyBeforeTheWords() {
        assertEquals(0f, timelineDotReveal(0.36f, 0, 3))
        assertTrue(timelineDotReveal(0.37f, 0, 3) > 0f)
        // dot 1 starts at 0.36 + 0.42 / 4, word 1 at 0.38 + 0.42 / 4
        assertTrue(timelineDotReveal(0.475f, 1, 3) > 0f)
        assertEquals(0f, timelineWordReveal(0.475f, 1, 3))
        assertEquals(1f, timelineDotReveal(0.998f, 2, 3))
    }

    @Test
    fun theConnectorDrawsFirstThenTheTrack() {
        assertEquals(0f, timelineConnectorReveal(0f))
        assertEquals(1f, timelineConnectorReveal(0.42f), 1e-6f)
        assertEquals(0f, timelineTrackReveal(0.36f))
        assertTrue(timelineTrackReveal(0.6f) in 0.01f..0.99f)
        assertEquals(1f, timelineTrackReveal(0.999f))
        assertEquals(0f, timelineRevealAlpha(0f))
        assertEquals(0.5f, timelineRevealAlpha(0.14f), 1e-6f)
        assertEquals(1f, timelineRevealAlpha(0.28f))
        assertEquals(1f, timelineRevealAlpha(0.9f))
    }

    @Test
    fun theCometShinesOnlyWhileTheConnectorIsRevealing() {
        assertEquals(0f, timelineCometStrength(0.03f))
        assertEquals(1f, timelineCometStrength(0.5f), 1e-6f)
        assertEquals(0f, timelineCometStrength(0.97f))
        assertTrue(timelineCometStrength(0.2f) in 0.5f..0.7f)
    }

    @Test
    fun theInstrumentalPulseIsASineThatRipplesAlongTheDots() {
        for (t in listOf(0.0, 0.3, 1.7, 9.99, 12_345.6)) for (k in 0..4) assertTrue(timelinePulse(t, k) in 0f..1f)
        assertEquals(0.5f, timelinePulse(0.0, 0), 1e-6f)
        assertTrue(timelinePulse(0.2, 0) != timelinePulse(0.2, 1))
        // a period of 2 pi / 4.523894 s, about 1.39 s
        val period = 2 * kotlin.math.PI / TimelineViewSpec.PULSE_RATE
        assertEquals(timelinePulse(0.4, 2), timelinePulse(0.4 + period, 2), 1e-4f)
    }

    @Test
    fun aValueApproachesItsTargetAndSnapsAtTheEnds() {
        val v = timelineApproach(0f, 1f, 18f, 0.016)
        assertEquals((1 - kotlin.math.exp(-18 * 0.016)).toFloat(), v, 1e-6f)
        assertEquals(1f, timelineApproach(0.999f, 1f, 18f, 0.016))
        assertEquals(0f, timelineApproach(0.001f, 0f, 4.8f, 0.016))
    }

    // ---- Stage geometry ------------------------------------------------------------------------------------------------

    @Test
    fun theAnchorIsTheOriginalsFormula() {
        assertEquals(300f, timelineAnchorYDp(600f, 0f, 0f))
        assertEquals(300f + 0.35f * (120f - 100f), timelineAnchorYDp(600f, 120f, 100f), 1e-4f)
    }

    @Test
    fun theEdgeFadeStopsAreTheOriginals() {
        // a 400 x 800 px stage at density 2 (200 x 400 dp), edge padding 30 dp, no insets or clearances
        val s = timelineEdgeFadeStops(400f, 800f, 2f, 30f, 0f, 0f, 0f, 0f)
        assertEquals(0.045f, s[0], 1e-6f) // 0.65 * 60 / 400 = 0.0975, capped at 0.045
        assertEquals(36f / 800f, s[1], 1e-6f) // (0 + 18 dp) / h
        assertEquals(36f / 800f + 0.02f, s[2], 1e-6f) // 10 dp is less than the previous stop + 0.02
        assertEquals(0.92f, s[3], 1e-6f) // 1 - 12 / 800 capped at 0.92
        assertEquals(1f - 32f / 800f, s[4], 1e-6f) // 1 - (0 + 16 dp) / h
        for (k in 2..4) assertTrue(s[k] > s[k - 1])
        // a tiny stage never inverts the stops
        val t = timelineEdgeFadeStops(10f, 10f, 3f, 30f, 40f, 90f, 90f, 40f)
        for (k in 2..4) assertTrue(t[k] > t[k - 1])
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
        // As the original, the words hang below their track.
        val onText = node.y + PhoneMetrics.railOffsetDp + 10.0
        val hit = timelineHitTest(world, node.slots[1].centerX, onText, 0, 1, 30.0, PhoneMetrics.railOffsetDp.toDouble(), 12.0)
        assertEquals(1, timelineHitPhrase(hit))
        assertEquals(1, timelineHitWord(hit))
        // On the track itself (above the words) it is still that phrase and word.
        val onTrack = timelineHitTest(world, node.slots[0].centerX, node.y, 0, 1, 30.0, PhoneMetrics.railOffsetDp.toDouble(), 12.0)
        assertEquals(timelineHit(1, 0), onTrack)
    }

    @Test
    fun aTapBesideTheWordsGivesThePhraseOrNothing() {
        val plan = planOf(lyric(0, 0, 3000, wordCount = 1))
        val world = worldOf(plan)
        val node = world.nodes[0]
        val rail = PhoneMetrics.railOffsetDp.toDouble()
        // The phrase is at least 96 dp wide, so a 60 dp word leaves room at the exit side.
        val padding = timelineHitTest(world, node.maxX - 1.0, node.y + rail + 5.0, 0, 0, 30.0, rail, 12.0)
        assertEquals(timelineHit(0, -1), padding)
        assertEquals(TIMELINE_NO_HIT, timelineHitTest(world, node.maxX + 200.0, node.y, 0, 0, 30.0, rail, 12.0))
        assertEquals(TIMELINE_NO_HIT, timelineHitTest(world, node.midX, node.y + rail + 200.0, 0, 0, 30.0, rail, 12.0))
        assertEquals(TIMELINE_NO_HIT, timelineHitTest(world, node.midX, node.y - 60.0, 0, 0, 30.0, rail, 12.0))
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
        stage.bind(plan, worldOf(plan), 390.0, 560.0, timelineAnchorYDp(560f, 0f, 0f).toDouble(), 0L)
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
                // A jump (a cut) moves hundreds of dp. The fastest connector here (RTL phrase 4 into phrase 5) moves the raw target
                // about 63 dp in one frame; the original's smoothed camera spreads that over the following frames.
                val move = hypot(stage.cameraX - lastX, stage.cameraY - lastY)
                assertTrue(move < 16.0, "camera moved $move dp in one frame at $t ms")
            }
            if (t > 300.0) assertTrue(stage.ringOnStage(), "ring off stage at $t ms")
            val active = stage.sample.activePhraseIndex
            assertTrue(active in stage.visibleFirst..stage.visibleLast, "active phrase culled at $t ms")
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
        // let the exponential camera settle on the ring first
        repeat(150) {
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
    fun aFarSeekCutsTheCameraToTheRing() {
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
        assertTrue(stage.ringOnStage(), "after a seek across the song the ring is on the stage at once")
        assertEquals(5, stage.sample.activePhraseIndex)
        // the phrases around it are revealed at once too
        assertEquals(1f, stage.revealEased[5])
    }

    @Test
    fun reducedMotionSnapsTheCameraAndTheDotGlows() {
        val stage = boundStage(songPlan())
        stage.setMotion(false)
        var nanos = 1_000_000_000L
        stage.step(nanos, 2_000L, playing = true, speed = 1f)
        nanos += 16_666_667L
        stage.step(nanos, 18_000L, playing = true, speed = 1f)
        val target = stage.cameraX
        nanos += 16_666_667L
        stage.step(nanos, 18_017L, playing = true, speed = 1f)
        assertTrue(abs(stage.cameraX - target) < 10.0)
        for (v in stage.dotGlow) assertTrue(v == 0f || v == 1f)
        // The word glows still ease (T33): they set the sung word's room, and snapping them would make the line hop. The
        // placement test checks that the line slides smoothly under reduced motion.
    }

    @Test
    fun aShorterRebuiltPlanNeverLeavesTheStageIndexingPastIt() {
        // Review part 1, H1: an offset change can rebuild the plan with fewer phrases; the bind must re-cull at once.
        val long = songPlan()
        val stage = boundStage(long)
        var nanos = 1_000_000_000L
        repeat(10) {
            nanos += 16_666_667L
            stage.step(nanos, 18_000L, playing = false, speed = 1f)
        }
        val short = planOf(lyric(0, 1000, 3000), lyric(1, 3200, 5000))
        assertTrue(stage.bind(short, worldOf(short), 390.0, 560.0, timelineAnchorYDp(560f, 0f, 0f).toDouble(), 18_000L))
        assertTrue(stage.visibleLast <= 1 && stage.visibleFirst <= stage.visibleLast)
        assertEquals(2, stage.revealEased.size)
        assertTrue(stage.sample.activePhraseIndex <= 1)
        // binding the same thing again changes nothing, so it does not wake the frame loop
        assertFalse(stage.bind(short, stage.world!!, 390.0, 560.0, timelineAnchorYDp(560f, 0f, 0f).toDouble(), 18_000L))
    }

    @Test
    fun aLineOnlyPhraseNeverGlowsAWordAndItsDotsFillEvenly() {
        val plan = songPlan()
        val stage = boundStage(plan)
        var nanos = 1_000_000_000L
        var t = 11_000.0
        val offset = stage.wordOffset[3]
        var lastSung = 0f
        while (t < 13_900.0) {
            nanos += 16_666_667L
            t += 16.666667
            stage.step(nanos, t.toLong(), playing = true, speed = 1f)
            for (k in 0 until 4) {
                assertEquals(0f, stage.wordGlow[offset + k], "no word of a line-only phrase glows ($t ms)")
                assertEquals(0f, stage.dotGlow[offset + k], "no dot of a line-only phrase takes the glow ($t ms)")
            }
            val sung = (0 until 4).sumOf { stage.dotSung[offset + it].toDouble() }.toFloat()
            assertTrue(sung >= lastSung - 1e-4f, "the dots fill in order")
            lastSung = sung
        }
        assertTrue(stage.activeIsEstimated)
        assertTrue(lastSung > 2.5f, "the ring has passed most dots by the end of the line")
    }

    @Test
    fun aTimedPhraseGlowsItsCurrentWord() {
        val stage = boundStage(songPlan())
        var nanos = 1_000_000_000L
        var t = 1_000.0
        while (t < 1_400.0) {
            nanos += 16_666_667L
            t += 16.666667
            stage.step(nanos, t.toLong(), playing = true, speed = 1f)
        }
        assertTrue(stage.wordGlow[0] > 0.9f, "the first word glows (${stage.wordGlow[0]})")
        assertTrue(stage.dotGlow[0] > 0.9f)
        assertEquals(0f, stage.wordGlow[1])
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
        val y = stage.screenYDp(node.y + PhoneMetrics.railOffsetDp + 8.0)
        assertEquals(timelineHit(0, 1), stage.hitTest(x, y, 30.0))
    }
}
