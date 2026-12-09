package com.metrolist.shared.playback.automix

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * B3: what the first listening test of Match tempo found on real songs, built by hand. Seven of twenty changes fell back to a
 * timed fade because the beat grid of the outgoing song ends before its content does (a ring-out with no beat), the matched
 * blends were too short to hear (8 beats at 97 BPM is 4.9 s), and none got a long blend because both songs had to have a calm
 * edge. The numbers (tail 1.2-5.7 s, 4.9 s blends, 97 BPM) are the ones of that log.
 */
class RealTrackShapesTest {
    private val outMs = 240_000L
    private val incMs = 220_000L
    private val on = PlannerSettings(matchTempo = true)

    /** [a] with its beat grid stopping [tailMs] before the content end (the grid of a song whose ending has no beat). */
    private fun withTail(
        a: TrackAnalysis,
        tailMs: Int,
    ): TrackAnalysis {
        val grid = a.beats!!
        val keep = ((a.contentEndMs - tailMs - grid.firstMs) / grid.intervalMs).toInt()
        return a.copy(beats = BeatGrid(grid.firstMs, grid.intervalMs, List(keep) { 0 }))
    }

    private fun out(
        bpm: Float,
        tailMs: Int = 0,
        outroStartMs: Int? = null,
        energy: Boolean = false,
    ) = withTail(
        matchAnalysis(
            "o",
            outMs,
            bpm = bpm,
            downbeatConfidence = 0.05f,
            outroStartMs = outroStartMs,
            energy = if (energy) flatEnergy(outMs) else null,
        ),
        tailMs,
    )

    private fun inc(
        bpm: Float,
        introEndMs: Int? = null,
        energy: Boolean = false,
    ) = matchAnalysis(
        "n",
        incMs,
        bpm = bpm,
        downbeatConfidence = 0.05f,
        introEndMs = introEndMs,
        energy = if (energy) flatEnergy(incMs) else null,
    )

    private fun plan(
        o: TrackAnalysis,
        i: TrackAnalysis,
        settings: PlannerSettings = PlannerSettings(),
    ) = AutomixPlanner.plan(PlannerTrack("o", outMs), PlannerTrack("n", incMs), o, i, 0L, settings)

    // ---- the beat grid ends before the content (7 of 20 changes fell back) ------------------------------------------------------

    @Test
    fun aGridThatEndsFiveSecondsBeforeTheContentStillGetsABeatWindow() {
        val o = out(100f, tailMs = 5_000)
        val p = plan(o, inc(100f))
        assertEquals("automix-planned-beat-only", p.reason)
        assertEquals(PlanStyle.MIX, p.style)
        // The window ends on the last beat, which is well before the content end.
        assertEquals(o.beatTimesMs().last().toLong(), p.transitionEndMs)
        assertTrue(p.transitionEndMs < o.contentEndMs - 4_000, "end ${p.transitionEndMs}")
        assertEquals("", p.note)
    }

    @Test
    fun theSameHoldsWithMatchTempoOn() {
        val o = out(120f, tailMs = 3_700)
        val p = plan(o, inc(124f), on)
        assertEquals(PlanStyle.MIX, p.style)
        assertTrue(p.match?.isMatched == true, "match ${p.match}")
        assertTrue(p.transitionEndMs <= o.beatTimesMs().last(), "end ${p.transitionEndMs}")
    }

    @Test
    fun aGridThatEndsNineSecondsBeforeTheContentStillFallsBackAndSaysWhy() {
        val p = plan(out(100f, tailMs = 9_000), inc(100f))
        assertEquals("automix-fallback-invalid-window", p.reason)
        assertTrue(p.note.startsWith("no window: "), p.note)
        assertTrue("snapLimitMs=8000" in p.note, p.note)
        assertTrue(Regex("tailMs=(8|9)\\d{3}").containsMatchIn(p.note), p.note)
        val line = AutomixTransitions.describe(p, currentAnalysed = true, nextAnalysed = true)
        assertTrue(" note=(no window: " in line, line)
    }

