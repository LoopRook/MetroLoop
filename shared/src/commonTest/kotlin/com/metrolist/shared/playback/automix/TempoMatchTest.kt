package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phase B2: the tiers, the octave folding, the rate window, the beat-aligned plan and the long blends. */
class TempoMatchTest {
    private val on = PlannerSettings(matchTempo = true)

    private fun pair(
        outBpm: Float,
        incBpm: Float,
        outSec: Int = 240,
        incSec: Int = 220,
        outConfidence: Float = 0.9f,
        incConfidence: Float = 0.9f,
        downbeat: Float = 0.8f,
        longIntro: Boolean = false,
        energyLevel: Int = 600,
    ): Triple<PlannerTrack, TrackAnalysis, Pair<PlannerTrack, TrackAnalysis>> {
        val outMs = outSec * 1_000L
        val incMs = incSec * 1_000L
        val out =
            matchAnalysis(
                "o",
                outMs,
                bpm = outBpm,
                beatConfidence = outConfidence,
                downbeatConfidence = downbeat,
                introEndMs = 16_000,
                outroStartMs = if (longIntro) (outMs - 60_000).toInt() else (outMs - 12_000).toInt(),
                energy = flatEnergy(outMs, energyLevel),
            )
        val inc =
            matchAnalysis(
                "n",
                incMs,
                bpm = incBpm,
                beatConfidence = incConfidence,
                downbeatConfidence = downbeat,
                introEndMs = if (longIntro) 60_000 else 8_000,
                outroStartMs = (incMs - 40_000).toInt(),
                energy = flatEnergy(incMs, energyLevel),
            )
        return Triple(PlannerTrack("o", outMs), out, PlannerTrack("n", incMs) to inc)
    }

    private fun plan(
        outBpm: Float,
        incBpm: Float,
        settings: PlannerSettings = on,
        outConfidence: Float = 0.9f,
        incConfidence: Float = 0.9f,
        longIntro: Boolean = false,
        outSec: Int = 240,
        incSec: Int = 220,
    ): AutomixPlan {
        val (outTrack, out, incPair) = pair(outBpm, incBpm, outSec, incSec, outConfidence, incConfidence, longIntro = longIntro)
        return AutomixPlanner.plan(outTrack, incPair.first, out, incPair.second, 0L, settings)
    }

    private fun decision(
        outBpm: Float,
        incBpm: Float,
        outConfidence: Float = 0.9f,
        incConfidence: Float = 0.9f,
    ): TempoDecision {
        val (_, out, incPair) = pair(outBpm, incBpm, outConfidence = outConfidence, incConfidence = incConfidence)
        return TempoMatcher.decide(out, incPair.second)
    }

    // ---- tiers ---------------------------------------------------------------------------------------------------------------

    @Test
    fun closeTemposAreBeatmatchedWithTheIncomingSpedUp() {
        val d = decision(outBpm = 128f, incBpm = 120f)
        assertEquals(MatchTier.BEATMATCHED, d.tier)
        assertEquals(128f / 120f, d.rate, 0.002f)
        assertEquals(1.0, d.octave)
    }

    @Test
    fun theSameTempoIsBeatmatchedAtRateOne() {
        val d = decision(128f, 128f)
        assertEquals(MatchTier.BEATMATCHED, d.tier)
        assertEquals(1f, d.rate)
    }

    @Test
    fun aRateOfExactlyTenPercentEitherWayIsStillMatchedAndBeyondItIsNot() {
        assertEquals(MatchTier.BEATMATCHED, decision(110f, 100f).tier)
        assertEquals(1.1f, decision(110f, 100f).rate, 0.0005f)
        assertEquals(MatchTier.BEATMATCHED, decision(90f, 100f).tier)
        assertEquals(0.9f, decision(90f, 100f).rate, 0.0005f)
        for ((out, inc) in listOf(111.5f to 100f, 88.5f to 100f)) {
            val far = decision(out, inc)
            assertEquals(MatchTier.DJ_ASSISTED, far.tier, "$out vs $inc")
            assertEquals(TempoMatcher.REASON_DISTANCE, far.reason)
            assertEquals(1f, far.rate)
        }
    }

