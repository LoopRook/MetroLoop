package com.metrolist.shared.playback.automix

import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The engine side of Automix: plan-to-timing conversion, the start rule, gains, staleness, the off path and the window. */
class AutomixTransitionTest {
    private fun song(
        id: String,
        durationSec: Long? = 240L,
        album: AlbumTiny? = null,
        title: String = "Song $id",
    ) = SongItem(
        id = id,
        title = title,
        thumbnail = null,
        artists = listOf(ArtistTiny(null, "Artist")),
        album = album,
        duration = durationSec,
    )

    /** A clean analysis of a 120 BPM track: beat grid from 0, four-beat bars, content to the end. */
    private fun analysis(
        id: String,
        durationMs: Long,
    ): TrackAnalysis {
        val interval = 500f
        val count = (durationMs / interval).toInt()
        return TrackAnalysis(
            trackId = id,
            durationMs = durationMs,
            bpm = 120f,
            beatConfidence = 0.9f,
            beats = BeatGrid(0, interval, List(count) { 0 }),
            downbeatPhase = 0,
            downbeatConfidence = 0.8f,
            phraseBoundariesMs = (0..durationMs.toInt() step 16_000).toList(),
            audibleStartMs = 200,
            contentEndMs = durationMs.toInt(),
            mixInCandidates = listOf(MixCandidate(200, 0.45f, MixCandidateType.PICKUP)),
            mixOutCandidates = listOf(MixCandidate(durationMs.toInt(), 0.4f, MixCandidateType.CONTENT_END)),
        )
    }

    private fun plan(
        current: SongItem = song("a"),
        next: SongItem? = song("b"),
        currentAnalysis: TrackAnalysis? = null,
        nextAnalysis: TrackAnalysis? = null,
        positionMs: Long = 0L,
        repeatOne: Boolean = false,
        sameAlbumGapless: Boolean = false,
    ) = AutomixTransitions.plan(
        current = current,
        currentDurationMs = (current.duration ?: 0L) * 1_000L,
        next = next,
        currentAnalysis = currentAnalysis,
        nextAnalysis = nextAnalysis,
        positionMs = positionMs,
        repeatOne = repeatOne,
        sameAlbumGapless = sameAlbumGapless,
    )

    private fun analysedPlan() = plan(currentAnalysis = analysis("a", 240_000), nextAnalysis = analysis("b", 240_000))

    // ---- Plan to engine timing ----------------------------------------------------------------------------------------

    @Test
    fun aPlanWithoutAnalysisBecomesTheTimedFallback() {
        val timing = assertNotNull(plan().toMixTiming())
        assertEquals("a", timing.trackId)
        assertEquals("b", timing.nextTrackId)
        assertEquals(232_000L, timing.startMs)
        assertEquals(240_000L, timing.endMs)
        assertEquals(8_000L, timing.fadeMs)
        assertEquals(450L, timing.cueMs)
        assertEquals(AutomixPlanner.REASON_PLANNED, timing.reason)
    }

    @Test
    fun anAnalysedPlanKeepsItsOwnStartEndCueAndCurve() {
        val plan = analysedPlan()
        val timing = assertNotNull(plan.toMixTiming())
        assertEquals(AutomixPlanner.REASON_SMART, timing.reason)
        assertEquals(plan.transitionStartMs, timing.startMs)
        assertEquals(plan.transitionEndMs, timing.endMs)
        assertEquals(plan.incomingCueMs, timing.cueMs)
        assertEquals(plan.fadeDurationMs, timing.fadeMs)
        assertEquals(timing.endMs - timing.startMs, timing.fadeMs)
        assertEquals(GainCurve.EQUAL_POWER, timing.curve)
        assertTrue(timing.fadeMs in 4_000L..8_000L, "fade ${timing.fadeMs}")
    }

    @Test
    fun noOverlapPlansHaveNoTiming() {
        assertNull(plan(sameAlbumGapless = true).toMixTiming())
        assertNull(plan(repeatOne = true).toMixTiming())
        assertNull(plan(next = song("a")).toMixTiming()) // the same song twice
        assertNull(plan(next = null).toMixTiming())
        assertNull(plan(current = song("a", durationSec = 0L)).toMixTiming()) // no duration: blocked
    }

    @Test
    fun aPlanWithoutANextTrackIdHasNoTiming() {
        assertNull(analysedPlan().copy(nextTrackId = "").toMixTiming())
    }

