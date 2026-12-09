package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Scenario tests for [AutomixPlanner] on hand-built analyses. Every analysis here is described by numbers, so a failing
 * test names the rule that broke. Times are in milliseconds.
 */
class AutomixPlannerTest {
    // ---- Builders -------------------------------------------------------------------------------------------------

    private fun track(
        id: String,
        durationMs: Long,
        title: String = "",
        album: String = "",
    ) = PlannerTrack(id = id, durationMs = durationMs, title = title, album = album)

    /**
     * A clean analysis: a beat grid from [firstBeatMs], bars of four beats, a phrase boundary every eight bars, a pickup
     * at the audible start and a content-end mix-out. Everything can be overridden.
     */
    private fun analysis(
        id: String,
        durationMs: Long,
        bpm: Float = 120f,
        beatConfidence: Float = 0.9f,
        downbeatConfidence: Float = 0.8f,
        firstBeatMs: Int = 0,
        audibleStartMs: Int = 200,
        contentEndMs: Int = durationMs.toInt(),
        introEndMs: Int? = null,
        mixIn: List<MixCandidate>? = null,
        mixOut: List<MixCandidate>? = null,
        phrases: List<Int>? = null,
        key: MusicalKey? = null,
        keyConfidence: Float = 0f,
    ): TrackAnalysis {
        val interval = 60_000f / bpm
        val count = ((durationMs - firstBeatMs) / interval).toInt()
        val barMs = (4 * interval).toInt()
        return TrackAnalysis(
            trackId = id,
            durationMs = durationMs,
            bpm = bpm,
            beatConfidence = beatConfidence,
            beats = BeatGrid(firstBeatMs, interval, List(count) { 0 }),
            downbeatPhase = 0,
            downbeatConfidence = downbeatConfidence,
            phraseBoundariesMs = phrases ?: (firstBeatMs..durationMs.toInt() step barMs * 8).toList(),
            key = key,
            keyConfidence = keyConfidence,
            audibleStartMs = audibleStartMs,
            contentEndMs = contentEndMs,
            introEndMs = introEndMs,
            mixInCandidates = mixIn ?: listOf(MixCandidate(audibleStartMs, 0.45f, MixCandidateType.PICKUP)),
            mixOutCandidates = mixOut ?: listOf(MixCandidate(contentEndMs, 0.4f, MixCandidateType.CONTENT_END)),
        )
    }

    private fun plan(
        current: PlannerTrack,
        next: PlannerTrack?,
        currentAnalysis: TrackAnalysis?,
        nextAnalysis: TrackAnalysis?,
        positionMs: Long = 0L,
        settings: PlannerSettings = PlannerSettings(),
        queue: PlannerQueueState = PlannerQueueState(),
    ) = AutomixPlanner.plan(current, next, currentAnalysis, nextAnalysis, positionMs, settings, queue)

    /** [plan] for an analyser that reports [perBar] beats to the bar. */
    private fun planWithMetre(
        current: PlannerTrack,
        next: PlannerTrack,
        currentAnalysis: TrackAnalysis?,
        nextAnalysis: TrackAnalysis?,
        perBar: Int?,
        positionMs: Long = 0L,
    ) = AutomixPlanner.planWith(
        current,
        next,
        currentAnalysis,
        nextAnalysis,
        positionMs,
        PlannerSettings(),
        PlannerQueueState(),
    ) { perBar }

    private val a4min = 240_000L

    // ---- No usable analysis: Obsidian's 6.5 / 8 / 9 s ---------------------------------------------------------------

    @Test
    fun noAnalysisGivesTheObsidianFadeTable() {
        val cases = listOf(100_000L to 6_500L, 120_000L to 6_500L, 180_000L to 8_000L, 240_000L to 8_000L, 300_000L to 9_000L)
        for ((duration, fade) in cases) {
            val p = plan(track("a", duration), track("b", 200_000), null, null)
            println("automix-metric: no analysis, ${duration}ms -> fade ${p.fadeDurationMs}, cue ${p.incomingCueMs}, ${p.reason}")
            assertEquals(fade, p.fadeDurationMs, "fade for $duration")
            assertEquals(duration - fade, p.transitionStartMs)
            assertEquals(duration, p.transitionEndMs)
            assertEquals(450L, p.incomingCueMs)
            assertEquals("automix-planned", p.reason)
            assertTrue(p.isRealMix)
            assertEquals(PlanStyle.TIMED, p.style)
        }
    }

    @Test
    fun oneMissingAnalysisIsEnoughForTheFallback() {
        val cur = analysis("a", a4min)
        val p = plan(track("a", a4min), track("b", a4min), cur, null)
        assertEquals(8_000L, p.fadeDurationMs)
        assertEquals("automix-planned", p.reason)
    }

    @Test
    fun lowBeatConfidenceGivesTheObsidianLikeFallback() {
        val dur = 180_000L
        val cur = analysis("a", dur, beatConfidence = 0.08f)
        val next = analysis("b", dur)
        val p = plan(track("a", dur), track("b", dur), cur, next)
        println("automix-metric: low beat confidence -> fade ${p.fadeDurationMs}, cue ${p.incomingCueMs}, ${p.reason}")
        assertEquals(8_000L, p.fadeDurationMs)
        assertEquals(dur - 8_000L, p.transitionStartMs)
        assertEquals(450L, p.incomingCueMs)
        assertEquals("automix-planned-low-confidence", p.reason)
        assertEquals(PlanStyle.TIMED, p.style)

        // The incoming track's confidence counts as well.
        val p2 = plan(track("a", dur), track("b", dur), analysis("a", dur), analysis("b", dur, beatConfidence = 0.1f))
        assertEquals("automix-planned-low-confidence", p2.reason)
    }

    @Test
    fun noBeatGridIsTheSameAsLowConfidence() {
        val dur = 180_000L
        val noGrid = analysis("a", dur).copy(bpm = 0f, beats = null)
        val p = plan(track("a", dur), track("b", dur), noGrid, analysis("b", dur))
        assertEquals("automix-planned-low-confidence", p.reason)
    }

    @Test
    fun trailingSilenceIsStillBelievedWhenTheGridIsNot() {
        val dur = 180_000L
        val cur = analysis("a", dur, beatConfidence = 0.05f, contentEndMs = 177_000)
        val p = plan(track("a", dur), track("b", dur), cur, analysis("b", dur))
        assertEquals(177_000L, p.transitionEndMs)
        assertEquals(177_000L - 8_000L, p.transitionStartMs)
        assertEquals(8_000L, p.fadeDurationMs)
    }

    @Test
    fun aSilentTailOfMoreThanTwelveSecondsIsNotTrusted() {
        val dur = 180_000L
        val cur = analysis("a", dur, beatConfidence = 0.05f, contentEndMs = 120_000)
        val p = plan(track("a", dur), track("b", dur), cur, analysis("b", dur))
        assertEquals(dur, p.transitionEndMs)
    }

    @Test
    fun staleOrForeignAnalysesAreNotUsed() {
        val dur = 200_000L
        val wrongId = analysis("someone-else", dur)
        val p1 = plan(track("a", dur), track("b", dur), wrongId, analysis("b", dur))
        assertEquals("automix-planned", p1.reason)
        val wrongLength = analysis("a", dur + 6_000L)
        val p2 = plan(track("a", dur), track("b", dur), wrongLength, analysis("b", dur))
        assertEquals("automix-planned", p2.reason)
        val within = analysis("a", dur + 4_000L)
        assertEquals("smart-duration", plan(track("a", dur), track("b", dur), within, analysis("b", dur)).reason)
    }

    // ---- Short tracks -----------------------------------------------------------------------------------------------

    @Test
    fun aTrackUnder45SecondsFadesForThreeSecondsOrLess() {
        for (duration in listOf(2_000L, 4_000L, 8_000L, 20_000L, 30_000L, 44_999L)) {
            val p = plan(track("a", duration), track("b", 200_000), null, null)
            println("automix-metric: short track ${duration}ms -> fade ${p.fadeDurationMs}")
            assertTrue(p.fadeDurationMs <= 3_000L, "fade ${p.fadeDurationMs} for $duration")
            assertTrue(p.fadeDurationMs >= 1_000L.coerceAtMost(duration))
            assertEquals("short-track-adaptive-blend", p.reason)
            assertEquals(duration - p.fadeDurationMs, p.transitionStartMs)
            assertEquals(duration, p.transitionEndMs)
            assertEquals(0L, p.incomingCueMs)
        }
        assertEquals(3_000L, plan(track("a", 30_000), track("b", 200_000), null, null).fadeDurationMs)
        assertEquals(1_000L, plan(track("a", 4_000), track("b", 200_000), null, null).fadeDurationMs)
        assertEquals(2_500L, plan(track("a", 10_000), track("b", 200_000), null, null).fadeDurationMs)
    }