    @Test
    fun aFasterIncomingTrackIsSlowedDownToTheOutgoingTempo() {
        // Outgoing 120, incoming 128: the incoming track plays at 0.9375.
        val d = decision(outBpm = 120f, incBpm = 128f)
        assertEquals(MatchTier.BEATMATCHED, d.tier)
        assertEquals(TempoMatcher.REASON_MATCHED, d.reason)
        assertEquals(120f / 128f, d.rate, 0.002f)
        assertTrue(d.rate < 1f)
    }

    @Test
    fun theRateDirectionFollowsTheOutgoingTempo() {
        for (out in 80..180 step 3) {
            for (inc in 80..180 step 3) {
                val d = decision(out.toFloat(), inc.toFloat())
                if (d.tier != MatchTier.BEATMATCHED || d.reason == TempoMatcher.REASON_SAME_TEMPO) continue
                val folded = d.incomingBpm
                assertEquals(out / folded, d.rate.toDouble(), 0.002, "out $out inc $inc")
                if (out > folded) assertTrue(d.rate > 1f) else assertTrue(d.rate < 1f)
            }
        }
    }

    @Test
    fun aTinyDifferenceEitherWayCountsAsTheSameTempo() {
        for (out in listOf(127.8f, 128.2f)) {
            val d = decision(outBpm = out, incBpm = 128f)
            assertEquals(MatchTier.BEATMATCHED, d.tier, "out $out")
            assertEquals(TempoMatcher.REASON_SAME_TEMPO, d.reason)
            assertEquals(1f, d.rate)
        }
    }

    @Test
    fun everyRateIsWithinTheWindow() {
        for (out in 60..200 step 2) {
            for (inc in 60..200 step 2) {
                val d = decision(out.toFloat(), inc.toFloat())
                assertTrue(d.rate in 0.9f..1.1f, "out $out inc $inc rate ${d.rate}")
                if (d.tier != MatchTier.BEATMATCHED) assertEquals(1f, d.rate)
            }
        }
    }

    // ---- octave folding ------------------------------------------------------------------------------------------------------

    @Test
    fun anAnalyserThatReportedHalfTheTempoIsFoldedUp() {
        // The same song read 145 (m4a) and 72.5 (Opus): the pair is one tempo.
        val d = decision(outBpm = 145f, incBpm = 72.5f)
        assertEquals(MatchTier.BEATMATCHED, d.tier)
        assertEquals(2.0, d.octave)
        assertEquals(1f, d.rate, 0.001f)
        assertEquals(145.0, d.incomingBpm, 0.5)
    }

    @Test
    fun anAnalyserThatReportedDoubleTheTempoIsFoldedDown() {
        val d = decision(outBpm = 72.5f, incBpm = 145f)
        assertEquals(MatchTier.BEATMATCHED, d.tier)
        assertEquals(0.5, d.octave)
        assertEquals(1f, d.rate, 0.001f)
    }

    @Test
    fun foldingPicksTheCandidateWithTheSmallestRateChange() {
        // 70 against 140: folded to the same tempo. 70 against 125: x2 = 140 (rate 0.89) beats the original 70 (rate 1.79), and
        // 0.89 is still just outside the window, so the pair is only assisted, reported with the octave it was read at.
        val d = decision(outBpm = 125f, incBpm = 70f)
        assertEquals(2.0, d.octave)
        assertEquals(MatchTier.DJ_ASSISTED, d.tier)
    }

    @Test
    fun anOctaveFoldedPairIsPlannedOnBeats() {
        val p = plan(145f, 72.5f)
        assertEquals(MatchTier.BEATMATCHED, p.match?.tier)
        assertEquals(2.0, p.match?.octave)
        assertEquals(1f, p.match?.incomingRate)
    }

    // ---- trust -------------------------------------------------------------------------------------------------------------------

    @Test
    fun anUntrustedGridDropsToDjAssistedAndNeverChangesTheRate() {
        val d = decision(128f, 128f, incConfidence = 0.4f)
        assertEquals(MatchTier.DJ_ASSISTED, d.tier)
        assertEquals(TempoMatcher.REASON_CONFIDENCE, d.reason)
        assertEquals(1f, d.rate)
        val e = decision(128f, 128f, outConfidence = 0.5f)
        assertEquals(MatchTier.DJ_ASSISTED, e.tier)
    }

