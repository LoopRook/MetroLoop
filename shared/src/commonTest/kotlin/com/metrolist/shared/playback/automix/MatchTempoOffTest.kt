package com.metrolist.shared.playback.automix

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Match tempo" is off by default and then changes nothing the option adds. The expected plans below are the literal output of
 * the phase A planner for twelve pairs, so any drift in the off path fails here.
 *
 * They were captured from main before phase B existed and REGENERATED ON PURPOSE for the B2 tuning round (the owner approved
 * a deliberate phase A change): a pair whose tempos are within 1% (#0, #4 octave-folded, #11) now blends about 8 bars (15 s,
 * 13 s, 13.75 s) instead of the 4 s that the old table gave the same-tempo case. A long blend starts on an outgoing bar line
 * (#11 opens 1.25 s later than 8 bars back, so it is 7.3 bars) and its cue sits on the incoming beat grid (#0 cue 469, #4 828
 * instead of the 200 ms audible start), because without a lock the beats would otherwise meet off the beat for the whole
 * blend (fix round 2). A pair without edge evidence at the same tempo gets 4 bars (7.5 s, #7). Pairs the new rules leave alone,
 * or give back the old length through the drift budget (#1, #2: 4 s; #10: 5.1 s), and #3, #5, #6, #8, #9, are unchanged to the
 * millisecond.
 */
class MatchTempoOffTest {
    private class Spec(
        val outBpm: Float,
        val outSec: Int,
        val incBpm: Float,
        val incSec: Int,
        val beatConfidence: Float,
        val downbeatConfidence: Float,
        val start: Long,
        val end: Long,
        val cue: Long,
        val fade: Long,
        val style: PlanStyle,
        val reason: String,
        val advancedStart: Long = start,
        val advancedFade: Long = fade,
    )

    private val specs =
        listOf(
            Spec(128f, 240, 128f, 220, 0.9f, 0.8f, 225_000, 240_000, 469, 15_000, PlanStyle.MIX, "smart-duration"),
            Spec(128f, 240, 132f, 200, 0.9f, 0.8f, 236_000, 240_000, 200, 4_000, PlanStyle.MIX, "smart-duration"),
            Spec(128f, 240, 120f, 260, 0.9f, 0.8f, 236_000, 240_000, 200, 4_000, PlanStyle.MIX, "smart-duration"),
            Spec(100f, 200, 110f, 180, 0.9f, 0.8f, 192_000, 200_000, 200, 8_000, PlanStyle.MIX, "smart-duration"),
            Spec(145f, 210, 72.5f, 210, 0.9f, 0.8f, 196_966, 210_000, 828, 13_034, PlanStyle.MIX, "smart-duration"),
            Spec(90f, 300, 140f, 250, 0.9f, 0.8f, 293_333, 300_000, 200, 6_667, PlanStyle.MIX, "smart-duration", 289_333, 10_667),
            Spec(128f, 240, 128f, 220, 0.9f, 0.1f, 232_031, 239_531, 0, 7_500, PlanStyle.MIX, "automix-planned-beat-only"),
            Spec(128f, 240, 128f, 220, 0.4f, 0.8f, 232_500, 240_000, 200, 7_500, PlanStyle.MIX, "smart-duration"),
            Spec(128f, 240, 128f, 220, 0.1f, 0.1f, 232_000, 240_000, 450, 8_000, PlanStyle.TIMED, "automix-planned-low-confidence"),
            Spec(174f, 180, 170f, 190, 0.95f, 0.7f, 175_172, 180_000, 200, 4_828, PlanStyle.MIX, "smart-duration"),
            Spec(70f, 300, 74f, 280, 0.8f, 0.6f, 294_857, 300_000, 200, 5_143, PlanStyle.MIX, "smart-duration", 291_429, 8_571),
            Spec(128f, 100, 128f, 100, 0.9f, 0.8f, 86_250, 100_000, 469, 13_750, PlanStyle.MIX, "smart-duration"),
        )

    private fun plan(
        i: Int,
        settings: PlannerSettings,
    ): AutomixPlan {
        val s = specs[i]
        val outMs = s.outSec * 1_000L
        val incMs = s.incSec * 1_000L
        val out =
            matchAnalysis(
                "o$i",
                outMs,
                bpm = s.outBpm,
                beatConfidence = s.beatConfidence,
                downbeatConfidence = s.downbeatConfidence,
                introEndMs = 16_000,
                outroStartMs = (outMs - 40_000).toInt(),
            )
        val inc =
            matchAnalysis(
                "n$i",
                incMs,
                bpm = s.incBpm,
                beatConfidence = s.beatConfidence,
                downbeatConfidence = s.downbeatConfidence,
                introEndMs = 20_000,
                outroStartMs = (incMs - 40_000).toInt(),
            )
        return AutomixPlanner.plan(PlannerTrack("o$i", outMs), PlannerTrack("n$i", incMs), out, inc, 0L, settings)
    }

    @Test
    fun theOptionIsOffByDefault() {
        assertFalse(PlannerSettings().matchTempo)
        assertNull(AutomixTransitions.plan(song(), 240_000, song("b"), null, null, 0L, false, false).match)
    }

    @Test
    fun withTheOptionOffEveryPlanIsThePhaseAPlanToTheMillisecond() {
        for (i in specs.indices) {
            val s = specs[i]
            val p = plan(i, PlannerSettings())
            assertEquals(s.start, p.transitionStartMs, "start #$i")
            assertEquals(s.end, p.transitionEndMs, "end #$i")
            assertEquals(s.cue, p.incomingCueMs, "cue #$i")
            assertEquals(s.fade, p.fadeDurationMs, "fade #$i")
            assertEquals(s.style, p.style, "style #$i")
            assertEquals(s.reason, p.reason, "reason #$i")
            assertNull(p.match, "no match on #$i")
            assertEquals(1f, p.toMixTiming()?.incomingRate ?: 1f, "rate #$i")
            assertFalse(p.toMixTiming()?.isMatched ?: false, "matched #$i")
        }
    }

    @Test
    fun theAdvancedPlansAreAlsoUnchanged() {
        for (i in specs.indices) {
            val s = specs[i]
            val p = plan(i, PlannerSettings(advanced = true))
            assertEquals(s.advancedStart, p.transitionStartMs, "start #$i")
            assertEquals(s.end, p.transitionEndMs, "end #$i")
            assertEquals(s.advancedFade, p.fadeDurationMs, "fade #$i")
            assertNull(p.match, "no match on #$i")
        }
    }

    @Test
    fun explicitlyOffEqualsTheDefaultSettingsWholesale() {
        for (i in specs.indices) {
            assertEquals(plan(i, PlannerSettings()), plan(i, PlannerSettings(matchTempo = false)), "plan #$i")
        }
    }

    @Test
    fun withTheOptionOnAnUnmatchedPairKeepsItsPhaseAWindowAndCurve() {
        // Everything the option may touch is behind a matched tier: pairs that are not matched differ only by the annotation.
        for (i in specs.indices) {
            val off = plan(i, PlannerSettings())
            val on = plan(i, PlannerSettings(matchTempo = true))
            if (on.match?.isMatched == true) continue
            assertEquals(off, on.copy(match = null), "plan #$i")
            assertEquals(off.toMixTiming()?.startMs, on.toMixTiming()?.startMs, "start #$i")
            assertEquals(1f, on.toMixTiming()?.incomingRate ?: 1f, "rate #$i")
        }
        assertTrue(specs.indices.any { plan(it, PlannerSettings(matchTempo = true)).match?.isMatched != true })
    }

    private fun song(id: String = "a") =
        com.metrolist.shared.model.SongItem(
            id = id,
            title = "t",
            thumbnail = null,
            artists = emptyList(),
            album = null,
            duration = 240L,
        )
}