    @Test
    fun theShortRuleDoesNotCatchA45SecondTrack() {
        val p = plan(track("a", 45_000), track("b", 200_000), null, null)
        assertEquals("automix-planned", p.reason)
        assertEquals(6_500L, p.fadeDurationMs)
    }

    @Test
    fun aShortTrackIgnoresItsAnalysis() {
        val p = plan(track("a", 30_000), track("b", a4min), analysis("a", 30_000), analysis("b", a4min))
        assertEquals("short-track-adaptive-blend", p.reason)
    }

    // ---- Incoming cue --------------------------------------------------------------------------------------------

    @Test
    fun theCueNeverExceedsAQuarterOfTheIncomingTrack() {
        val cases =
            listOf(
                // A drop far beyond 25%: the chain falls back to a downbeat at or before the limit.
                listOf(MixCandidate(150_000, 0.95f, MixCandidateType.MAIN_DROP)),
                listOf(MixCandidate(90_000, 0.9f, MixCandidateType.INTRO_DROP)),
                // Nothing at all.
                emptyList(),
                // A close drop that fits.
                listOf(MixCandidate(30_000, 0.9f, MixCandidateType.INTRO_DROP)),
            )
        for (nextDuration in listOf(60_000L, 100_000L, 240_000L, 600_000L)) {
            for ((i, candidates) in cases.withIndex()) {
                for (intro in listOf<Int?>(null, 20_000, 90_000, 200_000)) {
                    val next = analysis("b", nextDuration, mixIn = candidates, introEndMs = intro)
                    val p = plan(track("a", a4min), track("b", nextDuration), analysis("a", a4min), next)
                    val limit = (nextDuration * 0.25).toLong()
                    assertTrue(p.incomingCueMs <= limit, "cue ${p.incomingCueMs} > $limit (next $nextDuration, case $i, intro $intro)")
                    assertTrue(p.incomingCueMs >= 0L)
                }
            }
        }
        // And with the plan's cue visible in one case.
        val next = analysis("b", a4min, mixIn = listOf(MixCandidate(150_000, 0.95f, MixCandidateType.MAIN_DROP)), introEndMs = 150_000)
        val p = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), next)
        println("automix-metric: late drop 150000/240000 -> cue ${p.incomingCueMs} (limit 60000), fade ${p.fadeDurationMs}")
        assertTrue(p.incomingCueMs <= 60_000L)
    }

    @Test
    fun aBestRankedCandidateWithinTheLimitWinsAndMainDropBeatsIntroDrop() {
        val mixIn =
            listOf(
                MixCandidate(20_000, 0.9f, MixCandidateType.INTRO_DROP),
                MixCandidate(40_000, 0.9f, MixCandidateType.MAIN_DROP),
                MixCandidate(200, 0.45f, MixCandidateType.PICKUP),
            )
        val next = analysis("b", a4min, mixIn = mixIn)
        val p = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), next)
        // Main drop at 40 s is the aim; the incoming track starts one fade earlier so the drop lands at the fade.
        assertEquals(40_000L - p.fadeDurationMs, p.incomingCueMs)
        assertEquals(8_000L, p.fadeDurationMs)
    }

    @Test
    fun aDropOutsideTheLimitIsSkippedForALowerRankedOneInside() {
        val mixIn =
            listOf(
                MixCandidate(150_000, 0.99f, MixCandidateType.MAIN_DROP),
                MixCandidate(30_000, 0.6f, MixCandidateType.PHRASE),
            )
        val next = analysis("b", a4min, mixIn = mixIn)
        val p = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), next)
        assertEquals(30_000L - p.fadeDurationMs, p.incomingCueMs)
    }

    @Test
    fun aShortLeadInStartsTheIncomingTrackAtItsAudibleStart() {
        val mixIn = listOf(MixCandidate(3_000, 0.9f, MixCandidateType.INTRO_DROP))
        val next = analysis("b", a4min, mixIn = mixIn, audibleStartMs = 200)
        val p = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), next)
        // The drop is only 2.8 s in, so the track starts where it becomes audible.
        assertEquals(200L, p.incomingCueMs)
    }

    @Test
    fun withNoDistinctMixInPointTheTrackStartsAtItsFirstCandidate() {
        val p = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), analysis("b", a4min))
        assertEquals(200L, p.incomingCueMs)
    }

    // ---- The analysed mix ---------------------------------------------------------------------------------------------

    @Test
    fun aMixOfTwoSameTempoTracksLeavesOnTheBarGrid() {
        val p = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), analysis("b", a4min))
        println("automix-metric: 120/120 BPM mix -> start ${p.transitionStartMs}, end ${p.transitionEndMs}, fade ${p.fadeDurationMs}")
        assertEquals("smart-duration", p.reason)
        assertEquals(PlanStyle.MIX, p.style)
        assertEquals(a4min, p.transitionEndMs)
        // B2: no structure info, so the ordinary blend: 16 beats (4 bars) of 500 ms. It used to be 8 beats (4 s) for a same-tempo pair.
        assertEquals(8_000L, p.fadeDurationMs)
        assertEquals(232_000L, p.transitionStartMs)
        assertEquals(p.transitionEndMs - p.transitionStartMs, p.fadeDurationMs)
        assertEquals(GainCurve.EQUAL_POWER, p.gainCurve, "phase A uses plain equal power")
        assertTrue(p.isRealMix && p.markerVisible && !p.blocked)
    }

    @Test
    fun distantTemposGetTheLongOverlap() {
        val cur = analysis("a", a4min, bpm = 128f)
        val next = analysis("b", a4min, bpm = 90f)
        val p = plan(track("a", a4min), track("b", a4min), cur, next)
        println("automix-metric: 128 -> 90 BPM mix -> fade ${p.fadeDurationMs}")
        // 16 beats at 128 BPM is 7.5 s.
        assertTrue(abs(p.fadeDurationMs - 7_500L) <= 1_000L, "fade ${p.fadeDurationMs}")
        assertTrue(p.fadeDurationMs in 4_000L..8_000L)
    }

    @Test
    fun anOctaveApartTemposCountAsTheSameTempo() {
        val cur = analysis("a", a4min, bpm = 87f)
        val next = analysis("b", a4min, bpm = 174f)
        val p = plan(track("a", a4min), track("b", a4min), cur, next)
        // B2: 87 and 174 BPM are one tempo after folding (the length consequence is in BlendPlanningTest); with no structure
        // info the blend is the ordinary 4 bars, 16 beats of 689.7 ms, held to the 8 s ceiling.
        assertEquals(1.0, AutomixPlanner.foldedTempoRatio(87.0, 174.0), 0.001)
        assertTrue(abs(p.fadeDurationMs - 8_000L) <= 1_000L, "fade ${p.fadeDurationMs}")
    }

    @Test
    fun keysOnlyChangeTheBlendWhenTheyAreTrustedAndTheEdgesAreKnown() {
        // B2: Camelot compatibility replaces the semitone rule. A minor (8A) is compatible with C major (8B, its relative) and
        // clashes with Eb major (5B). Only a pair that may blend long is affected, so the edges and the grids must be known.
        val aMinor = MusicalKey(pitchClass = 9, minor = true)
        val ebMajor = MusicalKey(pitchClass = 3, minor = false)
        val cMajor = MusicalKey(pitchClass = 0, minor = false)

        fun fade(
            nextKey: MusicalKey,
            confidence: Float,
        ): Long {
            val cur = matchAnalysis("a", a4min, bpm = 120f, outroStartMs = (a4min - 40_000).toInt(), key = aMinor, keyConfidence = 0.4f)
            val next = matchAnalysis("b", a4min, bpm = 120f, introEndMs = 40_000, key = nextKey, keyConfidence = confidence)
            return plan(track("a", a4min), track("b", a4min), cur, next).fadeDurationMs
        }
        assertEquals(8_000L, fade(ebMajor, 0.4f), "clashing trusted keys stay at the ordinary 4 bars")
        assertEquals(16_000L, fade(ebMajor, 0.1f), "a key below 0.25 confidence is ignored")
        assertEquals(16_000L, fade(cMajor, 0.4f), "A minor and C major are relative keys: compatible, so 8 bars")
    }

    @Test
    fun anInteriorOutroNearTheEndIsTheMixOutPoint() {
        val out =
            analysis(
                "a",
                a4min,
                mixOut =
                    listOf(
                        MixCandidate(230_000, 0.9f, MixCandidateType.OUTRO_START),
                        MixCandidate(240_000, 0.4f, MixCandidateType.CONTENT_END),
                    ),
            )
        val p = plan(track("a", a4min), track("b", a4min), out, analysis("b", a4min))
        assertEquals(230_000L, p.transitionEndMs)
        // 4 s before the end would be 226 s, but the phrase boundary at 224 s is within four beats (2 s), so it wins.
        assertEquals(224_000L, p.transitionStartMs)
        assertEquals(6_000L, p.fadeDurationMs)
    }

    @Test
    fun anOutroMoreThanTwelveSecondsEarlyIsDroppedForTheContentEnd() {
        val out =
            analysis(
                "a",
                a4min,
                mixOut =
                    listOf(
                        MixCandidate(200_000, 0.95f, MixCandidateType.OUTRO_START),
                        MixCandidate(240_000, 0.4f, MixCandidateType.CONTENT_END),
                    ),
            )
        val p = plan(track("a", a4min), track("b", a4min), out, analysis("b", a4min))
        assertEquals(a4min, p.transitionEndMs)
    }

    @Test
    fun trailingSilenceMovesTheWindowToTheContentEnd() {
        val out = analysis("a", a4min, contentEndMs = 238_000)
        val p = plan(track("a", a4min), track("b", a4min), out, analysis("b", a4min))
        assertEquals(238_000L, p.transitionEndMs)
        // B2: a same-tempo pair without structure info blends 4 bars (8 s at 120 BPM), no longer the 4 s of 8 beats.
        assertEquals(230_000L, p.transitionStartMs)
    }

    @Test
    fun aSeekPastAnInteriorMixOutPointFallsBackToTheContentEnd() {
        val out =
            analysis(
                "a",
                a4min,
                mixOut =
                    listOf(
                        MixCandidate(230_000, 0.9f, MixCandidateType.OUTRO_START),
                        MixCandidate(240_000, 0.4f, MixCandidateType.CONTENT_END),
                    ),
            )
        val before = plan(track("a", a4min), track("b", a4min), out, analysis("b", a4min), positionMs = 100_000L)
        val after = plan(track("a", a4min), track("b", a4min), out, analysis("b", a4min), positionMs = 231_000L)
        assertEquals(230_000L, before.transitionEndMs)
        assertEquals(a4min, after.transitionEndMs)
    }

    @Test
    fun theStartSnapsToAPhraseBoundaryWithinFourBeats() {
        // The 8 s blend of B2 would open at 232 s (a downbeat); a phrase boundary 1 s later, within 4 beats, wins over it.
        val cur = analysis("a", a4min, phrases = listOf(233_000))
        val p = plan(track("a", a4min), track("b", a4min), cur, analysis("b", a4min))
        assertEquals(233_000L, p.transitionStartMs, "a phrase boundary within 4 beats wins over the downbeat at 232 s")
    }

    // ---- Beat-only tier: trusted beats, untrusted bars (four-on-the-floor) ----------------------------------------------------

    /** A four-on-the-floor track: a steady kick on every beat, so the beat grid is sure and the bar phase is a guess. */
    private fun house(
        id: String,
        durationMs: Long,
        bpm: Float = 120f,
        firstBeatMs: Int = 230,
        downbeatConfidence: Float = 0.05f,
        mixIn: List<MixCandidate>? = null,
        mixOut: List<MixCandidate>? = null,
        phrases: List<Int>? = null,
        contentEndMs: Int = durationMs.toInt(),
    ) = analysis(
        id,
        durationMs,
        bpm = bpm,
        beatConfidence = 0.9f,
        downbeatConfidence = downbeatConfidence,
        firstBeatMs = firstBeatMs,
        mixIn = mixIn,
        mixOut = mixOut,
        phrases = phrases,
        contentEndMs = contentEndMs,
    )

    @Test
    fun highBeatAndLowDownbeatConfidencePlansOnBeats() {
        val cur = house("a", a4min)
        val next = house("b", a4min)
        val p = plan(track("a", a4min), track("b", a4min), cur, next)
        val beats = cur.beatTimesMs().map { it.toLong() }.toSet()
        println(
            "automix-metric: house 120/120 BPM, downbeat 0.05 -> ${p.reason}, start ${p.transitionStartMs}, " +
                "end ${p.transitionEndMs}, fade ${p.fadeDurationMs}, cue ${p.incomingCueMs}",
        )
        assertEquals("automix-planned-beat-only", p.reason)
        assertEquals(PlanStyle.MIX, p.style)
        assertTrue(p.isRealMix && p.markerVisible && !p.blocked)
        assertEquals(GainCurve.EQUAL_POWER, p.gainCurve, "phase A uses plain equal power")
        assertTrue(p.transitionStartMs in beats, "start ${p.transitionStartMs} is on a beat")
        assertTrue(p.transitionEndMs in beats, "end ${p.transitionEndMs} is on a beat")
        assertTrue(p.incomingCueMs in next.beatTimesMs().map { it.toLong() }.toSet(), "cue ${p.incomingCueMs} is on a beat")
        // B2: 16 beats (4 bars) of 500 ms, the ordinary blend; the window ends on the last beat before the content end.
        assertEquals(16L, p.fadeDurationMs / 500L)
        assertEquals(8_000L, p.fadeDurationMs)
        assertEquals(239_230L, p.transitionEndMs)
        assertEquals(231_230L, p.transitionStartMs)
        assertEquals(p.transitionEndMs - p.transitionStartMs, p.fadeDurationMs)
    }

    @Test
    fun theBeatOnlyMixUsesNoBarOrPhraseAnchors() {
        val out =
            house(
                "a",
                a4min,
                // A phrase boundary one beat before the beat-aligned start, and a bar-derived outro 10 s from the end.
                phrases = listOf(230_730),
                mixOut =
                    listOf(
                        MixCandidate(230_000, 0.9f, MixCandidateType.OUTRO_START),
                        MixCandidate(240_000, 0.4f, MixCandidateType.CONTENT_END),
                    ),
            )
        val p = plan(track("a", a4min), track("b", a4min), out, house("b", a4min))
        assertEquals("automix-planned-beat-only", p.reason)
        assertEquals(231_230L, p.transitionStartMs, "the phrase boundary at 230.73 s does not pull the start")
        assertEquals(239_230L, p.transitionEndMs, "the outro candidate is not used")
    }

    @Test
    fun theBeatOnlyCueIsOnABeatAndWithinTheQuarterLimit() {
        val drop = listOf(MixCandidate(16_000, 0.9f, MixCandidateType.INTRO_DROP))
        val p = plan(track("a", a4min), track("b", a4min), house("a", a4min), house("b", a4min, mixIn = drop))
        // The drop is 15.8 s in, so the fade is 16 beats and the track starts 8 s early, moved to the nearest beat (8 230).
        assertEquals(8_000L, p.fadeDurationMs)
        assertEquals(8_230L, p.incomingCueMs)
        // A phrase candidate is not an anchor here: it is left out, and a later real candidate beyond the limit falls back.
        val phraseOnly =
            listOf(
                MixCandidate(20_000, 0.99f, MixCandidateType.PHRASE),
                MixCandidate(150_000, 0.9f, MixCandidateType.MAIN_DROP),
            )
        val q = plan(track("a", a4min), track("b", a4min), house("a", a4min), house("b", a4min, mixIn = phraseOnly))
        assertTrue(q.incomingCueMs <= 60_000L, "cue ${q.incomingCueMs}")
        assertTrue(q.incomingCueMs in house("b", a4min).beatTimesMs().map { it.toLong() }.toSet())
    }

    @Test
    fun aFastBeatOnlyTrackStillGetsAFadeOfAtLeastFourSeconds() {
        val p = plan(track("a", a4min), track("b", a4min), house("a", a4min, bpm = 174f), house("b", a4min, bpm = 174f))
        assertEquals("automix-planned-beat-only", p.reason)
        // 16 beats of 345 ms = 5.5 s: 8 beats would be under the 6 s floor of a fast overlap.
        assertEquals(16.0, p.fadeDurationMs / (60_000.0 / 174.0), 0.05)
    }

    @Test
    fun aMixOfOneBarTrustedAndOneBeatOnlyTrackIsBeatOnly() {
        val bars = analysis("a", a4min)
        val flat = house("b", a4min)
        assertEquals("automix-planned-beat-only", plan(track("a", a4min), track("b", a4min), bars, flat).reason)
        val flatFirst = house("a", a4min)
        val barsSecond = analysis("b", a4min)
        assertEquals("automix-planned-beat-only", plan(track("a", a4min), track("b", a4min), flatFirst, barsSecond).reason)
        // At the downbeat gate the bars are trusted again.
        val at = house("b", a4min, downbeatConfidence = 0.2f)
        assertEquals("smart-duration", plan(track("a", a4min), track("b", a4min), bars, at).reason)
        val below = house("b", a4min, downbeatConfidence = 0.19f)
        assertEquals("automix-planned-beat-only", plan(track("a", a4min), track("b", a4min), bars, below).reason)
    }

    @Test
    fun onlyALowBeatConfidenceFallsBackToTheTimedFade() {
        val dur = 180_000L
        val noBeats = analysis("a", dur, beatConfidence = 0.1f, downbeatConfidence = 0.05f)
        val p = plan(track("a", dur), track("b", dur), noBeats, house("b", dur))
        println("automix-metric: beat confidence 0.1 and downbeat 0.05 -> ${p.reason}, fade ${p.fadeDurationMs}")
        assertEquals("automix-planned-low-confidence", p.reason)
        assertEquals(8_000L, p.fadeDurationMs)
        assertEquals(450L, p.incomingCueMs)
        // The beat gate is 0.2 and inclusive.
        val atGate = analysis("a", dur, beatConfidence = 0.2f, downbeatConfidence = 0.05f)
        assertEquals("automix-planned-beat-only", plan(track("a", dur), track("b", dur), atGate, house("b", dur)).reason)
    }

    @Test
    fun trailingSilenceMovesTheBeatOnlyWindowToTheLastBeatBeforeTheContentEnd() {
        val out = house("a", a4min, contentEndMs = 238_000)
        val p = plan(track("a", a4min), track("b", a4min), out, house("b", a4min))
        // Beats are at 230 + 500 k: the last one at or before 238 000 is 237 730.
        assertEquals(237_730L, p.transitionEndMs)
        assertEquals(229_730L, p.transitionStartMs)
    }

    @Test
    fun aBeatGridThatStopsEarlyGivesTheRescueFadeNotAWrongWindow() {
        val short = house("a", a4min).copy(beats = BeatGrid(230, 500f, List(100) { 0 }))
        val p = plan(track("a", a4min), track("b", a4min), short, house("b", a4min))
        assertEquals("automix-fallback-invalid-window", p.reason)
        assertTrue(p.fadeDurationMs in 2_000L..6_000L)
        assertEquals(a4min, p.transitionEndMs)
    }

    @Test
    fun everyBeatOnlyMixIsWholeBeatsOnTheGrid() {
        val tempos = listOf(70f, 87f, 100f, 120f, 128f, 140f, 174f)
        for (bpmOut in tempos) {
            for (bpmIn in tempos) {
                for (dur in listOf(50_000L, 180_000L, 420_000L)) {
                    val cur = house("a", dur, bpm = bpmOut)
                    val next = house("b", dur, bpm = bpmIn, mixIn = listOf(MixCandidate(24_000, 0.9f, MixCandidateType.INTRO_DROP)))
                    val p = plan(track("a", dur), track("b", dur), cur, next)
                    val label = "$bpmOut -> $bpmIn, $dur"
                    assertEquals("automix-planned-beat-only", p.reason, label)
                    val beat = 60_000.0 / bpmOut
                    val beatsInFade = p.fadeDurationMs / beat
                    assertEquals(round(beatsInFade), beatsInFade, 0.01, "$label: $beatsInFade beats")
                    assertTrue(p.transitionStartMs in cur.beatTimesMs().map { it.toLong() }.toSet(), label)
                    assertTrue(p.transitionEndMs in cur.beatTimesMs().map { it.toLong() }.toSet(), label)
                    assertTrue(p.fadeDurationMs in 4_000L..8_000L, "$label fade ${p.fadeDurationMs}")
                    assertTrue(p.incomingCueMs in 0L..(dur / 4), "$label cue ${p.incomingCueMs}")
                }
            }
        }
    }

    @Test
    fun theBeatOnlyPlanMapsOntoThePlannedMixWindow() {
        val p = plan(track("a", a4min), track("b", a4min), house("a", a4min), house("b", a4min))
        val window = assertNotNull(p.toPlannedMixWindow())
        assertEquals("automix-planned-beat-only", window.reason)
        assertEquals(p.transitionStartMs, window.startMs)
        assertEquals(p.transitionEndMs, window.endMs)
    }

    @Test
    fun aZeroContentEndMeansUnknownAndIsTreatedAsNoAnalysis() {
        val dur = 180_000L
        val unknown = analysis("a", dur, contentEndMs = 0)
        val p = plan(track("a", dur), track("b", dur), unknown, analysis("b", dur))
        assertEquals("automix-planned", p.reason)
        assertEquals(dur, p.transitionEndMs, "0 is not a position: the window still ends at the track end")
        assertEquals(dur - 8_000L, p.transitionStartMs)
        val q = plan(track("a", dur), track("b", dur), analysis("a", dur), analysis("b", dur, contentEndMs = 0))
        assertEquals("automix-planned", q.reason)
        assertEquals(450L, q.incomingCueMs, "an unknown analysis does not set the cue")
    }

    @Test
    fun theMixNeverOpensMoreThanTheLeadWindowBeforeTheEnd() {
        // Interior mix-out 11 s before the end with a long fade: the start is held to 18 s before the track end.
        val out =
            analysis(
                "a",
                a4min,
                bpm = 80f,
                mixOut =
                    listOf(
                        MixCandidate(229_000, 0.95f, MixCandidateType.ENERGY_CLIFF),
                        MixCandidate(240_000, 0.4f, MixCandidateType.CONTENT_END),
                    ),
            )
        val next = analysis("b", a4min, bpm = 140f)
        val p = plan(track("a", a4min), track("b", a4min), out, next)
        assertTrue(p.transitionStartMs >= a4min - 18_000L, "start ${p.transitionStartMs}")
        assertEquals(p.transitionEndMs - p.transitionStartMs, p.fadeDurationMs)
    }

    @Test
    fun everyMixKeepsItsInvariants() {
        val tempos = listOf(70f, 87f, 100f, 120f, 128f, 140f, 174f)
        val durations = listOf(50_000L, 90_000L, 180_000L, 240_000L, 420_000L)
        for (bpmOut in tempos) {
            for (bpmIn in tempos) {
                for (dur in durations) {
                    val cur = analysis("a", dur, bpm = bpmOut)
                    val drop = listOf(MixCandidate(24_000, 0.9f, MixCandidateType.INTRO_DROP))
                    val next = analysis("b", dur, bpm = bpmIn, introEndMs = 24_000, mixIn = drop)
                    val p = plan(track("a", dur), track("b", dur), cur, next)
                    val label = "$bpmOut -> $bpmIn, $dur"
                    assertEquals("smart-duration", p.reason, label)
                    assertTrue(p.transitionStartMs >= 0L && p.transitionEndMs <= dur, label)
                    assertEquals(p.transitionEndMs - p.transitionStartMs, p.fadeDurationMs, label)
                    // B2: 4-8 s as before, unless the pair is the same tempo and its edges are known (then up to 8 bars, never past
                    // a quarter of the shorter song or 32 s).
                    val sameTempo = abs(1.0 - AutomixPlanner.foldedTempoRatio(bpmOut.toDouble(), bpmIn.toDouble())) <= 0.01
                    val longest = if (sameTempo) minOf(32_000L, dur / 4) else 8_000L
                    assertTrue(p.fadeDurationMs in 4_000L..maxOf(8_000L, longest), "$label fade ${p.fadeDurationMs}")
                    assertTrue(p.incomingCueMs in 0L..(dur / 4), "$label cue ${p.incomingCueMs}")
                    assertTrue(p.transitionStartMs >= dur - 18_000L.coerceAtLeast(p.fadeDurationMs + 4_000L), label)
                }
            }
        }
    }

    // ---- Gapless, repeat and live ---------------------------------------------------------------------------------------

    @Test
    fun theSameAlbumIsGapless() {
        val p =
            plan(
                track("a", a4min),
                track("b", a4min),
                analysis("a", a4min),
                analysis("b", a4min),
                positionMs = 239_000L,
                queue = PlannerQueueState(sameAlbumGapless = true),
            )
        assertEquals(PlanStyle.GAPLESS, p.style)
        assertTrue(p.isGapless)
        assertEquals("same-album-gapless", p.reason)
        assertEquals(0L, p.fadeDurationMs)
        assertEquals(a4min, p.transitionStartMs)
        assertEquals(a4min, p.transitionEndMs)
        assertFalse(p.shouldStart)
        assertFalse(p.isRealMix)
        assertFalse(p.markerVisible)
        assertNull(p.toPlannedMixWindow())
        // Also with no analysis at all, and for a short track.
        assertTrue(plan(track("a", a4min), track("b", a4min), null, null, queue = PlannerQueueState(sameAlbumGapless = true)).isGapless)
        assertTrue(plan(track("a", 30_000), track("b", a4min), null, null, queue = PlannerQueueState(sameAlbumGapless = true)).isGapless)
    }

    @Test
    fun repeatOneNeverMixesASongIntoItself() {
        val p =
            plan(
                track("a", a4min),
                track("a", a4min),
                analysis("a", a4min),
                analysis("a", a4min),
                queue = PlannerQueueState(repeatOne = true),
            )
        assertEquals(PlanStyle.GAPLESS, p.style)
        assertEquals("repeat-one-gapless-restart", p.reason)
        assertFalse(p.isRealMix)
        assertFalse(p.shouldStart)
        assertEquals(0L, p.fadeDurationMs)
        assertNull(p.toPlannedMixWindow())
        // Repeat-one wins over the short-track and the no-analysis rules.
        val shortRepeat = plan(track("a", 20_000), track("b", 99_000), null, null, queue = PlannerQueueState(repeatOne = true))
        assertEquals("repeat-one-gapless-restart", shortRepeat.reason)
    }

    @Test
    fun theSameSongTwiceInARowIsAGaplessRestartToo() {
        val p = plan(track("song", a4min), track("song", a4min), analysis("song", a4min), analysis("song", a4min))
        assertEquals(PlanStyle.GAPLESS, p.style)
        assertEquals("same-song-gapless-restart", p.reason)
        assertFalse(p.isRealMix)
        assertNull(p.toPlannedMixWindow())
        // Different songs with an empty id are not "the same song".
        val blank = plan(track("", a4min), track("", a4min), null, null)
        assertEquals("automix-planned", blank.reason)
    }

    @Test
    fun liveAndPodcastMaterialGetsAnEqualPowerFade() {
        val p = plan(track("a", a4min, title = "Live at Wembley"), track("b", a4min), analysis("a", a4min), analysis("b", a4min))
        assertEquals("speech-or-live-smooth-fallback", p.reason)
        assertEquals(PlanStyle.EQUAL_POWER, p.style)
        assertEquals(8_000L, p.fadeDurationMs)
        assertEquals(GainCurve.EQUAL_POWER, p.gainCurve)
        assertEquals(0L, p.incomingCueMs)
        assertFalse(p.isRealMix, "an equal-power fade is not a real mix (Obsidian)")
        // A word only inside another word does not count.
        val alive = track("a", a4min, title = "Alive")
        val deliver = track("b", a4min, title = "Deliver")
        val p2 = plan(alive, deliver, analysis("a", a4min), analysis("b", a4min))
        assertEquals("smart-duration", p2.reason)
    }

    @Test
    fun theLiveRuleComesAfterTheManualAndTheNoAnalysisBranchesLikeObsidian() {
        val live = track("a", a4min, title = "Live at Wembley")
        val podcast = track("b", a4min, album = "Daily Podcast")
        // Analysis off: the user's own fade wins.
        val manual = plan(live, podcast, analysis("a", a4min), analysis("b", a4min), settings = PlannerSettings(false, 10))
        assertEquals("automix-manual-timed", manual.reason)
        assertEquals(10_000L, manual.fadeDurationMs)
        // No usable analysis: the 6.5 / 8 / 9 s fallback, not the live fade.
        val none = plan(live, podcast, null, null)
        assertEquals("automix-planned", none.reason)
        assertEquals(8_000L, none.fadeDurationMs)
        assertEquals(450L, none.incomingCueMs)
        // An analysed pair of live material gets the live fade, even when the grid is not trusted.
        val untrusted = plan(live, podcast, analysis("a", a4min, beatConfidence = 0.05f), analysis("b", a4min))
        assertEquals("speech-or-live-smooth-fallback", untrusted.reason)
    }

    // ---- Settings and edge cases ---------------------------------------------------------------------------------------

    @Test
    fun withAnalysisOffTheFadeIsTheUsersTimeClampedTo4To30Seconds() {
        fun fade(sec: Int) = plan(track("a", a4min), track("b", a4min), null, null, settings = PlannerSettings(false, sec)).fadeDurationMs
        assertEquals(20_000L, fade(20))
        assertEquals(4_000L, fade(1))
        assertEquals(30_000L, fade(99))
        val manual = PlannerSettings(dynamicAnalysis = false, fallbackFadeSec = 10)
        val p = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), analysis("b", a4min), settings = manual)
        assertEquals("automix-manual-timed", p.reason)
        assertEquals(a4min - 10_000L, p.transitionStartMs)
        assertEquals(0L, p.incomingCueMs)
    }

    @Test
    fun noDurationBlocksThePlan() {
        val p = plan(track("a", 0), track("b", a4min), null, null)
        assertTrue(p.blocked)
        assertEquals("no-duration", p.reason)
        assertEquals(PlanStyle.BLOCKED, p.style)
        assertFalse(p.shouldStart)
        assertNull(p.toPlannedMixWindow())
    }

    @Test
    fun theFadeNeverExceedsHalfOfAVeryShortIncomingTrack() {
        val p = plan(track("a", a4min), track("b", 6_000), null, null)
        assertTrue(p.fadeDurationMs <= 3_000L, "fade ${p.fadeDurationMs}")
        val q = plan(track("a", a4min), track("b", 6_000), analysis("a", a4min), analysis("b", 6_000))
        assertTrue(q.fadeDurationMs <= 3_000L, "fade ${q.fadeDurationMs}")
        assertTrue(q.incomingCueMs <= 1_500L)
    }

    @Test
    fun shouldStartFollowsThePosition() {
        val cur = analysis("a", a4min)
        val next = analysis("b", a4min)

        fun start(position: Long) = plan(track("a", a4min), track("b", a4min), cur, next, position).shouldStart
        assertFalse(start(0L))
        assertFalse(start(231_999L))
        assertTrue(start(232_000L))
        assertTrue(start(239_999L))
        assertFalse(start(a4min), "at the window end there is nothing to start")
        assertFalse(start(a4min + 1_000L))
        // The plan itself does not move with the position.
        val early = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), analysis("b", a4min), 10_000L)
        val late = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), analysis("b", a4min), 237_000L)
        assertEquals(early.copy(shouldStart = false), late.copy(shouldStart = false))
    }

    @Test
    fun shouldStartIsFalseOncePastTheWindowEndOrInTrailingSilence() {
        // The music ends at 238 s of 240 s: the window is [230 000, 238 000) (B2: a same-tempo pair blends 4 bars, 8 s).
        val cur = analysis("a", a4min, contentEndMs = 238_000)
        val next = analysis("b", a4min)

        fun start(position: Long) = plan(track("a", a4min), track("b", a4min), cur, next, position)
        assertFalse(start(229_999L).shouldStart)
        assertTrue(start(230_000L).shouldStart)
        assertTrue(start(237_999L).shouldStart)
        assertFalse(start(238_000L).shouldStart, "the window has ended")
        assertFalse(start(239_500L).shouldStart, "trailing silence")
        assertEquals(238_000L, start(239_500L).transitionEndMs)
        // The same for the timed fallback with a believed content end, and for the beat-only tier.
        val untrusted = analysis("a", a4min, beatConfidence = 0.05f, contentEndMs = 238_000)
        val timed = plan(track("a", a4min), track("b", a4min), untrusted, next, 239_000L)
        assertEquals(238_000L, timed.transitionEndMs)
        assertFalse(timed.shouldStart)
        val flat = plan(track("a", a4min), track("b", a4min), house("a", a4min, contentEndMs = 238_000), house("b", a4min), 239_000L)
        assertEquals("automix-planned-beat-only", flat.reason)
        assertFalse(flat.shouldStart)
        val inside = plan(track("a", a4min), track("b", a4min), house("a", a4min, contentEndMs = 238_000), house("b", a4min), 235_000L)
        assertTrue(inside.shouldStart)
    }

    @Test
    fun aVeryShortTrackCanStartAsSoonAsItsWindowOpens() {
        // 1.2 s: the 1 s fade opens at 200 ms, earlier than the 500 ms start-of-track guard.
        val p0 = plan(track("a", 1_200), track("b", 200_000), null, null, 0L)
        assertEquals(200L, p0.transitionStartMs)
        assertFalse(p0.shouldStart, "a restored position of 0 never starts a mix")
        assertTrue(plan(track("a", 1_200), track("b", 200_000), null, null, 300L).shouldStart)
        assertFalse(plan(track("a", 1_200), track("b", 200_000), null, null, 1_200L).shouldStart)
    }

    @Test
    fun theUnknownIncomingLengthTakesTheAnalysisThenTheDefault() {
        val next = track("b", 0)
        val withAnalysis = plan(track("a", a4min), next, analysis("a", a4min), analysis("b", 100_000))
        assertEquals("smart-duration", withAnalysis.reason)
        assertTrue(withAnalysis.incomingCueMs <= 25_000L)
        val without = plan(track("a", a4min), next, null, null)
        assertEquals(8_000L, without.fadeDurationMs)
    }

    // ---- The plan as A7 and A8 consume it ----------------------------------------------------------------------------------

    @Test
    fun aMixMapsOntoThePlannedMixWindow() {
        val mixIn = listOf(MixCandidate(16_000, 0.9f, MixCandidateType.INTRO_DROP))
        val p = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), analysis("b", a4min, mixIn = mixIn))
        val window = assertNotNull(p.toPlannedMixWindow())
        assertEquals("a", window.trackId)
        assertEquals(p.transitionStartMs, window.startMs)
        assertEquals(p.transitionEndMs, window.endMs)
        assertEquals(p.incomingCueMs, window.incomingCueMs)
        assertEquals(p.reason, window.reason)
        assertTrue(window.isRealMix)
        println("automix-metric: plan -> window $window, fade ${p.fadeDurationMs}")
        // The timed plans map as well, and a plan with its marker off does not.
        val timed = assertNotNull(plan(track("a", a4min), track("b", a4min), null, null).toPlannedMixWindow())
        assertEquals(a4min - 8_000L, timed.startMs)
        assertEquals(450L, timed.incomingCueMs)
        assertNull(p.copy(markerVisible = false).toPlannedMixWindow())
    }

    @Test
    fun theGainCurveIsTheFilterShapeWithEqualPowerEnds() {
        val c = GainCurve.FILTER
        assertEquals(0f, c.incoming(0f), 1e-6f)
        assertEquals(1f, c.incoming(1f), 1e-6f)
        assertEquals(1f, c.outgoing(0f), 1e-6f)
        assertEquals(0f, c.outgoing(1f), 1e-6f)
        // sin(0.5^0.8 * pi/2) = 0.7847, cos(0.5^1.6 * pi/2) = 0.8679
        assertEquals(0.7847f, c.incoming(0.5f), 1e-3f)
        assertEquals(0.8679f, c.outgoing(0.5f), 1e-3f)
        // Out-of-range progress is clamped.
        assertEquals(0f, c.incoming(-1f), 1e-6f)
        assertEquals(1f, c.incoming(2f), 1e-6f)
        // Plain equal power keeps the power sum at 1.
        val e = GainCurve.EQUAL_POWER
        for (i in 0..10) {
            val p = i / 10f
            val sum = e.incoming(p) * e.incoming(p) + e.outgoing(p) * e.outgoing(p)
            assertEquals(1f, sum, 1e-5f)
        }
        // The FILTER pair overshoots a unit sum at the midpoint, so the headroom trim steps in.
        val i = c.incoming(0.5f)
        val o = c.outgoing(0.5f)
        val trim = c.headroom(i, o)
        assertTrue(trim < 1f && trim > 0.7f)
        assertEquals(1f, c.headroom(0.3f, 0.4f))
    }

    @Test
    fun theConstantsMatchTheRecordedObsidianValues() {
        assertEquals(4_000L, PlannerConstants.MIN_FADE_MS)
        assertEquals(12_000L, PlannerConstants.MAX_FADE_MS)
        assertEquals(8_000L, PlannerConstants.MAX_FADE_NO_TRAITS_MS)
        assertEquals(30_000L, PlannerConstants.MAX_MANUAL_FADE_MS)
        assertEquals(450L, PlannerConstants.INCOMING_CUE_MS)
        assertEquals(45_000L, PlannerConstants.MIN_SMART_DURATION_MS)
        assertEquals(0.8f, PlannerConstants.FILTER_RISE_SHAPE)
        assertEquals(1.6f, PlannerConstants.FILTER_FALL_SHAPE)
        assertEquals(0.25, PlannerConstants.MAX_INCOMING_SKIP_FRACTION)
    }

    // ---- Fix round 1: crash, curves, caps, floor, metre ---------------------------------------------------------------------

    /** A 60 s track at 30 BPM: a grid of [beats] beats from 0 and no cue candidate, so the cue chain reaches its last step. */
    private fun slowTrack(
        id: String,
        beats: Int,
    ) = analysis(
        id,
        (beats * 2_000L).coerceAtLeast(60_000L),
        bpm = 30f,
        firstBeatMs = 0,
        audibleStartMs = 0,
        mixIn = emptyList(),
        phrases = listOf(0),
    ).let { a -> a.copy(beats = BeatGrid(0, 2_000f, List(beats) { 0 })) }

    @Test
    fun anIncomingGridWithExactlyEightDownbeatsDoesNotCrash() {
        for (beats in listOf(25, 28, 29, 30, 31, 32, 33, 36, 40)) {
            val inc = slowTrack("b", beats)
            assertEquals(((beats + 3) / 4), inc.downbeatTimesMs().size, "downbeats for $beats beats")
            val dur = 60_000L.coerceAtLeast(beats * 2_000L)
            val p = plan(track("a", a4min), track("b", dur), analysis("a", a4min), inc)
            assertEquals("smart-duration", p.reason, "beats $beats")
            assertTrue(p.incomingCueMs in 0L..(dur / 4), "beats $beats cue ${p.incomingCueMs}")
        }
    }

    @Test
    fun aShortIncomingGridPicksTheLastDownbeatWhenThereAreFewerThanNine() {
        val inc = slowTrack("b", 29)
        assertEquals(8, inc.downbeatTimesMs().size)
        // Make the 25% limit loose enough that the last downbeat (index 7, 56 s) would be reachable by the fraction alone.
        val dur = 240_000L
        val wide = inc.copy(durationMs = dur, contentEndMs = dur.toInt())
        val p = plan(track("a", a4min), track("b", dur), analysis("a", a4min), wide)
        // The last downbeat (index 7) is the target, but the cue is also held to 45 s past the audible start (phase B follow-up:
        // a cue 56 s into a song skips music the listener expects), so the target is the last downbeat within that limit. The
        // track starts one fade earlier so that point lands on the fade.
        val limit = AutomixPlanner.incomingSkipLimit(dur, wide)
        val target = wide.downbeatTimesMs().last { it <= limit }.toLong()
        assertEquals(target - p.fadeDurationMs, p.incomingCueMs, "the last downbeat within the skip limit")
    }

    @Test
    fun planNeverThrowsAndAnswersWithATimedFadeWhenSomethingGoesWrong() {
        // An analyser metre source that blows up reaches the beat-only branch: the plan must still come back.
        val p =
            AutomixPlanner.planWith(
                track("a", a4min),
                track("b", a4min),
                house("a", a4min),
                house("b", a4min),
                0L,
                PlannerSettings(),
                PlannerQueueState(),
            ) { error("metre source failed") }
        assertEquals("automix-fallback-unexpected-error", p.reason)
        assertEquals(a4min, p.transitionEndMs)
        assertEquals(PlanStyle.TIMED, p.style)
        assertTrue(p.fadeDurationMs in 2_000L..6_000L)
        assertEquals("b", p.nextTrackId)
        // Hostile inputs do not throw either.
        val hostile =
            listOf(
                Long.MIN_VALUE,
                -1L,
                Long.MAX_VALUE,
            )
        for (position in hostile) {
            val q = plan(track("a", a4min), track("b", 1), analysis("a", a4min), analysis("b", a4min), position)
            assertTrue(q.transitionStartMs <= q.transitionEndMs)
        }
        val emptyGrid = analysis("a", a4min).copy(beats = BeatGrid(0, 0f, emptyList()), bpm = 0f)
        assertTrue(plan(track("a", a4min), track("b", a4min), emptyGrid, emptyGrid).transitionStartMs >= 0L)
    }

    @Test
    fun noNextTrackBlocksThePlanAndEveryPlanNamesTheTrackItLeadsInto() {
        val none = plan(track("a", a4min), null, analysis("a", a4min), null)
        assertTrue(none.blocked)
        assertEquals("no-next-track", none.reason)
        assertEquals("", none.nextTrackId)
        assertNull(none.toPlannedMixWindow())
        assertEquals("b", plan(track("a", a4min), track("b", a4min), analysis("a", a4min), analysis("b", a4min)).nextTrackId)
        assertEquals("b", plan(track("a", a4min), track("b", a4min), null, null).nextTrackId)
        val album = PlannerQueueState(sameAlbumGapless = true)
        assertEquals("b", plan(track("a", a4min), track("b", a4min), null, null, queue = album).nextTrackId)
        assertEquals("b", plan(track("a", 0), track("b", a4min), null, null).nextTrackId)
    }

    @Test
    fun phaseAMixesAndFallbacksUsePlainEqualPowerAndAdvancedUsesTheFilterShapes() {
        val cur = analysis("a", a4min)
        val next = analysis("b", a4min)
        val basic = plan(track("a", a4min), track("b", a4min), cur, next)
        assertEquals(GainCurve.EQUAL_POWER, basic.gainCurve)
        assertEquals(GainCurve.EQUAL_POWER, plan(track("a", a4min), track("b", a4min), null, null).gainCurve)
        assertEquals(GainCurve.EQUAL_POWER, plan(track("a", 30_000), track("b", a4min), null, null).gainCurve)
        val advanced = PlannerSettings(advanced = true)
        assertEquals(GainCurve.FILTER, plan(track("a", a4min), track("b", a4min), cur, next, settings = advanced).gainCurve)
        val flat = plan(track("a", a4min), track("b", a4min), house("a", a4min), house("b", a4min), settings = advanced)
        assertEquals(GainCurve.FILTER, flat.gainCurve)
        // Timed fades never use the shapes, advanced or not.
        assertEquals(GainCurve.EQUAL_POWER, plan(track("a", a4min), track("b", a4min), null, null, settings = advanced).gainCurve)
        // Equal power keeps the power sum at 1; the amplitude sum still exceeds 1 mid-fade, so the headroom trim
        // (1/sqrt(sum)) applies, as in Obsidian's non-advanced path.
        val c = basic.gainCurve
        for (i in 0..20) {
            val q = i / 20f
            val sum = c.incoming(q) * c.incoming(q) + c.outgoing(q) * c.outgoing(q)
            assertEquals(1f, sum, 1e-5f)
        }
        assertEquals(0.841f, c.headroom(c.incoming(0.5f), c.outgoing(0.5f)), 1e-3f)
    }

    @Test
    fun withoutPairTraitsAnAnalysedFadeIsHeldTo8SecondsUnlessAdvanced() {
        val cur = analysis("a", a4min, bpm = 87f)
        val next = analysis("b", a4min, bpm = 120f)
        val basic = plan(track("a", a4min), track("b", a4min), cur, next)
        println("automix-metric: 87 -> 120 BPM, no traits -> fade ${basic.fadeDurationMs}")
        assertEquals("smart-duration", basic.reason)
        assertEquals(8_000L, basic.fadeDurationMs)
        val advanced = plan(track("a", a4min), track("b", a4min), cur, next, settings = PlannerSettings(advanced = true))
        println("automix-metric: 87 -> 120 BPM, advanced -> fade ${advanced.fadeDurationMs}")
        assertTrue(advanced.fadeDurationMs in 8_001L..12_000L, "advanced fade ${advanced.fadeDurationMs}")
        // The same cap holds on the beat-only tier.
        val flat = plan(track("a", a4min), track("b", a4min), house("a", a4min, bpm = 87f), house("b", a4min, bpm = 120f))
        assertEquals("automix-planned-beat-only", flat.reason)
        assertTrue(flat.fadeDurationMs <= 8_000L, "beat-only fade ${flat.fadeDurationMs}")
    }

    @Test
    fun theFourSecondFloorGivesWayOnlyWhenTheIncomingTrackIsTooShortToCarryIt() {
        // 174 BPM into a 10 s track: 8 beats would be 2.8 s; the floor is 4 s (half of 10 s is 5 s), so it is reached.
        for (incoming in listOf(10_000L, 12_000L, 30_000L)) {
            val bars = plan(track("a", a4min), track("b", incoming), analysis("a", a4min, bpm = 174f), analysis("b", incoming, bpm = 174f))
            assertTrue(bars.fadeDurationMs >= 4_000L, "bars: incoming $incoming fade ${bars.fadeDurationMs}")
            val flat = plan(track("a", a4min), track("b", incoming), house("a", a4min, bpm = 174f), house("b", incoming, bpm = 174f))
            assertEquals("automix-planned-beat-only", flat.reason)
            assertTrue(flat.fadeDurationMs >= 4_000L, "beat-only: incoming $incoming fade ${flat.fadeDurationMs}")
        }
        // A 6 s incoming track cannot carry 4 s: the floor is half of it.
        for (a in listOf(analysis("a", a4min), house("a", a4min))) {
            val incomingAnalysis = if (a.downbeatConfidence > 0.5f) analysis("b", 6_000) else house("b", 6_000)
            val p = plan(track("a", a4min), track("b", 6_000), a, incomingAnalysis)
            assertTrue(p.fadeDurationMs in 1_000L..3_500L, "${p.reason}: fade ${p.fadeDurationMs}")
            assertTrue(p.fadeDurationMs < 6_000L)
        }
    }

    @Test
    fun theRescueFadeKeepsTheCueInsideAQuarterOfAVeryShortIncomingTrack() {
        val short = house("a", a4min).copy(beats = BeatGrid(230, 500f, List(100) { 0 }))
        val p = plan(track("a", a4min), track("b", 1_500), short, house("b", 1_500))
        println("automix-metric: rescue with a 1.5 s incoming -> ${p.reason}, cue ${p.incomingCueMs}, fade ${p.fadeDurationMs}")
        assertTrue(p.incomingCueMs <= 375L, "cue ${p.incomingCueMs}")
        assertTrue(p.fadeDurationMs <= 750L + 1L, "fade ${p.fadeDurationMs}")
        val rescue = plan(track("a", a4min), track("b", 200_000), short, house("b", 200_000))
        assertEquals("automix-fallback-invalid-window", rescue.reason)
        assertEquals(450L, rescue.incomingCueMs)
    }

    @Test
    fun theBeatOnlyLengthFollowsTheReportedMetre() {
        val beat = 500.0

        fun beatsOf(perBar: Int?): Int {
            val p = planWithMetre(track("a", a4min), track("b", a4min), house("a", a4min), house("b", a4min), perBar)
            assertEquals("automix-planned-beat-only", p.reason)
            return (p.fadeDurationMs / beat).toInt()
        }
        assertEquals(16, beatsOf(null), "no metre reported: 4 bars of 4 beats")
        assertEquals(16, beatsOf(4), "four beats to the bar is the same as unknown")
        val threeFour = beatsOf(3)
        assertEquals(0, threeFour % 3, "3/4: whole bars, not 8 beats ($threeFour)")
        assertTrue(threeFour in listOf(6, 12), "3/4 uses 2 or 4 bars: $threeFour")
        assertEquals(12, threeFour, "the ordinary blend is 4 bars")
        val sixEight = beatsOf(6)
        assertEquals(0, sixEight % 6, "6/8: whole bars ($sixEight)")
        assertEquals(16, beatsOf(1), "a nonsense metre is ignored")
        assertEquals(16, beatsOf(40), "a nonsense metre is ignored")
    }

    @Test
    fun aThreeFourGridKeepsWholeBarsAcrossTemposAndStillStartsAndEndsOnBeats() {
        for (bpm in listOf(70f, 87f, 100f, 120f, 140f, 174f)) {
            for (perBar in listOf(3, 6)) {
                val cur = house("a", a4min, bpm = bpm)
                val next = house("b", a4min, bpm = bpm)
                val p = planWithMetre(track("a", a4min), track("b", a4min), cur, next, perBar)
                val beat = 60_000.0 / bpm
                val count = round(p.fadeDurationMs / beat).toInt()
                val label = "$bpm BPM, $perBar per bar: ${p.fadeDurationMs} ms = $count beats"
                assertEquals("automix-planned-beat-only", p.reason, label)
                assertEquals(0, count % perBar, label)
                assertTrue(p.fadeDurationMs in 4_000L..8_000L, label)
                assertTrue(p.transitionStartMs in cur.beatTimesMs().map { it.toLong() }.toSet(), label)
                assertTrue(p.transitionEndMs in cur.beatTimesMs().map { it.toLong() }.toSet(), label)
            }
        }
    }

    @Test
    fun theBeatOnlyCueIsAlwaysOnTheGridAndInsideTheQuarterLimit() {
        // A quarter of 241 s is 60 250 ms and beats are at 230 + 500 k: drops all around the limit must come out on a beat.
        val dur = 241_000L
        for (drop in 50_000..60_250 step 137) {
            val late = listOf(MixCandidate(drop, 0.9f, MixCandidateType.MAIN_DROP))
            val next = house("b", dur, mixIn = late)
            val p = plan(track("a", a4min), track("b", dur), house("a", a4min), next)
            val beats = next.beatTimesMs().map { it.toLong() }.toSet()
            assertTrue(p.incomingCueMs <= dur / 4, "drop $drop: cue ${p.incomingCueMs}")
            assertTrue(p.incomingCueMs in beats, "drop $drop: cue ${p.incomingCueMs} is on a beat")
        }
    }

    /** Independent outgoing and incoming lengths, content ends and positions, for the three kinds of plan. */
    @Test
    fun everyPlanKeepsItsInvariantsAcrossLengthsContentEndsAndPositions() {
        val outgoing = listOf(4_000L, 44_000L, 60_000L, 240_000L)
        val incoming = listOf(2_000L, 6_000L, 10_000L, 30_000L, 240_000L)
        var plans = 0
        for (out in outgoing) {
            for (inc in incoming) {
                for (endKind in 0..3) {
                    val contentEnd =
                        when (endKind) {
                            0 -> out
                            1 -> out - 2_000L
                            2 -> out * 6 / 10
                            else -> 1_500L
                        }.toInt()
                    val kinds =
                        listOf(
                            "bars" to (analysis("a", out, contentEndMs = contentEnd) to analysis("b", inc)),
                            "beats" to (house("a", out, contentEndMs = contentEnd) to house("b", inc)),
                            "none" to (null to null),
                        )
                    for ((kind, pair) in kinds) {
                        val base = plan(track("a", out), track("b", inc), pair.first, pair.second, 0L)
                        val positions =
                            listOf(
                                -5L,
                                0L,
                                base.transitionStartMs - 1,
                                base.transitionStartMs,
                                (base.transitionStartMs + base.transitionEndMs) / 2,
                                base.transitionEndMs - 1,
                                base.transitionEndMs,
                                base.transitionEndMs + 1,
                                out,
                                out * 2,
                                Long.MAX_VALUE,
                            )
                        for (position in positions) {
                            val p = plan(track("a", out), track("b", inc), pair.first, pair.second, position)
                            val window = "${p.transitionStartMs}..${p.transitionEndMs}"
                            val label = "$kind out $out in $inc end $contentEnd pos $position -> ${p.reason} $window"
                            plans++
                            assertFalse(p.blocked, label)
                            assertTrue(p.transitionStartMs in 0L..p.transitionEndMs, label)
                            assertTrue(p.transitionEndMs <= out, label)
                            assertEquals(p.transitionEndMs - p.transitionStartMs, p.fadeDurationMs, label)
                            assertTrue(p.incomingCueMs in 0L..(inc / 4), "$label cue ${p.incomingCueMs}")
                            assertTrue(p.fadeDurationMs <= out && p.fadeDurationMs <= inc, "$label fade ${p.fadeDurationMs}")
                            assertEquals("b", p.nextTrackId, label)
                            // shouldStart is exactly "inside the window", apart from the start-of-track guard.
                            val inside = position >= p.transitionStartMs && position < p.transitionEndMs
                            if (p.shouldStart) assertTrue(inside, "$label: started outside the window")
                            if (position >= p.transitionEndMs) assertFalse(p.shouldStart, "$label: started past the window")
                            if (inside && position > 1_000L) assertTrue(p.shouldStart, "$label: inside the window but not started")
                            if (p.reason == "smart-duration" || p.reason == "automix-planned-beat-only") {
                                assertTrue(p.fadeDurationMs <= 8_000L, "$label fade ${p.fadeDurationMs}")
                                // Whole beats (500 ms here) may land one beat short of the floor on the beat-only tier.
                                val slack = if (kind == "beats") 500L else 0L
                                val floor = minOf(4_000L, inc / 2, p.transitionEndMs / 2)
                                assertTrue(p.fadeDurationMs >= floor - slack, "$label fade ${p.fadeDurationMs}")
                                assertTrue(p.fadeDurationMs >= 1_000L, "$label: a mix is never under 1 s")
                            }
                        }
                    }
                }
            }
        }
        println("automix-metric: matrix sweep checked $plans plans")
        assertTrue(plans > 1_000)
    }

    // ---- Fix round 2 ------------------------------------------------------------------------------------------------------

    @Test
    fun aContentEndUnderTwoSecondsGivesTheRescueFadeNotASubSecondMix() {
        val dur = a4min
        for (contentEnd in listOf(500, 1_000, 1_500, 1_900)) {
            for (kind in listOf("bars", "beats")) {
                val out = if (kind == "bars") analysis("a", dur, contentEndMs = contentEnd) else house("a", dur, contentEndMs = contentEnd)
                val inc = if (kind == "bars") analysis("b", dur) else house("b", dur)
                val p = plan(track("a", dur), track("b", dur), out, inc)
                val label = "$kind content end $contentEnd -> ${p.reason} ${p.transitionStartMs}..${p.transitionEndMs}"
                if (kind == "bars" || p.reason != "automix-planned-beat-only") {
                    assertEquals("automix-fallback-invalid-window", p.reason, label)
                    assertEquals(dur, p.transitionEndMs, label)
                    assertTrue(p.fadeDurationMs in 2_000L..6_000L, label)
                } else {
                    // A whole-beat window of 1 s or more is still a window (the pass check is 1 s); below that it falls back.
                    assertTrue(p.fadeDurationMs >= 1_000L, label)
                }
            }
        }
    }

    @Test
    fun aBeatOnlyFadeNeverExceedsHalfOfAShortIncomingTrackAndKeepsBarsWhereItCan() {
        for (bpm in listOf(70f, 87f, 100f, 120f, 140f, 174f)) {
            for (incoming in listOf(6_000L, 7_000L, 8_000L, 10_000L)) {
                for (perBar in listOf<Int?>(null, 3, 4, 6)) {
                    val out = house("a", a4min, bpm = bpm)
                    val p = planWithMetre(track("a", a4min), track("b", incoming), out, house("b", incoming, bpm = bpm), perBar)
                    val label = "$bpm BPM, incoming $incoming, perBar $perBar -> ${p.reason} fade ${p.fadeDurationMs}"
                    assertTrue(p.fadeDurationMs <= incoming / 2, label)
                    assertTrue(p.fadeDurationMs >= 1_000L, label)
                    if (p.reason == "automix-planned-beat-only" && perBar != null) {
                        val beat = 60_000.0 / bpm
                        val count = round(p.fadeDurationMs / beat).toInt()
                        println("automix-metric: $label = $count beats")
                    }
                }
            }
        }
        // 70 BPM into 7 s: the floor is 3 500 ms; 5 beats would be 61% of the incoming track, so it stays at 4 beats.
        val slow = plan(track("a", a4min), track("b", 7_000), house("a", a4min, bpm = 70f), house("b", 7_000, bpm = 70f))
        assertEquals("automix-planned-beat-only", slow.reason)
        assertEquals(4.0, slow.fadeDurationMs / (60_000.0 / 70.0), 0.01)
        // 3/4 with a short incoming still counts whole bars where they fit.
        val waltz = planWithMetre(track("a", a4min), track("b", 10_000), house("a", a4min), house("b", 10_000), 3)
        assertEquals("automix-planned-beat-only", waltz.reason)
        assertEquals(0, round(waltz.fadeDurationMs / 500.0).toInt() % 3, "fade ${waltz.fadeDurationMs}")
    }

    @Test
    fun theWindowCarriesTheNextTrackId() {
        val p = plan(track("a", a4min), track("b", a4min), analysis("a", a4min), analysis("b", a4min))
        assertEquals("b", assertNotNull(p.toPlannedMixWindow()).nextTrackId)
        assertEquals("b", assertNotNull(plan(track("a", a4min), track("b", a4min), null, null).toPlannedMixWindow()).nextTrackId)
        assertEquals("", PlannedMixWindow("a", 0L, 1L).nextTrackId)
    }
}