    @Test
    fun noBeatAtAllIsAPlainCrossfade() {
        val d = decision(128f, 128f, outConfidence = 0.1f, incConfidence = 0.1f)
        assertEquals(MatchTier.PLAIN_CROSSFADE, d.tier)
        assertEquals(TempoMatcher.REASON_NO_BEAT, d.reason)
    }

    @Test
    fun aTempoOutsideThePlausibleRangeIsAPlainCrossfade() {
        assertEquals(MatchTier.PLAIN_CROSSFADE, decision(30f, 30f).tier)
        assertEquals(MatchTier.PLAIN_CROSSFADE, decision(240f, 240f).tier)
    }

    @Test
    fun aTrackWithoutABeatGridIsAPlainCrossfade() {
        val (_, out, incPair) = pair(128f, 128f)
        val d = TempoMatcher.decide(out, incPair.second.copy(beats = null))
        assertEquals(MatchTier.PLAIN_CROSSFADE, d.tier)
    }

    @Test
    fun aVeryShortGridIsDjAssisted() {
        val (_, out, incPair) = pair(128f, 128f)
        val short = incPair.second.copy(beats = BeatGrid(0, 468.75f, List(20) { 0 }))
        assertEquals(TempoMatcher.REASON_SHORT_GRID, TempoMatcher.decide(out, short).reason)
    }

    // ---- the plan ------------------------------------------------------------------------------------------------------------------

    @Test
    fun aMatchedPairIsPlacedOnBeatsWithTheRateOnThePlan() {
        val p = plan(128f, 120f)
        val match = assertNotNull(p.match)
        assertEquals(MatchTier.BEATMATCHED, match.tier)
        assertEquals(128f / 120f, match.incomingRate, 0.002f)
        assertEquals(MatchedMixPlanner.REASON_BEATMATCHED, p.reason)
        val beat = 60_000.0 / 128.0
        // The window opens and closes on beats of the outgoing track, the cue sits on a beat of the incoming one.
        assertTrue(abs(p.transitionStartMs % beat).let { it < 1.0 || beat - it < 1.0 }, "start ${p.transitionStartMs}")
        assertTrue(abs(p.transitionEndMs % beat).let { it < 1.0 || beat - it < 1.0 }, "end ${p.transitionEndMs}")
        val incBeat = 60_000.0 / 120.0
        assertTrue(abs(p.incomingCueMs % incBeat).let { it < 1.0 || incBeat - it < 1.0 }, "cue ${p.incomingCueMs}")
        assertTrue(p.fadeDurationMs >= 4_000L)
        assertEquals(1.0f * 128f / 120f, p.toMixTiming()?.incomingRate)
    }

    @Test
    fun theMatchedPlanStaysInsideThePhaseAWindowRules() {
        for (bpm in listOf(90f, 100f, 128f, 140f, 174f)) {
            val p = plan(bpm, bpm * 0.95f)
            val timing = assertNotNull(p.toMixTiming(), "bpm $bpm")
            assertTrue(timing.endMs <= 240_000L, "end ${timing.endMs}")
            assertTrue(timing.startMs >= 240_000L - 18_000L.coerceAtLeast(p.fadeDurationMs + 4_000L) - 1L, "start ${timing.startMs}")
            assertTrue(p.fadeDurationMs in 1_000L..12_000L, "fade ${p.fadeDurationMs}")
        }
    }

    @Test
    fun aPairThatCannotBeMatchedKeepsItsPhaseAPlan() {
        val tooFar = plan(128f, 100f)
        assertEquals(MatchTier.DJ_ASSISTED, tooFar.match?.tier)
        assertEquals(plan(128f, 100f, PlannerSettings()), tooFar.copy(match = null))
        // No beat at all: phase A already plans a timed fade, which stays as it is.
        // The log says so (a PLAIN_CROSSFADE match note), and the plan itself is untouched.
        val noBeat = plan(128f, 128f, outConfidence = 0.1f, incConfidence = 0.1f)
        assertEquals(MatchTier.PLAIN_CROSSFADE, noBeat.match?.tier)
        assertEquals(TempoMatcher.REASON_PHASE_A_PLAN, noBeat.match?.reason)
        assertEquals(plan(128f, 128f, PlannerSettings(), 0.1f, 0.1f), noBeat.copy(match = null))
    }