    @Test
    fun anEmptyWindowHasNoTiming() {
        assertNull(analysedPlan().let { it.copy(transitionEndMs = it.transitionStartMs, fadeDurationMs = 0L) }.toMixTiming())
    }

    @Test
    fun aNegativeCueIsClampedToZero() {
        assertEquals(0L, assertNotNull(analysedPlan().copy(incomingCueMs = -50L).toMixTiming()).cueMs)
    }

    @Test
    fun theLiveRulePlansAnEqualPowerFadeThatStillOverlaps() {
        val timing =
            assertNotNull(
                plan(
                    current = song("a", title = "Live at the Hall"),
                    currentAnalysis = analysis("a", 240_000),
                    nextAnalysis = analysis("b", 240_000),
                ).toMixTiming(),
            )
        assertEquals(AutomixPlanner.REASON_LIVE, timing.reason)
        assertEquals(GainCurve.EQUAL_POWER, timing.curve)
    }

    // ---- The start rule -----------------------------------------------------------------------------------------------

    @Test
    fun aMixStartsInsideItsWindowAndNowhereElse() {
        val timing = assertNotNull(analysedPlan().toMixTiming())
        assertFalse(timing.shouldStartAt(timing.startMs - 1))
        assertTrue(timing.shouldStartAt(timing.startMs))
        assertTrue(timing.shouldStartAt(timing.startMs + 1_000))
        assertTrue(timing.shouldStartAt(timing.endMs - 1))
        assertFalse(timing.shouldStartAt(timing.endMs))
        assertFalse(timing.shouldStartAt(timing.endMs + 5_000))
        assertFalse(timing.shouldStartAt(0L))
    }

    @Test
    fun theStartRuleAgreesWithThePlannersOwnShouldStart() {
        val plan = analysedPlan()
        val timing = assertNotNull(plan.toMixTiming())
        val positions =
            listOf(
                1_500L,
                120_000L,
                timing.startMs - 1,
                timing.startMs,
                timing.startMs + 1,
                timing.endMs - 1,
                timing.endMs,
                timing.endMs + 3_000,
            )
        for (position in positions) {
            val replanned =
                plan(currentAnalysis = analysis("a", 240_000), nextAnalysis = analysis("b", 240_000), positionMs = position)
            assertEquals(replanned.shouldStart, timing.shouldStartAt(position), "position $position")
        }
    }

    @Test
    fun theStartOfTrackGuardHoldsEvenForAWindowThatOpensEarly() {
        val timing = MixTiming("a", "b", startMs = 200, endMs = 1_200, cueMs = 0, curve = GainCurve.EQUAL_POWER, reason = "t")
        assertFalse(timing.shouldStartAt(0L))
        assertTrue(timing.shouldStartAt(201L))
        val late = MixTiming("a", "b", startMs = 5_000, endMs = 9_000, cueMs = 0, curve = GainCurve.EQUAL_POWER, reason = "t")
        assertFalse(late.shouldStartAt(900L))
        assertTrue(late.shouldStartAt(5_000L))
    }

    // ---- Progress and gains -------------------------------------------------------------------------------------------

    @Test
    fun progressRunsFromTheWindowStartToItsEndAndStaysThere() {
        val timing = MixTiming("a", "b", 232_000, 240_000, 450, GainCurve.EQUAL_POWER, "t")
        assertEquals(0f, timing.progressAt(231_000))
        assertEquals(0f, timing.progressAt(232_000))
        assertEquals(0.5f, timing.progressAt(236_000), 1e-6f)
        assertEquals(1f, timing.progressAt(240_000))
        assertEquals(1f, timing.progressAt(250_000))
    }

    @Test
    fun aLateFadeStartRestartsProgressAtZeroSoTheGainsNeverJump() {
        val timing = MixTiming("a", "b", 232_000, 240_000, 450, GainCurve.EQUAL_POWER, "t")
        // The incoming track began rendering 300 ms late: progress from there is 0, not 300/8000.
        assertEquals(0f, timing.progressAt(232_300, fromMs = 232_300))
        assertEquals(0.5f, timing.progressAt(236_150, fromMs = 232_300), 1e-3f)
        assertEquals(1f, timing.progressAt(240_000, fromMs = 232_300))
        assertEquals(1f, timing.progressAt(240_000, fromMs = 240_000)) // an empty remaining span is a finished fade
    }

