package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * B2 tuning: Camelot key compatibility, blend lengths from the song edges, long blends for same-tempo pairs with Match tempo
 * off, and the meet-in-the-middle split. These replace Obsidian's semitone key rule and its fixed 16/8 beat overlap on purpose.
 */
class BlendPlanningTest {
    private val outMs = 240_000L
    private val incMs = 220_000L
    private val beat128 = 60_000.0 / 128.0
    private val bar128 = 4 * beat128

    private fun key(
        pitch: Int,
        minor: Boolean = false,
    ) = MusicalKey(pitch, minor)

    private fun analysisPair(
        outBpm: Float = 128f,
        incBpm: Float = 128f,
        outroMs: Int = 40_000,
        introMs: Int = 40_000,
        outKey: MusicalKey? = null,
        incKey: MusicalKey? = null,
        keyConfidence: Float = 0.9f,
        beatConfidence: Float = 0.9f,
        downbeat: Float = 0.8f,
        steady: Boolean = false,
    ): Pair<TrackAnalysis, TrackAnalysis> {
        val out =
            matchAnalysis(
                "o",
                outMs,
                bpm = outBpm,
                beatConfidence = beatConfidence,
                downbeatConfidence = downbeat,
                introEndMs = 16_000,
                outroStartMs = (outMs - outroMs).toInt(),
                key = outKey,
                keyConfidence = keyConfidence,
                energy = if (steady) flatEnergy(outMs) else null,
            )
        val inc =
            matchAnalysis(
                "n",
                incMs,
                bpm = incBpm,
                beatConfidence = beatConfidence,
                downbeatConfidence = downbeat,
                introEndMs = introMs + 200,
                outroStartMs = (incMs - 40_000).toInt(),
                key = incKey,
                keyConfidence = keyConfidence,
                energy = if (steady) flatEnergy(incMs) else null,
            )
        return out to inc
    }