    @Test
    fun aNoMixPlanIsNotAnnotated() {
        val gapless = AutomixPlanner.plan(PlannerTrack("o", 240_000), PlannerTrack("o", 240_000), null, null, 0L, on)
        assertNull(gapless.match)
        val noNext = AutomixPlanner.plan(PlannerTrack("o", 240_000), null, null, null, 0L, on)
        assertNull(noNext.match)
    }

    @Test
    fun aSlowerOutgoingTrackIsPlannedOnBeatsWithTheIncomingSlowedDown() {
        val p = plan(outBpm = 120f, incBpm = 128f)
        val match = assertNotNull(p.match)
        assertEquals(MatchTier.BEATMATCHED, match.tier)
        assertEquals(120f / 128f, match.incomingRate, 0.002f)
        assertEquals(MatchedMixPlanner.REASON_BEATMATCHED, p.reason)
        assertEquals(match.incomingRate, p.toMixTiming()?.incomingRate)
        val beat = 60_000.0 / 120.0
        assertTrue(abs(p.transitionEndMs % beat).let { it < 1.0 || beat - it < 1.0 }, "end ${p.transitionEndMs}")
        val incBeat = 60_000.0 / 128.0
        assertTrue(abs(p.incomingCueMs % incBeat).let { it < 1.0 || incBeat - it < 1.0 }, "cue ${p.incomingCueMs}")
    }

    @Test
    fun aMatchedPlanStillStartsOnlyInsideItsWindow() {
        val p = plan(128f, 120f)
        val timing = assertNotNull(p.toMixTiming())
        assertFalse(timing.shouldStartAt(timing.startMs - 1))
        assertTrue(timing.shouldStartAt(timing.startMs))
        assertFalse(timing.shouldStartAt(timing.endMs))
        assertTrue(timing.isMatched)
    }

    // ---- long blends -------------------------------------------------------------------------------------------------------------

    @Test
    fun aMatchedPairWithLongSteadySectionsGetsALongerBlend() {
        val p = plan(128f, 128f, longIntro = true)
        val match = assertNotNull(p.match)
        assertTrue(match.longBlendBars == 8 || match.longBlendBars == 16, "bars ${match.longBlendBars}")
        assertEquals(MatchedMixPlanner.REASON_BEATMATCHED_LONG, p.reason)
        val beat = 60_000.0 / 128.0
        assertEquals(match.longBlendBars * 4 * beat, p.fadeDurationMs.toDouble(), beat)
        assertTrue(p.fadeDurationMs <= 32_000L)
    }

    @Test
    fun withoutLongSectionsTheBlendKeepsItsPhaseALength() {
        val p = plan(128f, 128f, longIntro = false)
        assertEquals(0, p.match?.longBlendBars)
        assertTrue(p.fadeDurationMs <= 12_000L, "fade ${p.fadeDurationMs}")
    }

    @Test
    fun anUnmatchedPairNeverGetsALongBlend() {
        // Long, steady intro and outro, but the tempos are 28% apart: not matched, so the phase A length.
        val p = plan(128f, 100f, longIntro = true)
        assertEquals(MatchTier.DJ_ASSISTED, p.match?.tier)
        assertTrue(p.fadeDurationMs <= 12_000L, "fade ${p.fadeDurationMs}")
        assertEquals(plan(128f, 100f, PlannerSettings(), longIntro = true), p.copy(match = null))
    }