    @Test
    fun theGainsStartAtTheOutgoingTrackAndEndAtTheIncomingOne() {
        val timing = MixTiming("a", "b", 0, 8_000, 0, GainCurve.EQUAL_POWER, "t")
        val start = timing.gainsAt(0f)
        assertEquals(1f, start.outgoing, 1e-6f)
        assertEquals(0f, start.incoming, 1e-6f)
        val end = timing.gainsAt(1f)
        assertEquals(0f, end.outgoing, 1e-6f)
        assertEquals(1f, end.incoming, 1e-6f)
    }

    @Test
    fun theMidpointGainsAreEqualPowerWithTheHeadroomTrim() {
        val timing = MixTiming("a", "b", 0, 8_000, 0, GainCurve.EQUAL_POWER, "t")
        val mid = timing.gainsAt(0.5f)
        val half = sqrt(0.5).toFloat()
        val trim = (1.0 / sqrt(2.0 * half)).toFloat()
        assertEquals(half * trim, mid.outgoing, 1e-4f)
        assertEquals(half * trim, mid.incoming, 1e-4f)
    }

    @Test
    fun theGainsAreSmoothAndMonotonicOverAFullFadeAtFrameRate() {
        val timing = MixTiming("a", "b", 0, 8_000, 0, GainCurve.EQUAL_POWER, "t")
        val frames = 8_000 / 16
        var previous = timing.gainsAt(0f)
        var maxStep = 0f
        for (frame in 1..frames) {
            val gains = timing.gainsAt(timing.progressAt(frame * 16L))
            assertTrue(gains.incoming >= previous.incoming - 1e-6f, "incoming fell at frame $frame")
            assertTrue(gains.outgoing <= previous.outgoing + 1e-6f, "outgoing rose at frame $frame")
            maxStep = maxOf(maxStep, abs(gains.incoming - previous.incoming), abs(gains.outgoing - previous.outgoing))
            previous = gains
        }
        assertTrue(maxStep < 0.01f, "largest gain step $maxStep")
    }

    @Test
    fun aShapedCurveFromThePlanIsUsedAsItIs() {
        val shaped = MixTiming("a", "b", 0, 8_000, 0, GainCurve.FILTER, "t")
        val plain = MixTiming("a", "b", 0, 8_000, 0, GainCurve.EQUAL_POWER, "t")
        assertTrue(abs(shaped.gainsAt(0.5f).incoming - plain.gainsAt(0.5f).incoming) > 0.01f)
    }

    // ---- Staleness and the decision -----------------------------------------------------------------------------------

    private fun decide(
        plan: AutomixPlan?,
        automixOn: Boolean = true,
        stopAfterCurrentSong: Boolean = false,
        repeatOne: Boolean = false,
        currentId: String? = "a",
        nextId: String? = "b",
    ) = AutomixTransitions.decide(automixOn, stopAfterCurrentSong, repeatOne, currentId, nextId, plan)

    @Test
    fun aFreshPlanIsAMix() {
        val decision = decide(analysedPlan())
        assertIs<AutomixDecision.Mix>(decision)
        assertEquals(analysedPlan().toMixTiming(), decision.timing)
    }

    @Test
    fun aPlanForAnotherNextTrackIsStale() {
        val decision = decide(analysedPlan(), nextId = "c")
        assertEquals(AutomixDecision.NoMix("stale-plan"), decision)
    }

    @Test
    fun aPlanForAnotherCurrentTrackIsStale() {
        assertEquals(AutomixDecision.NoMix("stale-plan"), decide(analysedPlan(), currentId = "z"))
    }

    @Test
    fun theTimingRejectsOtherTracksToo() {
        val timing = assertNotNull(analysedPlan().toMixTiming())
        assertTrue(timing.isFor("a", "b"))
        assertFalse(timing.isFor("a", "c"))
        assertFalse(timing.isFor("x", "b"))
        assertFalse(timing.isFor(null, "b"))
        assertFalse(timing.isFor("a", null))
    }

    @Test
    fun noPlanAndNoNextTrackAreNotMixes() {
        assertEquals(AutomixDecision.NoMix("no-plan"), decide(null))
        assertEquals(AutomixDecision.NoMix("no-next-track"), decide(analysedPlan(), nextId = null))
        assertEquals(AutomixDecision.NoMix("no-next-track"), decide(analysedPlan(), currentId = null))
    }