    @Test
    fun aGridThatEndsOnTheContentNeedsNoNote() {
        val p = plan(out(100f), inc(100f))
        assertEquals("", p.note)
        assertTrue(" note=" !in AutomixTransitions.describe(p, currentAnalysed = true, nextAnalysed = true))
    }

    @Test
    fun theSnapLimitIsTwoBeatsOrEightSecondsWhicheverIsMore() {
        assertEquals(8_000.0, AutomixPlanner.endSnapLimitMs(500.0))
        assertEquals(8_000.0, AutomixPlanner.endSnapLimitMs(3_000.0))
        assertEquals(10_000.0, AutomixPlanner.endSnapLimitMs(5_000.0))
    }

    // ---- matched blends long enough to hear --------------------------------------------------------------------------------------

    @Test
    fun aSlowMatchedPairGetsSixteenBeatsNotEight() {
        // The B2 log: 97 BPM pairs blended for 4.8 s (8 beats). 16 beats at 97 BPM are 9.9 s.
        val p = plan(out(97f), inc(99f), on)
        assertTrue(p.match?.isMatched == true, "match ${p.match}")
        assertTrue(p.fadeDurationMs in 9_000L..12_000L, "fade ${p.fadeDurationMs}")
    }

    @Test
    fun aFastMatchedPairKeepsItsLengthAndAVerySlowOneIsHeldToTwelveSeconds() {
        val fast = plan(out(128f), inc(126f), on)
        assertTrue(fast.fadeDurationMs in 7_000L..8_500L, "fast ${fast.fadeDurationMs}")
        val slow = plan(out(70f), inc(72f), on)
        assertTrue(slow.fadeDurationMs <= 12_100L, "slow ${slow.fadeDurationMs}")
        assertTrue(slow.fadeDurationMs >= 9_000L, "slow ${slow.fadeDurationMs}")
    }

    @Test
    fun theLongerMatchedBlendIsOnlyForMatchedPairs() {
        // With Match tempo off the plan is phase A's: 8 beats at 97 BPM, as before.
        val off = plan(out(97f), inc(99f))
        assertTrue(off.fadeDurationMs < 9_000L, "off ${off.fadeDurationMs}")
    }

    // ---- long blends need one calm side, not two ----------------------------------------------------------------------------------

    @Test
    fun aCalmIntroAloneGivesEightBars() {
        val p = plan(out(120f), inc(120f, introEndMs = 60_000, energy = true), on)
        assertEquals(8, p.match?.longBlendBars, "${p.reason} ${p.match}")
        assertEquals("automix-beatmatched-long", p.reason)
        assertEquals(16_000.0, p.fadeDurationMs.toDouble(), 600.0)
    }

    @Test
    fun aCalmOutroAloneGivesEightBars() {
        val p = plan(out(120f, outroStartMs = 150_000, energy = true), inc(120f), on)
        assertEquals(8, p.match?.longBlendBars, "${p.reason} ${p.match}")
    }

    @Test
    fun twoCalmSidesGiveSixteenBars() {
        val p = plan(out(120f, outroStartMs = 150_000, energy = true), inc(120f, introEndMs = 80_000, energy = true), on)
        assertEquals(16, p.match?.longBlendBars, "${p.reason} ${p.match}")
        assertEquals(32_000.0, p.fadeDurationMs.toDouble(), 600.0)
    }

    @Test
    fun noCalmSideKeepsTheOrdinaryBlend() {
        val p = plan(out(120f), inc(120f), on)
        assertEquals(0, p.match?.longBlendBars)
        assertTrue(p.fadeDurationMs < 12_100L, "fade ${p.fadeDurationMs}")
    }

    @Test
    fun aCalmEdgeThatIsNotSteadyDoesNotCount() {
        // An intro that covers the blend but whose energy swings (not steady, as on the real tracks of the B2 log).
        val swinging = EnergyCurve(stepMs = 500, scale = 0.3f, levels = List((incMs / 500).toInt() + 1) { if (it % 4 < 2) 100 else 900 })
        val i = inc(120f, introEndMs = 60_000).copy(energyCurve = swinging)
        val p = plan(out(120f), i, on)
        assertEquals(0, p.match?.longBlendBars)
    }
}
