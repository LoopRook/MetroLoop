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
    fun aRateOfExactlyTenPercentIsStillMatchedAndAboveItIsNot() {
        assertEquals(MatchTier.BEATMATCHED, decision(110f, 100f).tier)
        assertEquals(1.1f, decision(110f, 100f).rate, 0.0005f)
        val far = decision(111.5f, 100f)
        assertEquals(MatchTier.DJ_ASSISTED, far.tier)
        assertEquals(TempoMatcher.REASON_DISTANCE, far.reason)
        assertEquals(1f, far.rate)
    }

    @Test
    fun theIncomingTrackIsNeverSlowedDown() {
        // Outgoing 120, incoming 128: matching would need rate 0.9375. Not done: the pair is DJ assisted at rate 1.
        val d = decision(outBpm = 120f, incBpm = 128f)
        assertEquals(MatchTier.DJ_ASSISTED, d.tier)
        assertEquals(TempoMatcher.REASON_INCOMING_FASTER, d.reason)
        assertEquals(1f, d.rate)
        for (out in 80..180 step 3) {
            for (inc in 80..180 step 3) {
                assertTrue(decision(out.toFloat(), inc.toFloat()).rate >= 1f, "out $out inc $inc")
            }
        }
    }

    @Test
    fun aTinyShortfallCountsAsTheSameTempo() {
        val d = decision(outBpm = 127.8f, incBpm = 128f)
        assertEquals(MatchTier.BEATMATCHED, d.tier)
        assertEquals(1f, d.rate)
    }

    @Test
    fun everyRateIsWithinTheWindow() {
        for (out in 60..200 step 2) {
            for (inc in 60..200 step 2) {
                val d = decision(out.toFloat(), inc.toFloat())
                assertTrue(d.rate in 1f..1.1f, "out $out inc $inc rate ${d.rate}")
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
        // 70 against 140: folded to the same tempo. 70 against 125: x2 = 140, rate 125/140 < 1, so the original 70 (rate 1.79) loses
        // to the x2 candidate, and the x2 candidate is the faster one, which is not matched but is reported.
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
        // No beat at all: phase A already plans a timed fade, which carries no match and is untouched.
        val noBeat = plan(128f, 128f, outConfidence = 0.1f, incConfidence = 0.1f)
        assertNull(noBeat.match)
        assertEquals(plan(128f, 128f, PlannerSettings(), 0.1f, 0.1f), noBeat)
    }

    @Test
    fun aNoMixPlanIsNotAnnotated() {
        val gapless = AutomixPlanner.plan(PlannerTrack("o", 240_000), PlannerTrack("o", 240_000), null, null, 0L, on)
        assertNull(gapless.match)
        val noNext = AutomixPlanner.plan(PlannerTrack("o", 240_000), null, null, null, 0L, on)
        assertNull(noNext.match)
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
        val p = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out, inc, 0L, on)
        assertEquals(0, p.match?.longBlendBars)
    }

    @Test
    fun aLongBlendNeedsTheOutgoingOutroAndTheIncomingIntro() {
        val outMs = 240_000L
        val incMs = 220_000L
        val out = matchAnalysis("o", outMs, bpm = 128f, introEndMs = 16_000, outroStartMs = 232_000, energy = flatEnergy(outMs))
        val inc = matchAnalysis("n", incMs, bpm = 128f, introEndMs = 60_000, outroStartMs = 180_000, energy = flatEnergy(incMs))
        assertEquals(0, AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), out, inc, 0L, on).match?.longBlendBars)
        val shortIntro = inc.copy(introEndMs = 8_000)
        val longOutro = out.copy(outroStartMs = 180_000)
        assertEquals(
            0,
            AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), longOutro, shortIntro, 0L, on).match?.longBlendBars,
        )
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
}