    @Test
    fun stopAfterTheCurrentSongNeverMixes() {
        assertEquals(AutomixDecision.NoMix("stop-after-current-song"), decide(analysedPlan(), stopAfterCurrentSong = true))
    }

    @Test
    fun repeatOneIsAGaplessRestartNotAMixWhateverThePlanSays() {
        assertEquals(AutomixDecision.NoMix(AutomixPlanner.REASON_REPEAT_ONE), decide(analysedPlan(), repeatOne = true))
        // And the planner itself, told repeat-one, makes no overlap.
        val repeating = plan(currentAnalysis = analysis("a", 240_000), nextAnalysis = analysis("b", 240_000), repeatOne = true)
        assertEquals(AutomixPlanner.REASON_REPEAT_ONE, repeating.reason)
        assertTrue(repeating.isGapless)
        assertNull(repeating.toMixTiming())
        assertEquals(AutomixDecision.NoMix(AutomixPlanner.REASON_REPEAT_ONE), decide(repeating, repeatOne = false))
    }

    @Test
    fun theSameSongTwiceInARowIsAGaplessRestart() {
        val twice = plan(current = song("a"), next = song("a"))
        assertEquals(AutomixPlanner.REASON_SAME_SONG, twice.reason)
        assertEquals(AutomixDecision.NoMix(AutomixPlanner.REASON_SAME_SONG), decide(twice, nextId = "a"))
    }

    @Test
    fun aSameAlbumGaplessPlanLeavesTheTransitionToTheNormalGaplessPath() {
        val gapless = plan(sameAlbumGapless = true)
        assertEquals(AutomixDecision.NoMix(AutomixPlanner.REASON_SAME_ALBUM), decide(gapless))
    }

    // ---- The off path --------------------------------------------------------------------------------------------------

    @Test
    fun withAutomixOffTheEngineStaysOutOfTheWay() {
        assertEquals(AutomixDecision.Inactive, decide(analysedPlan(), automixOn = false))
        assertEquals(AutomixDecision.Inactive, decide(null, automixOn = false))
        assertEquals(AutomixDecision.Inactive, decide(analysedPlan(), automixOn = false, repeatOne = true, stopAfterCurrentSong = true))
    }

    @Test
    fun withAutomixOffTheWindowIsTodaysCrossfadeWindowUntouched() {
        val crossfade = plainCrossfadeMixWindow("a", 240_000, 8_000)
        assertEquals(crossfade, window(automixOn = false, crossfadeWindow = crossfade, plan = analysedPlan()))
        assertNull(window(automixOn = false, crossfadeWindow = null, plan = analysedPlan())) // both off
        assertNull(window(automixOn = false, crossfadeWindow = null, plan = null))
    }

    // ---- The window ---------------------------------------------------------------------------------------------------

    private fun window(
        automixOn: Boolean = true,
        crossfadeWindow: PlannedMixWindow? = null,
        plan: AutomixPlan?,
        currentId: String? = "a",
        nextId: String? = "b",
        repeatOne: Boolean = false,
        stopAfterCurrentSong: Boolean = false,
    ) = AutomixTransitions.plannedWindow(automixOn, crossfadeWindow, stopAfterCurrentSong, repeatOne, currentId, nextId, plan)

    @Test
    fun theAutomixWindowIsThePlansWindow() {
        val plan = analysedPlan()
        val window = assertNotNull(window(plan = plan))
        assertEquals("a", window.trackId)
        assertEquals("b", window.nextTrackId)
        assertEquals(plan.transitionStartMs, window.startMs)
        assertEquals(plan.transitionEndMs, window.endMs)
        assertEquals(plan.incomingCueMs, window.incomingCueMs)
        assertEquals(AutomixPlanner.REASON_SMART, window.reason)
        assertTrue(window.isRealMix)
    }

    @Test
    fun theAutomixWindowIgnoresTheCrossfadeWindowAndTheCrossfadeSettings() {
        val crossfade = plainCrossfadeMixWindow("a", 240_000, 15_000)
        val window = assertNotNull(window(crossfadeWindow = crossfade, plan = plan()))
        assertEquals(232_000L, window.startMs)
        assertEquals(AutomixPlanner.REASON_PLANNED, window.reason)
    }

    @Test
    fun theWindowIsNullForAStalePlan() {
        assertNull(window(plan = analysedPlan(), nextId = "c"))
        assertNull(window(plan = analysedPlan(), currentId = "z"))
    }

