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

    /** Energy that is [body] until [tailMs] before the content end and [tail] after it (a ring-out when [tail] is low). */
    private fun tailEnergy(
        tailMs: Int,
        tail: Int,
        body: Int = 600,
    ): EnergyCurve =
        EnergyCurve(
            stepMs = 500,
            scale = 0.3f,
            levels = List((outMs / 500).toInt() + 1) { if (it * 500L >= outMs - tailMs) tail else body },
        )

    /** [trusted] gives the pair a trusted downbeat (confidence 0.8); else 0.05, so only the beats are trusted. */
    private fun out(
        bpm: Float,
        tailMs: Int = 0,
        outroStartMs: Int? = null,
        energy: Boolean = false,
        trusted: Boolean = false,
        tailLevel: Int? = 100,
    ) = withTail(
        matchAnalysis(
            "o",
            outMs,
            bpm = bpm,
            downbeatConfidence = if (trusted) 0.8f else 0.05f,
            outroStartMs = outroStartMs,
            energy =
                when {
                    energy -> flatEnergy(outMs)
                    tailMs > 0 && tailLevel != null -> tailEnergy(tailMs, tailLevel)
                    else -> null
                },
        ),
        tailMs,
    )

    private fun inc(
        bpm: Float,
        introEndMs: Int? = null,
        energy: Boolean = false,
        trusted: Boolean = false,
    ) = matchAnalysis(
        "n",
        incMs,
        bpm = bpm,
        downbeatConfidence = if (trusted) 0.8f else 0.05f,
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
    fun aLoudTailIsNeverStretchedOver() {
        // The grid ends 5 s early but the music goes on at full level: the tracker may simply have stopped. Two beats, as before.
        val loud = plan(out(100f, tailMs = 5_000, tailLevel = 600), inc(100f))
        assertEquals("automix-fallback-invalid-window", loud.reason)
        assertTrue(Regex("tailEnergy=1(\\.0)?[ )]").containsMatchIn(loud.note), loud.note)
        // No energy curve at all is no proof either.
        val unknown = plan(out(100f, tailMs = 5_000, tailLevel = null), inc(100f))
        assertEquals("automix-fallback-invalid-window", unknown.reason)
        assertTrue("tailEnergy=n/a" in unknown.note, unknown.note)
        // A tail of up to two beats needs no proof.
        assertEquals("automix-planned-beat-only", plan(out(100f), inc(100f)).reason)
    }

    @Test
    fun aQuietTailIsHeldToSixteenBeatsToo() {
        // 200 BPM: 16 beats are 4.8 s, so a 6 s ring-out is refused and a 4 s one is taken.
        assertEquals("automix-fallback-invalid-window", plan(out(200f, tailMs = 6_000), inc(200f)).reason)
        assertEquals("automix-planned-beat-only", plan(out(200f, tailMs = 4_000), inc(200f)).reason)
    }

    @Test
    fun theSnapLimitIsTwoBeatsOrAQuietTailOfEightSecondsAtMostSixteenBeats() {
        assertEquals(8_000.0, AutomixPlanner.endSnapLimitMs(500.0))
        assertEquals(1_000.0, AutomixPlanner.endSnapLimitMs(500.0, ringOut = false))
        assertEquals(4_800.0, AutomixPlanner.endSnapLimitMs(300.0))
        assertEquals(8_000.0, AutomixPlanner.endSnapLimitMs(3_000.0))
        assertEquals(10_000.0, AutomixPlanner.endSnapLimitMs(5_000.0))
    }

    @Test
    fun theTailEnergyRatioIsTheTailAgainstTheSixteenSecondsBefore() {
        val o = out(100f, tailMs = 5_000, tailLevel = 150)
        val lastBeat = o.beatTimesMs().last()
        // 150 against 600, with the beat grid ending up to a beat before the level drops: between 0.25 and 0.4.
        assertEquals(0.32, AutomixPlanner.tailEnergyRatio(o, lastBeat, o.contentEndMs.toLong())!!, 0.1)
        assertTrue(AutomixPlanner.tailIsRingOut(o, lastBeat, o.contentEndMs.toLong()))
        assertEquals(null, AutomixPlanner.tailEnergyRatio(out(100f), lastBeat, o.contentEndMs.toLong()))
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

    // ---- long blends need one calm side, and bars need a trusted downbeat ----------------------------------------------------------------

    @Test
    fun aCalmIntroAloneGivesEightBarsWhenTheDownbeatIsTrusted() {
        val p = plan(out(120f, trusted = true), inc(120f, introEndMs = 60_000, energy = true, trusted = true), on)
        assertEquals(8, p.match?.longBlendBars, "${p.reason} ${p.match}")
        assertEquals(32, p.match?.blendBeats)
        assertEquals("automix-beatmatched-long", p.reason)
        assertEquals(16_000.0, p.fadeDurationMs.toDouble(), 600.0)
    }

    @Test
    fun aCalmOutroAloneGivesEightBarsWhenTheDownbeatIsTrusted() {
        val p = plan(out(120f, outroStartMs = 150_000, energy = true, trusted = true), inc(120f, trusted = true), on)
        assertEquals(8, p.match?.longBlendBars, "${p.reason} ${p.match}")
    }

    @Test
    fun twoCalmSidesGiveSixteenBarsWhenTheDownbeatIsTrusted() {
        val p =
            plan(
                out(120f, outroStartMs = 150_000, energy = true, trusted = true),
                inc(120f, introEndMs = 80_000, energy = true, trusted = true),
                on,
            )
        assertEquals(16, p.match?.longBlendBars, "${p.reason} ${p.match}")
        assertEquals(32_000.0, p.fadeDurationMs.toDouble(), 600.0)
    }

    @Test
    fun withoutATrustedDownbeatALongBlendIsThirtyTwoBeatsNotBars() {
        // The same calm intro, but only the beats are trusted: no bars to count, no phrase to open on. 32 beats, bars = 0.
        val p = plan(out(120f), inc(120f, introEndMs = 60_000, energy = true), on)
        assertEquals("automix-beatmatched-long", p.reason)
        assertEquals(0, p.match?.longBlendBars)
        assertEquals(32, p.match?.blendBeats)
        assertEquals(16_000.0, p.fadeDurationMs.toDouble(), 600.0)
        assertTrue(" beats=32 " in AutomixTransitions.describe(p, currentAnalysed = true, nextAnalysed = true))
        // Two calm sides do not make it longer: 16 bars would need the bars.
        val both = plan(out(120f, outroStartMs = 150_000, energy = true), inc(120f, introEndMs = 80_000, energy = true), on)
        assertEquals(32, both.match?.blendBeats)
    }

    @Test
    fun noCalmSideKeepsTheOrdinaryBlend() {
        val p = plan(out(120f), inc(120f), on)
        assertEquals(0, p.match?.longBlendBars)
        assertTrue(p.fadeDurationMs < 12_100L, "fade ${p.fadeDurationMs}")
        assertTrue(p.reason != "automix-beatmatched-long")
    }

    @Test
    fun aCalmEdgeThatIsNotSteadyDoesNotCount() {
        // An intro that covers the blend but whose energy swings (not steady, as on the real tracks of the B2 log).
        val swinging = EnergyCurve(stepMs = 500, scale = 0.3f, levels = List((incMs / 500).toInt() + 1) { if (it % 4 < 2) 100 else 900 })
        val i = inc(120f, introEndMs = 60_000, trusted = true).copy(energyCurve = swinging)
        val p = plan(out(120f, trusted = true), i, on)
        assertEquals(0, p.match?.longBlendBars)
        assertTrue(p.reason != "automix-beatmatched-long")
    }
}