    private fun plan(
        pair: Pair<TrackAnalysis, TrackAnalysis>,
        settings: PlannerSettings = PlannerSettings(),
    ) = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), pair.first, pair.second, 0L, settings)

    // ---- Camelot ------------------------------------------------------------------------------------------------------------------

    @Test
    fun camelotCodesFollowTheWheel() {
        assertEquals("8B", KeyCompat.camelot(key(0)))
        assertEquals("8A", KeyCompat.camelot(key(9, true)))
        assertEquals("9B", KeyCompat.camelot(key(7)))
        assertEquals("9A", KeyCompat.camelot(key(4, true)))
        assertEquals("7B", KeyCompat.camelot(key(5)))
        assertEquals("7A", KeyCompat.camelot(key(2, true)))
        assertEquals("2B", KeyCompat.camelot(key(6)))
        assertEquals("3B", KeyCompat.camelot(key(1)))
        assertEquals("1B", KeyCompat.camelot(key(11)))
        assertEquals("2A", KeyCompat.camelot(key(3, true)))
        assertEquals("5A", KeyCompat.camelot(key(0, true)))
    }

    @Test
    fun theSameKeyANeighbourOnTheWheelAndTheRelativeKeyAreCompatible() {
        val cMajor = key(0)
        assertTrue(KeyCompat.compatible(cMajor, key(0)))
        assertTrue(KeyCompat.compatible(cMajor, key(7))) // G major, 9B
        assertTrue(KeyCompat.compatible(cMajor, key(5))) // F major, 7B
        assertTrue(KeyCompat.compatible(cMajor, key(9, true))) // A minor, 8A: the relative minor
        assertTrue(KeyCompat.compatible(key(9, true), key(4, true))) // 8A and 9A
        assertTrue(KeyCompat.compatible(key(11), key(6))) // 1B and 2B
        // The wheel wraps: 12B (E major) and 1B (B major).
        assertTrue(KeyCompat.compatible(key(4), key(11)))
    }

    @Test
    fun otherKeysClash() {
        val cMajor = key(0)
        assertTrue(!KeyCompat.compatible(cMajor, key(1))) // C# major
        assertTrue(!KeyCompat.compatible(cMajor, key(6))) // F# major, the tritone
        assertTrue(!KeyCompat.compatible(cMajor, key(2))) // D major, 10B
        assertTrue(!KeyCompat.compatible(cMajor, key(7, true))) // G minor, 6A: not a neighbour in the other mode
        assertTrue(!KeyCompat.compatible(key(9, true), key(7))) // A minor and G major (9B vs 8A)
    }

    @Test
    fun theSemitoneRuleOfTheFirstBuildGotBothCasesBackwards() {
        // C and C# are a semitone apart: the old rule (distance <= 4) called that "close". They clash.
        assertTrue(!KeyCompat.compatible(key(0), key(1)))
        // C and G are a fifth (7 semitones): the old rule called that "far". They are neighbours on the wheel.
        assertTrue(KeyCompat.compatible(key(0), key(7)))
    }

    @Test
    fun aKeyIsOnlyAWeakHint() {
        val clash = analysisPair(outKey = key(0), incKey = key(1))
        assertEquals(KeyVerdict.CLASH, KeyCompat.verdict(clash.first, clash.second))
        val fine = analysisPair(outKey = key(0), incKey = key(7))
        assertEquals(KeyVerdict.COMPATIBLE, KeyCompat.verdict(fine.first, fine.second))
        // Untrusted or missing keys are UNKNOWN and never block.
        val weak = analysisPair(outKey = key(0), incKey = key(1), keyConfidence = 0.2f)
        assertEquals(KeyVerdict.UNKNOWN, KeyCompat.verdict(weak.first, weak.second))
        val missing = analysisPair(outKey = key(0), incKey = null)
        assertEquals(KeyVerdict.UNKNOWN, KeyCompat.verdict(missing.first, missing.second))
    }

    // ---- the length in bars -------------------------------------------------------------------------------------------------------

    private val bar = 2_000.0 // 120 BPM

    @Test
    fun theBlendIsTheShorterEdgeSnappedDownToWholeBars() {
        // 20 bars of outro, 11.5 bars of intro: the intro decides, 11 bars snaps down to 8.
        assertEquals(8, BlendLength.bars(40_000.0, 23_000.0, bar, longAllowed = true, steady = false))
        // 5.5 bars -> 4, 3.2 bars -> 2.
        assertEquals(4, BlendLength.bars(40_000.0, 11_000.0, bar, longAllowed = true, steady = false))
        assertEquals(2, BlendLength.bars(40_000.0, 6_400.0, bar, longAllowed = true, steady = false))
        assertEquals(2, BlendLength.bars(3_000.0, 40_000.0, bar, longAllowed = true, steady = false))
    }

    @Test
    fun aPairThatMayNotBlendLongIsHeldToFourBars() {
        assertEquals(4, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = false, steady = true))
        assertEquals(2, BlendLength.bars(80_000.0, 5_000.0, bar, longAllowed = false, steady = false))
    }

    @Test
    fun theDefaultCapIsEightBarsAndSixteenNeedsBothEdgesLongAndSteady() {
        assertEquals(8, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = true, steady = false))
        assertEquals(16, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = true, steady = true))
        // One edge shorter than 16 bars: still 8.
        assertEquals(8, BlendLength.bars(80_000.0, 31_000.0, bar, longAllowed = true, steady = true))
    }

    @Test
    fun withNoEdgeInTheAnalysisTheBlendIsTheOrdinaryFourBars() {
        assertEquals(4, BlendLength.bars(null, null, bar, longAllowed = true, steady = true))
        assertEquals(4, BlendLength.bars(null, null, bar, longAllowed = false, steady = false))
        // One known edge is not evidence enough for a long blend, but it still shortens the ordinary one.
        assertEquals(4, BlendLength.bars(null, 60_000.0, bar, longAllowed = true, steady = false))
        assertEquals(2, BlendLength.bars(null, 6_000.0, bar, longAllowed = true, steady = false))
    }

    @Test
    fun aBlendWithoutARateChangeMayNotLetTheBeatsDriftApart() {
        // 8 bars of 2 s is 16 s: at a 0.2% gap that is 32 ms of drift (fine), at 0.5% 80 ms (over the 60 ms budget).
        assertEquals(8, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = true, steady = false, driftGap = 0.002))
        assertEquals(4, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = true, steady = false, driftGap = 0.005))
        // Fix round 2: the 4-bar floor no longer bypasses the budget. 1% over 4 bars of 2 s is 80 ms: down to 2 bars.
        assertEquals(2, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = true, steady = false, driftGap = 0.01))
    }

    @Test
    fun aMidGapPairIsBlendedInTwoBarsSoTheDriftBudgetHolds() {
        // 3%: 4 bars of 2 s would drift 240 ms; 2 bars drift 120 ms (and the planner's 4 s floor is the old length).
        assertEquals(2, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = false, steady = false, driftGap = 0.03))
        assertEquals(2, BlendLength.bars(null, null, bar, longAllowed = false, steady = false, driftGap = 0.067))
        // A gap wider than the old "close" threshold (7%) keeps the ordinary 4 bars.
        assertEquals(4, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = false, steady = false, driftGap = 0.10))
        assertEquals(4, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = false, steady = false, driftGap = 0.28))
        // No gap, no drift: 4 bars.
        assertEquals(4, BlendLength.bars(80_000.0, 80_000.0, bar, longAllowed = false, steady = false, driftGap = 0.0))
    }

    @Test
    fun aBlendOverFourBarsTakesAtMostAQuarterOfTheShorterSong() {
        // A 90 s song: a quarter is 22.5 s, so 8 bars of 3 s (24 s) becomes 4.
        assertEquals(4, BlendLength.bars(80_000.0, 80_000.0, 3_000.0, longAllowed = true, steady = false, maxMs = 22_500.0))
        assertEquals(8, BlendLength.bars(80_000.0, 80_000.0, 2_000.0, longAllowed = true, steady = false, maxMs = 22_500.0))
    }

    @Test
    fun aBlendIsNeverLongerThanThirtyTwoSeconds() {
        // 60 BPM: a bar is 4 s, so 16 bars would be 64 s and 8 bars is exactly 32 s.
        assertEquals(8, BlendLength.bars(400_000.0, 400_000.0, 4_000.0, longAllowed = true, steady = true))
        // 50 BPM: a bar is 4.8 s, 8 bars is 38 s, over the limit: 4 bars.
        assertEquals(4, BlendLength.bars(400_000.0, 400_000.0, 4_800.0, longAllowed = true, steady = true))
    }

    // ---- scenarios through the planner, Match tempo off -----------------------------------------------------------------------------

    @Test
    fun aSameTempoPairBlendsEightBarsEvenWithMatchTempoOff() {
        val p = plan(analysisPair())
        assertNull(p.match, "Match tempo is off")
        assertEquals(PlanStyle.MIX, p.style)
        // 8 bars of 128 BPM is 15 s: well past the old 4 s that the same-tempo case used to get.
        assertEquals(8 * bar128, p.fadeDurationMs.toDouble(), 1.5 * bar128, "fade ${p.fadeDurationMs}")
        assertTrue(p.fadeDurationMs > 12_000L, "fade ${p.fadeDurationMs}")
    }

    @Test
    fun aGapOfAFewPercentIsHeldToTheDriftBudgetAtThreePercent() {
        // Fix round 2: 3.1% (132), 3.1% (124) and 6.7% (120) blend about 4 s (the planner's floor, the length the old rule gave),
        // so the drift is no worse than before: 4 s x 3.1% = 125 ms, not the 235 ms of a 7.5 s blend.
        for (inc in listOf(132f, 124f, 120f)) {
            val p = plan(analysisPair(incBpm = inc))
            assertTrue(p.fadeDurationMs in 3_500L..4_700L, "inc $inc fade ${p.fadeDurationMs}")
            // The 6.7% pair sits on the same 4 s floor the old rule gave it (250 ms of drift, as before); the 3% pairs are 125 ms.
            val gap = kotlin.math.abs(1.0 - inc / 128.0)
            if (gap < 0.05) assertTrue(p.fadeDurationMs * gap <= 135.0, "inc $inc drift ${p.fadeDurationMs * gap} ms")
        }
    }

    @Test
    fun aGapWiderThanSevenPercentKeepsTheOrdinaryFourBars() {
        val p = plan(analysisPair(incBpm = 100f))
        assertEquals(4 * bar128, p.fadeDurationMs.toDouble(), bar128 / 2, "fade ${p.fadeDurationMs}")
    }

    @Test
    fun theLongBlendFollowsTheShorterEdge() {
        // An intro of about 5 bars (9.4 s) limits the blend to 4 bars; 40 s edges allow 8.
        val short = plan(analysisPair(introMs = 9_400))
        val long = plan(analysisPair(introMs = 40_000))
        assertTrue(short.fadeDurationMs < long.fadeDurationMs, "short ${short.fadeDurationMs} long ${long.fadeDurationMs}")
        assertEquals(4 * bar128, short.fadeDurationMs.toDouble(), bar128 / 2)
    }

    @Test
    fun sixteenBarsOnlyWhenBothEdgesAreLongAndSteady() {
        val flat = plan(analysisPair(outroMs = 80_000, introMs = 80_000, steady = true))
        val notSteady = plan(analysisPair(outroMs = 80_000, introMs = 80_000, steady = false))
        assertEquals(16 * bar128, flat.fadeDurationMs.toDouble(), 1.5 * bar128, "flat ${flat.fadeDurationMs}")
        assertEquals(8 * bar128, notSteady.fadeDurationMs.toDouble(), 1.5 * bar128, "not steady ${notSteady.fadeDurationMs}")
    }

    @Test
    fun clashingKeysKeepTheBlendShortAndCompatibleOnesMayGoLong() {
        val clash = plan(analysisPair(outKey = key(0), incKey = key(1)))
        val fifth = plan(analysisPair(outKey = key(0), incKey = key(7)))
        val relative = plan(analysisPair(outKey = key(0), incKey = key(9, true)))
        assertEquals(4 * bar128, clash.fadeDurationMs.toDouble(), bar128 / 2, "clash ${clash.fadeDurationMs}")
        assertEquals(8 * bar128, fifth.fadeDurationMs.toDouble(), 1.5 * bar128, "fifth ${fifth.fadeDurationMs}")
        assertEquals(8 * bar128, relative.fadeDurationMs.toDouble(), 1.5 * bar128, "relative ${relative.fadeDurationMs}")
    }

    @Test
    fun anUnknownKeyNeverBlocksALongBlend() {
        val p = plan(analysisPair(outKey = key(0), incKey = key(1), keyConfidence = 0.1f))
        assertEquals(8 * bar128, p.fadeDurationMs.toDouble(), 1.5 * bar128)
    }

    @Test
    fun aTinyTempoGapIsHeldByTheDriftBudgetAndALargerOneIsNotLong() {
        // 128 vs 128.2 BPM: 0.16% gap, 8 bars drift 24 ms: long.
        val tiny = plan(analysisPair(incBpm = 128.2f))
        assertEquals(8 * bar128, tiny.fadeDurationMs.toDouble(), 1.5 * bar128, "tiny ${tiny.fadeDurationMs}")
        // 128 vs 128.8: 0.6% gap: 8 bars would drift 90 ms, so 4 bars.
        val half = plan(analysisPair(incBpm = 128.8f))
        assertEquals(4 * bar128, half.fadeDurationMs.toDouble(), bar128 / 2, "half ${half.fadeDurationMs}")
        // 128 vs 132: 3%: not the same tempo at all, and the drift budget holds it to the 4 s floor.
        val gap = plan(analysisPair(incBpm = 132f))
        assertTrue(gap.fadeDurationMs <= 4_700L, "gap ${gap.fadeDurationMs}")
    }

    @Test
    fun anOctaveApartPairCountsAsTheSameTempo() {
        val p = plan(analysisPair(outBpm = 128f, incBpm = 64f))
        assertTrue(p.fadeDurationMs > 12_000L, "fade ${p.fadeDurationMs}")
    }

    @Test
    fun aBeatOnlyMixNeverBlendsLongBecauseItsBarsAreNotTrusted() {
        val p = plan(analysisPair(downbeat = 0.1f))
        assertEquals("automix-planned-beat-only", p.reason)
        assertTrue(p.fadeDurationMs <= 4 * 16 * beat128 / 4 + beat128, "fade ${p.fadeDurationMs}")
    }

    @Test
    fun anUntrustedBeatGridNeverBlendsLong() {
        val p = plan(analysisPair(beatConfidence = 0.4f))
        assertTrue(p.fadeDurationMs <= 12_000L, "fade ${p.fadeDurationMs}")
    }

    // ---- the phase of a long blend with Match tempo off (fix round 2) ---------------------------------------------------------------

    private fun offsetOf(
        pair: Pair<TrackAnalysis, TrackAnalysis>,
        p: AutomixPlan,
    ) = AutomixPlanner.phaseOffsetMs(pair.first, p.transitionStartMs, pair.second, p.incomingCueMs)

    @Test
    fun aLongBlendPutsItsCueOnTheIncomingGridSoTheBeatsMeet() {
        // The fixture's cue is the audible start, 200 ms: 0.43 of a 469 ms beat off the grid. The first fix-round-2 plan snaps it.
        val pair = analysisPair()
        val p = plan(pair)
        assertTrue(p.fadeDurationMs > 12_000L, "still a long blend: ${p.fadeDurationMs}")
        val offset = offsetOf(pair, p)!!
        assertTrue(kotlin.math.abs(offset) <= 20.0, "predicted beat offset $offset ms")
        val beats =
            pair.second
                .beatTimesMs()
                .map { it.toLong() }
                .toSet()
        assertTrue(p.incomingCueMs in beats, "cue ${p.incomingCueMs} is on an incoming beat")
    }

    @Test
    fun aLongBlendFollowsAnIncomingGridThatDoesNotStartAtZero() {
        val (out, inc) = analysisPair()
        val shifted = inc.copy(beats = inc.beats!!.copy(firstMs = 137))
        val p = plan(out to shifted)
        assertTrue(p.fadeDurationMs > 12_000L)
        assertTrue(p.incomingCueMs in shifted.beatTimesMs().map { it.toLong() }.toSet(), "cue ${p.incomingCueMs}")
        assertTrue(kotlin.math.abs(offsetOf(out to shifted, p)!!) <= 20.0)
    }

    @Test
    fun aLongBlendStartPulledOffTheGridByAPhraseBoundaryIsPutBackOnABarLine() {
        // A phrase boundary 200 ms off the outgoing beat grid pulls the planned start off the grid. Without a lock the two grids
        // would meet 200 ms apart for the whole blend, so the start moves to the next bar line (a little shorter than 8 bars).
        val (out, inc) = analysisPair()
        val offGrid = out.copy(phraseBoundariesMs = listOf(225_200))
        val p = plan(offGrid to inc)
        assertTrue(p.fadeDurationMs in (7 * bar128).toLong()..(8 * bar128).toLong() + 1, "fade ${p.fadeDurationMs}")
        assertTrue(kotlin.math.abs(offsetOf(offGrid to inc, p)!!) <= 20.0, "offset ${offsetOf(offGrid to inc, p)}")
        assertTrue(p.transitionStartMs in offGrid.downbeatTimesMs().map { it.toLong() }.toSet(), "start ${p.transitionStartMs}")
    }

    @Test
    fun aLongBlendWhoseCueCannotBePutOnTheGridKeepsTheShortBlend() {
        // The incoming music is audible only from 60 s, past the 25% mix-in limit (55 s): no beat of its grid is usable as a cue,
        // so the cue stays off the grid and a 15 s blend would hold the offset. The plan is the ordinary 4-bar blend.
        val (out, inc) = analysisPair(introMs = 100_000)
        val late = inc.copy(audibleStartMs = 60_000)
        val p = plan(out to late)
        assertEquals(4 * bar128, p.fadeDurationMs.toDouble(), bar128 / 2, "fade ${p.fadeDurationMs}")
    }

    @Test
    fun theOffsetIsMeasuredAgainstTheNearestBeatOfEachGrid() {
        val (out, inc) = analysisPair()
        assertEquals(0.0, AutomixPlanner.phaseOffsetMs(out, 225_000, inc, 0)!!, 1.0)
        assertEquals(200.0, AutomixPlanner.phaseOffsetMs(out, 225_000, inc, 200)!!, 1.0)
        assertEquals(-200.0, AutomixPlanner.phaseOffsetMs(out, 225_200, inc, 0)!!, 1.0)
        assertNull(AutomixPlanner.phaseOffsetMs(out.copy(beats = null), 225_000, inc, 0))
    }

    // ---- the metre (fix round 2) ----------------------------------------------------------------------------------------------------

    @Test
    fun theBarOfALongBlendIsTheTracksOwnMetre() {
        val (out, inc) = analysisPair(outBpm = 120f, incBpm = 120f)
        val four =
            AutomixPlanner.planWith(
                PlannerTrack("o", outMs),
                PlannerTrack("n", incMs),
                out,
                inc,
                0L,
                PlannerSettings(),
                PlannerQueueState(),
            ) {
                null
            }
        val three =
            AutomixPlanner.planWith(
                PlannerTrack("o", outMs),
                PlannerTrack("n", incMs),
                out,
                inc,
                0L,
                PlannerSettings(),
                PlannerQueueState(),
            ) {
                3
            }
        // 8 bars of 4 beats at 120 BPM are 16 s, 8 bars of 3 beats are 12 s.
        assertEquals(16_000.0, four.fadeDurationMs.toDouble(), 2_000.0, "4/4 ${four.fadeDurationMs}")
        assertEquals(12_000.0, three.fadeDurationMs.toDouble(), 1_500.0, "3/4 ${three.fadeDurationMs}")
    }

    // ---- with Match tempo on --------------------------------------------------------------------------------------------------------

    private val on = PlannerSettings(matchTempo = true)

    @Test
    fun aMatchedPairWithClashingKeysDoesNotTakeTheLongBlend() {
        val out =
            analysisPair(outBpm = 128f, incBpm = 124f, outroMs = 80_000, introMs = 80_000, steady = true, outKey = key(0), incKey = key(1))
        val p = plan(out, on)
        assertTrue(p.match?.isMatched == true)
        assertEquals(0, p.match?.longBlendBars)
    }

    @Test
    fun aMatchedPairWithCompatibleKeysTakesTheLongBlend() {
        val pair =
            analysisPair(outBpm = 128f, incBpm = 124f, outroMs = 80_000, introMs = 80_000, steady = true, outKey = key(0), incKey = key(7))
        val p = plan(pair, on)
        assertTrue(p.match?.isMatched == true)
        assertTrue((p.match?.longBlendBars ?: 0) >= 8, "bars ${p.match?.longBlendBars}")
    }

    // ---- meet in the middle ---------------------------------------------------------------------------------------------------------

    @Test
    fun theTempoChangeIsSplitSoEachTrackMovesAboutHalf() {
        for ((outBpm, incBpm) in listOf(128f to 120f, 120f to 128f, 128f to 118f, 100f to 109f, 140f to 128f)) {
            val (out, inc) = analysisPair(outBpm = outBpm, incBpm = incBpm)
            val d = TempoMatcher.decide(out, inc)
            assertEquals(MatchTier.BEATMATCHED, d.tier, "$outBpm -> $incBpm")
            val whole = outBpm.toDouble() / incBpm
            assertEquals(whole, d.rate.toDouble(), 0.002)
            val incomingMove = d.rate * d.outgoingRate
            assertEquals(kotlin.math.ln(d.rate.toDouble()) / 2, -kotlin.math.ln(d.outgoingRate.toDouble()), 1e-4, "$outBpm -> $incBpm")
            assertEquals(kotlin.math.ln(d.rate.toDouble()) / 2, kotlin.math.ln(incomingMove.toDouble()), 1e-4, "$outBpm -> $incBpm")
            assertTrue(d.outgoingRate in 0.9f..1.1f && incomingMove in 0.9f..1.1f)
            // Each moves no more than about 5% when the whole gap is the maximum 10%.
            assertTrue(abs(d.outgoingRate - 1f) <= 0.051f && abs(incomingMove - 1f) <= 0.051f, "$outBpm -> $incBpm")
            // They meet: outgoing tempo x outgoing speed equals incoming tempo x incoming speed.
            assertEquals(outBpm * d.outgoingRate.toDouble(), incBpm * incomingMove.toDouble(), 0.05)
        }
    }

    @Test
    fun aPairAtTheTenPercentLimitMovesFivePercentEachWay() {
        val (out, inc) = analysisPair(outBpm = 110f, incBpm = 100f)
        val d = TempoMatcher.decide(out, inc)
        assertEquals(1.10f, d.rate, 0.0015f)
        assertEquals(0.9535f, d.outgoingRate, 0.002f)
        assertEquals(1.0488f, d.rate * d.outgoingRate, 0.002f)
    }

    @Test
    fun theSplitIsOnThePlanAndInTheLog() {
        val pair = analysisPair(outBpm = 128f, incBpm = 120f)
        val p = plan(pair, on)
        val match = p.match!!
        assertTrue(match.outgoingRate < 1f && match.incomingRate > 1f)
        assertEquals(1f, plan(analysisPair(outBpm = 128f, incBpm = 128f), on).match?.outgoingRate)
        val line = AutomixTransitions.describe(p, currentAnalysed = true, nextAnalysed = true)
        assertTrue(line.contains("meet at"), line)
    }

    @Test
    fun anUnmatchedPairLeavesBothTracksAlone() {
        val (out, inc) = analysisPair(outBpm = 128f, incBpm = 90f)
        val d = TempoMatcher.decide(out, inc)
        assertEquals(1f, d.outgoingRate)
        assertEquals(1f, d.rate)
    }
}