    @Test
    fun theWindowIsNullWhenThereIsNoPlanNoNextTrackOrNoOverlap() {
        assertNull(window(plan = null))
        assertNull(window(plan = analysedPlan(), nextId = null))
        assertNull(window(plan = plan(sameAlbumGapless = true)))
        assertNull(window(plan = analysedPlan(), repeatOne = true))
        assertNull(window(plan = analysedPlan(), stopAfterCurrentSong = true))
        assertNull(window(plan = plan(current = song("a", durationSec = 0L)))) // blocked
    }

    @Test
    fun theWindowFollowsAReplanWhenAnAnalysisArrives() {
        val before = assertNotNull(window(plan = plan()))
        assertEquals(AutomixPlanner.REASON_PLANNED, before.reason)
        val after = assertNotNull(window(plan = analysedPlan()))
        assertEquals(AutomixPlanner.REASON_SMART, after.reason)
        assertTrue(before != after)
    }

    // ---- Planning from songs -------------------------------------------------------------------------------------------

    @Test
    fun anIncompleteOrTruncatedAnalysisCountsAsNoAnalysis() {
        val none = plan()
        val incomplete = analysis("a", 240_000).copy(complete = false)
        val truncated = analysis("a", 240_000).copy(decodedDurationMs = 60_000)
        assertNull(incomplete.usableForPlanning())
        assertNull(truncated.usableForPlanning())
        assertNotNull(analysis("a", 240_000).usableForPlanning())
        assertEquals(none, plan(currentAnalysis = incomplete, nextAnalysis = analysis("b", 240_000)))
        assertEquals(none, plan(currentAnalysis = analysis("a", 240_000), nextAnalysis = truncated.copy(trackId = "b")))
    }

    @Test
    fun theNextSongsDurationIsReadInSecondsAndPassedAsMilliseconds() {
        // A 10 s incoming track holds the fade to half its length: 5 000 ms. Read as 10 ms it would be a 5 ms fade.
        val timing = assertNotNull(plan(next = song("b", durationSec = 10L)).toMixTiming())
        assertEquals(5_000L, timing.fadeMs)
        assertEquals("b", timing.nextTrackId)
    }

    @Test
    fun theLogLineNamesEveryFactTheOwnerChecks() {
        val line = AutomixTransitions.describe(analysedPlan(), currentAnalysed = true, nextAnalysed = false)
        val plan = analysedPlan()
        for (part in listOf("cur=a", "next=b", "reason=smart-duration", "start=${plan.transitionStartMs}", "end=${plan.transitionEndMs}")) {
            assertTrue(part in line, "missing '$part' in: $line")
        }
        for (part in listOf("fade=${plan.fadeDurationMs}", "cue=${plan.incomingCueMs}", "curve=1.0/1.0", "analysis=cur:true,next:false")) {
            assertTrue(part in line, "missing '$part' in: $line")
        }
    }

    @Test
    fun theFinePollLeadCoversTheEarliestWindowTheTimedAndAnalysedPlannersMake() {
        // Worst case for the analysed planner: a 12 s fade starting 18 s before the end. 20 s of fine polling covers it.
        assertTrue(AutomixTransitions.FINE_POLL_LEAD_MS >= 18_000L)
        for (durationSec in listOf(20L, 45L, 100L, 180L, 240L, 600L)) {
            val timing = plan(current = song("a", durationSec), next = song("b", 300L)).toMixTiming()
            val lead = durationSec * 1_000L - assertNotNull(timing).startMs
            assertTrue(lead <= AutomixTransitions.FINE_POLL_LEAD_MS, "duration $durationSec lead $lead")
        }
    }

    // ---- Fix round 1: seek, late start, repeat-all wrap, user crossfade length -----------------------------------------------

    /** A track whose best mix-out is an interior outro start at 230 s, with the content end at 240 s as the other choice. */
    private fun analysisWithInteriorMixOut(id: String) =
        analysis(id, 240_000).copy(
            mixOutCandidates =
                listOf(
                    MixCandidate(230_000, 0.9f, MixCandidateType.OUTRO_START),
                    MixCandidate(240_000, 0.4f, MixCandidateType.CONTENT_END),
                ),
        )