    @Test
    fun aLongBlendNeedsASteadyStretch() {
        val outMs = 240_000L
        val incMs = 220_000L

        fun lumpy(ms: Long) = EnergyCurve(500, 0.3f, List((ms / 500).toInt() + 1) { if (it % 2 == 0) 100 else 900 })
        val out = matchAnalysis("o", outMs, bpm = 128f, introEndMs = 16_000, outroStartMs = 180_000, energy = lumpy(outMs))
        val inc = matchAnalysis("n", incMs, bpm = 128f, introEndMs = 60_000, outroStartMs = 180_000, energy = flatEnergy(incMs))
        // B3: the steady incoming intro alone is a calm side, so the lumpy outro only costs the 16-bar blend.
        val p = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out, inc, 0L, on)
        assertEquals(8, p.match?.longBlendBars)
        // With both stretches lumpy there is no calm side at all.
        val bothLumpy = inc.copy(energyCurve = lumpy(incMs))
        assertEquals(
            0,
            AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out, bothLumpy, 0L, on).match?.longBlendBars,
        )
    }

    @Test
    fun aLongBlendNeedsACalmEdgeOnOneSideAndTwoForTheLongest() {
        val outMs = 240_000L
        val incMs = 220_000L
        val out = matchAnalysis("o", outMs, bpm = 128f, introEndMs = 16_000, outroStartMs = 232_000, energy = flatEnergy(outMs))
        val inc = matchAnalysis("n", incMs, bpm = 128f, introEndMs = 60_000, outroStartMs = 180_000, energy = flatEnergy(incMs))

        fun bars(
            o: TrackAnalysis,
            i: TrackAnalysis,
        ) = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), o, i, 0L, on).match?.longBlendBars
        // A short outro but a long intro: one calm side, 8 bars (B2 asked for both and no pair of the owner's songs had both).
        assertEquals(8, bars(out, inc))
        // A long outro but a short intro: the same from the other side.
        assertEquals(8, bars(out.copy(outroStartMs = 180_000), inc.copy(introEndMs = 8_000)))
        // Neither side: the ordinary blend.
        assertEquals(0, bars(out, inc.copy(introEndMs = 8_000)))
        // Both: the longest.
        assertEquals(16, bars(out.copy(outroStartMs = 150_000), inc.copy(introEndMs = 100_000)))
    }

    @Test
    fun clashingKeysKeepTheShortBlend() {
        val outMs = 240_000L
        val incMs = 220_000L
        val out =
            matchAnalysis(
                "o",
                outMs,
                bpm = 128f,
                introEndMs = 16_000,
                outroStartMs = 180_000,
                energy = flatEnergy(outMs),
                key = MusicalKey(0, true),
                keyConfidence = 0.9f,
            )
        val inc =
            matchAnalysis(
                "n",
                incMs,
                bpm = 128f,
                introEndMs = 60_000,
                outroStartMs = 180_000,
                energy = flatEnergy(incMs),
                key = MusicalKey(6, true),
                keyConfidence = 0.9f,
            )
        assertEquals(0, AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out, inc, 0L, on).match?.longBlendBars)
    }

    // ---- planner guard: incomplete analyses -------------------------------------------------------------------------------

    @Test
    fun anIncompleteAnalysisIsIgnoredByThePlannerItself() {
        val outMs = 240_000L
        val incMs = 220_000L
        val out = matchAnalysis("o", outMs, bpm = 128f)
        val inc = matchAnalysis("n", incMs, bpm = 128f)
        val none = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), null, null, 0L)
        val partial = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out.copy(complete = false), inc, 0L)
        assertEquals(none, partial)
        val partialNext = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out, inc.copy(complete = false), 0L, on)
        assertEquals(AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out, null, 0L, on), partialNext)
        assertNull(partialNext.match)
    }
    // ---- the log's reason in words -----------------------------------------------------------------------------------------

    @Test
    fun everyUnmatchedTierSaysWhyInWordsWithNumbers() {
        val gap = decision(128f, 100f)
        assertTrue(gap.detail.startsWith("tempo gap 28"), gap.detail)
        assertTrue(
            gap.detail.contains("> 10%") && gap.detail.contains("outgoing 128.0") && gap.detail.contains("incoming 100.0"),
            gap.detail,
        )
        val weakIncoming = decision(128f, 128f, incConfidence = 0.38f)
        assertEquals("beat confidence 0.38 < 0.55 (incoming)", weakIncoming.detail)
        val weakOutgoing = decision(128f, 128f, outConfidence = 0.4f)
        assertEquals("beat confidence 0.4 < 0.55 (outgoing)", weakOutgoing.detail)
        assertTrue(decision(128f, 128f, outConfidence = 0.1f, incConfidence = 0.1f).detail.startsWith("no beat in either song"))
        assertEquals("tempo 30.0 BPM outside 40-220 (outgoing)", decision(30f, 128f).detail)
        val (_, out, incPair) = pair(128f, 128f)
        assertEquals("no beat grid (incoming)", TempoMatcher.decide(out, incPair.second.copy(beats = null)).detail)
        val short = incPair.second.copy(beats = BeatGrid(0, 468.75f, List(20) { 0 }))
        assertEquals("beat grid has 20 beats < 32 (incoming)", TempoMatcher.decide(out, short).detail)
    }

    @Test
    fun theDetailReachesThePlanLineOnlyWithTheOptionOn() {
        val off = AutomixTransitions.describe(plan(128f, 100f, PlannerSettings()), currentAnalysed = true, nextAnalysed = true)
        assertFalse(off.contains("match="), off)
        val line = AutomixTransitions.describe(plan(128f, 100f), currentAnalysed = true, nextAnalysed = true)
        assertTrue(line.contains("match=DJ_ASSISTED") && line.contains("why=tempo-distance (tempo gap 28"), line)
        val lowConfidence =
            AutomixTransitions.describe(
                plan(128f, 128f, incConfidence = 0.38f),
                currentAnalysed = true,
                nextAnalysed = true,
            )
        assertTrue(lowConfidence.contains("(beat confidence 0.38 < 0.55 (incoming))"), lowConfidence)
        val timed = AutomixTransitions.describe(plan(128f, 128f, outConfidence = 0.1f, incConfidence = 0.1f), true, true)
        assertTrue(timed.contains("match=PLAIN_CROSSFADE") && timed.contains("planner chose TIMED"), timed)
        assertTrue(timed.contains("tempo check: no beat in either song"), timed)
        val matched = AutomixTransitions.describe(plan(128f, 120f), currentAnalysed = true, nextAnalysed = true)
        assertTrue(matched.contains("match=BEATMATCHED") && matched.contains("why=tempo-matched (rate 1.06"), matched)
    }

    // ---- how far into the incoming track the cue may go -----------------------------------------------------------------

    /** An 8.4 minute track like the one in the owner's first log: a main drop 72 s in and an intro drop at 116 s. */
    private fun longTrackWithADeepDrop(
        audibleStartMs: Int = 0,
        confidence: Float = 0.46f,
        downbeat: Float = 0.01f,
    ): TrackAnalysis {
        val ms = 507_000L
        return matchAnalysis(
            "n",
            ms,
            bpm = 66.6f,
            beatConfidence = confidence,
            downbeatConfidence = downbeat,
            audibleStartMs = audibleStartMs,
            introEndMs = 116_000,
            mixIn =
                listOf(
                    MixCandidate(116_000, 0.6f, MixCandidateType.INTRO_DROP),
                    MixCandidate(72_000, 0.5f, MixCandidateType.MAIN_DROP),
                    MixCandidate(audibleStartMs, 0.36f, MixCandidateType.PICKUP),
                ),
        )
    }

    @Test
    fun theCueNeverGoesMoreThanFortyFiveSecondsPastTheAudibleStart() {
        val outMs = 210_000L
        val out = matchAnalysis("o", outMs, bpm = 97f, introEndMs = 16_000, outroStartMs = 170_000)
        for (downbeat in listOf(0.01f, 0.8f)) {
            for (audible in listOf(0, 5_000)) {
                val inc = longTrackWithADeepDrop(audibleStartMs = audible, downbeat = downbeat)
                for (settings in listOf(PlannerSettings(), on)) {
                    val p = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", 507_000L), out, inc, 0L, settings)
                    assertTrue(
                        p.incomingCueMs <= audible + 45_000L,
                        "cue ${p.incomingCueMs} downbeat $downbeat audible $audible ${p.reason}",
                    )
                }
            }
        }
    }

    @Test
    fun aDropWithinFortyFiveSecondsIsStillMixedInto() {
        val outMs = 210_000L
        val out = matchAnalysis("o", outMs, bpm = 128f, introEndMs = 16_000, outroStartMs = 170_000)
        val incMs = 300_000L
        val inc =
            matchAnalysis(
                "n",
                incMs,
                bpm = 128f,
                introEndMs = 32_000,
                mixIn = listOf(MixCandidate(32_000, 0.8f, MixCandidateType.MAIN_DROP), MixCandidate(200, 0.36f, MixCandidateType.PICKUP)),
            )
        val p = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out, inc, 0L)
        // The drop is at 32 s and the blend is 8 bars (B2; 4 s before), so the track starts about 15 s ahead of it.
        assertTrue(p.incomingCueMs in 12_000L..32_500L, "cue ${p.incomingCueMs}")
    }

    @Test
    fun theTwentyFivePercentLimitStillAppliesToShortTracks() {
        assertEquals(25_000L, AutomixPlanner.incomingSkipLimit(100_000))
        assertEquals(45_000L, AutomixPlanner.incomingSkipLimit(507_000))
        assertEquals(50_000L, AutomixPlanner.incomingSkipLimit(507_000, longTrackWithADeepDrop(audibleStartMs = 5_000)))
        // The timed fade planner (no analysis) obeys the absolute cap too.
        val timed = AutomixPlanner.plan(PlannerTrack("o", 200_000), PlannerTrack("n", 507_000), null, null, 0L)
        assertTrue(timed.incomingCueMs <= 45_000L)
    }
    // ---- Fix round 1 (review of c59716bd6) -----------------------------------------------------------------------------------

    @Test
    fun aMisreadTempoOutsideTheRangeStillFoldsBackIntoIt() {
        // 145 read as 290 (double) and 72 read as 36 (half): the range gate is applied after folding.
        val doubled = decision(outBpm = 145f, incBpm = 290f)
        assertEquals(MatchTier.BEATMATCHED, doubled.tier)
        assertEquals(0.5, doubled.octave)
        assertEquals(1f, doubled.rate, 0.002f)
        val halved = decision(outBpm = 72f, incBpm = 36f)
        assertEquals(MatchTier.BEATMATCHED, halved.tier)
        assertEquals(2.0, halved.octave)
        // A tempo that no octave brings into the range is still refused, and so is an outgoing tempo outside it.
        assertEquals(MatchTier.DJ_ASSISTED, decision(outBpm = 145f, incBpm = 36f).tier)
        assertEquals(MatchTier.PLAIN_CROSSFADE, decision(outBpm = 290f, incBpm = 145f).tier)
    }

    @Test
    fun aFoldedTempoOutsideTheRangeIsPlain() {
        // 15 BPM folds to 30 at best: no octave of it is a usable tempo.
        assertEquals(MatchTier.PLAIN_CROSSFADE, decision(outBpm = 120f, incBpm = 15f).tier)
        assertEquals(MatchTier.PLAIN_CROSSFADE, decision(outBpm = 30f, incBpm = 30f).tier)
    }

    @Test
    fun anAlignmentFailureKeepsTheRealIncomingTempoInTheLog() {
        val (outTrack, out, incPair) = pair(145f, 145f)
        // A grid that stops 50 s before the end of the track cannot carry the planned window.
        val shortGrid = out.copy(beats = BeatGrid(0, 413.79f, List(450) { 0 }))
        val p = AutomixPlanner.plan(outTrack, incPair.first, shortGrid, incPair.second, 0L, on)
        val match = assertNotNull(p.match)
        assertEquals(MatchTier.DJ_ASSISTED, match.tier)
        assertEquals("alignment", match.reason)
        assertTrue(match.incomingBpm > 100.0, "incomingBpm ${match.incomingBpm}")
        assertTrue(match.detail.startsWith("beats do not line up"), match.detail)
        assertFalse(AutomixTransitions.describe(p, true, true).contains("->0.0"))
    }

    @Test
    fun aLongBlendThatDoesNotFitFallsBackToTheNormalLengthAndKeepsTheMatch() {
        // The mix-out point moves from the content end in small steps; whatever the end, a pair that is matched at the normal
        // length must stay matched (never become DJ_ASSISTED "alignment" because a long blend tripped the lead rule).
        val outMs = 240_000L
        val incMs = 220_000L
        val inc = matchAnalysis("n", incMs, bpm = 128f, introEndMs = 60_000, outroStartMs = 180_000, energy = flatEnergy(incMs))
        for (cliff in 3_000..5_000 step 100) {
            val out =
                matchAnalysis(
                    "o",
                    outMs,
                    bpm = 128f,
                    introEndMs = 16_000,
                    outroStartMs = 180_000,
                    energy = flatEnergy(outMs),
                    mixOut = listOf(MixCandidate((outMs - cliff).toInt(), 0.9f, MixCandidateType.ENERGY_CLIFF)),
                )
            val p = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out, inc, 0L, on)
            assertEquals(MatchTier.BEATMATCHED, p.match?.tier, "cliff $cliff: ${p.match?.reason} ${p.match?.detail}")
            assertEquals(1f, p.match?.incomingRate)
        }
    }
}