    @Test
    fun aForwardScrubPastTheAnchorPlansAMixAtTheContentEndAheadOfThePlayhead() {
        val current = analysisWithInteriorMixOut("a")
        val next = analysis("b", 240_000)
        val before = plan(currentAnalysis = current, nextAnalysis = next, positionMs = 100_000L)
        val after = plan(currentAnalysis = current, nextAnalysis = next, positionMs = 231_000L)
        val scrubbedTo = 231_000L

        // The plan made before the scrub is behind the playhead: it can never start, and its marker would sit behind the thumb.
        val stale = assertNotNull(before.toMixTiming())
        assertEquals(230_000L, stale.endMs)
        assertFalse(stale.shouldStartAt(scrubbedTo), "the old window is over")

        // Planned again from the new position (the seek triggers this), the mix still happens, after the playhead.
        val timing = assertNotNull(after.toMixTiming())
        assertEquals(240_000L, timing.endMs)
        assertTrue(timing.startMs > scrubbedTo, "the mix starts ahead of the playhead")
        assertTrue(timing.shouldStartAt(timing.startMs))
        val window =
            assertNotNull(
                AutomixTransitions.plannedWindow(true, null, false, false, "a", "b", after),
                "the marker is published",
            )
        assertTrue(window.startMs > scrubbedTo && window.endMs > scrubbedTo, "the A8 window is ahead of the playhead")
        assertEquals(timing.startMs, window.startMs)
        assertEquals(timing.endMs, window.endMs)
    }

    @Test
    fun aJumpOfThePositionThatPlayingCannotExplainIsASeek() {
        // Playing, one tick (500 ms) later: normal progress, even at the fastest speed (4x = 2 s).
        assertFalse(AutomixTransitions.isSeek(10_000L, 0L, true, 10_500L, 500L))
        assertFalse(AutomixTransitions.isSeek(10_000L, 0L, true, 12_000L, 500L))
        // Playing, forward past what 4x explains.
        assertTrue(AutomixTransitions.isSeek(10_000L, 0L, true, 100_000L, 500L))
        // Any real move back, and a move while paused.
        assertTrue(AutomixTransitions.isSeek(100_000L, 0L, true, 20_000L, 500L))
        assertTrue(AutomixTransitions.isSeek(10_000L, 0L, false, 60_000L, 5_000L))
        // Paused and still is not a seek, and neither is a long stall between two ticks while playing.
        assertFalse(AutomixTransitions.isSeek(10_000L, 0L, false, 10_000L, 60_000L))
        assertFalse(AutomixTransitions.isSeek(10_000L, 0L, true, 20_000L, 10_000L))
    }

    @Test
    fun aLateStartFadesOverAShortSpanInsteadOfJumpingToTheEnd() {
        val timing = assertNotNull(analysedPlan().toMixTiming())
        // On time: the planned window, unchanged.
        val onTime = timing.fadeWindowFrom(timing.startMs - 500L)
        assertEquals(timing.startMs, onTime.startMs)
        assertEquals(timing.endMs, onTime.endMs)
        // Inside the window: from where it began, to the planned end.
        val inside = timing.fadeWindowFrom(timing.startMs + 1_000L)
        assertEquals(timing.startMs + 1_000L, inside.startMs)
        assertEquals(timing.endMs, inside.endMs)
        // Past the planned end: the span is at least the minimum, so the first frame is progress 0, not 1.
        for (late in listOf(timing.endMs, timing.endMs + 3_000L)) {
            val window = timing.fadeWindowFrom(late)
            assertEquals(late, window.startMs)
            assertTrue(window.lengthMs >= MixTiming.MIN_LATE_FADE_MS, "span ${window.lengthMs}")
            val first = (late - window.startMs).toFloat() / window.lengthMs
            val gains = timing.gainsAt(first)
            assertEquals(0f, first)
            assertTrue(gains.outgoing > gains.incoming, "the first frame is still the outgoing track")
        }
    }

    @Test
    fun onlyTheSongRightAfterTheCurrentOneIsMixedInto() {
        assertTrue(AutomixTransitions.nextIsPreloadable(currentIndex = 3, nextIndex = 4))
        // The repeat-all wrap at the end of the queue points back to index 0, which is never preloaded.
        assertFalse(AutomixTransitions.nextIsPreloadable(currentIndex = 9, nextIndex = 0))
        assertFalse(AutomixTransitions.nextIsPreloadable(currentIndex = 9, nextIndex = null))
    }
    // ---- Phase B follow-ups: missed windows under coarse polling, the poll lead, the late fade, repeat-one -------------------------

    @Test
    fun aWindowThatPassedWithoutAMixIsMissedButAScrubToTheEndIsNot() {
        val timing = assertNotNull(analysedPlan().toMixTiming())
        assertFalse(AutomixTransitions.windowMissed(timing, timing.startMs + 1, 240_000L), "inside the window")
        assertFalse(AutomixTransitions.windowMissed(timing, timing.endMs - 1, 240_000L), "just before the end of the window")
        assertTrue(AutomixTransitions.windowMissed(timing, timing.endMs + 2_000L, 300_000L), "5 s polling stepped over it")
        assertFalse(AutomixTransitions.windowMissed(timing, 299_999L, 300_000L), "the track is ending anyway")
    }

    @Test
    fun theFinePollLeadReachesBackToTheWindowStart() {
        // The planner's window can open far earlier than 20 s before the end (a long blend, a late outgoing outro).
        assertEquals(AutomixTransitions.FINE_POLL_LEAD_MS, AutomixTransitions.pollLeadMs(240_000, null))
        assertEquals(AutomixTransitions.FINE_POLL_LEAD_MS, AutomixTransitions.pollLeadMs(240_000, 235_000))
        assertEquals(30_000L + AutomixTransitions.POLL_LEAD_MARGIN_MS, AutomixTransitions.pollLeadMs(240_000, 210_000))
        assertEquals(AutomixTransitions.MAX_POLL_LEAD_MS, AutomixTransitions.pollLeadMs(600_000, 1_000))
    }

    @Test
    fun theLeadIsMeasuredFromTheEndOfTheFileNotTheWindowEnd() {
        // A window that ends 8 s before the file ends still has to be polled finely from its start.
        val timing =
            assertNotNull(
                plan(
                    currentAnalysis = analysis("a", 240_000).copy(contentEndMs = 220_000),
                    nextAnalysis = analysis("b", 240_000),
                ).toMixTiming(),
            )
        val lead = AutomixTransitions.pollLeadMs(240_000L, timing.startMs)
        assertTrue(lead >= 240_000L - timing.startMs, "lead $lead start ${timing.startMs}")
    }

    @Test
    fun aLateFadeNeverRunsPastTheEndOfTheOutgoingTrack() {
        val timing = assertNotNull(analysedPlan().toMixTiming())
        val trackEnd = timing.endMs + 400L
        val late = timing.fadeWindowFrom(timing.endMs + 100L, trackEnd)
        assertEquals(timing.endMs + 100L, late.startMs)
        assertTrue(late.endMs <= trackEnd, "end ${late.endMs} track end $trackEnd")
        assertTrue(late.lengthMs >= MixTiming.MIN_LATE_FLOOR_MS, "span ${late.lengthMs}")
        // With room left the ordinary late ramp is kept.
        assertEquals(MixTiming.MIN_LATE_FADE_MS, timing.fadeWindowFrom(timing.endMs + 100L, timing.endMs + 60_000L).lengthMs)
    }

    @Test
    fun repeatOneNamesItsReasonEvenWhenThereIsNoNextSong() {
        assertEquals(
            AutomixDecision.NoMix(AutomixPlanner.REASON_REPEAT_ONE),
            decide(plan(next = null), repeatOne = true, nextId = null),
        )
        assertEquals(AutomixDecision.NoMix("no-next-track"), decide(plan(next = null), repeatOne = false, nextId = null))
    }

    @Test
    fun aLateFadeWithLessThanTheFloorLeftEndsWithTheTrack() {
        val timing = assertNotNull(analysedPlan().toMixTiming())
        for (left in listOf(250L, 100L, 1L)) {
            val from = timing.endMs + 100L
            val window = timing.fadeWindowFrom(from, trackEndMs = from + left)
            assertTrue(window.endMs <= from + left, "left $left end ${window.endMs - from}")
            assertTrue(window.endMs > window.startMs)
        }
        // A start already at the end of the track still has a (1 ms) span, never a negative one.
        val atEnd = timing.fadeWindowFrom(timing.endMs + 100L, trackEndMs = timing.endMs)
        assertEquals(atEnd.startMs + 1L, atEnd.endMs)
        // With the floor's worth of room the 300 ms floor holds as before.
        val room = timing.fadeWindowFrom(timing.endMs + 100L, trackEndMs = timing.endMs + 400L)
        assertEquals(300L, room.lengthMs)
    }
}
