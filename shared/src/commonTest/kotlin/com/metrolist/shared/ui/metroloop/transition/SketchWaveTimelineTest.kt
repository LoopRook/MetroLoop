/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metroloop.transition

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SketchWaveTimelineTest {
    @Test
    fun modesSwitchAtTheStageBoundaries() {
        assertEquals(0, frameAt(0, dir = 1).mode)
        assertEquals(0, frameAt(SKETCH_SWEEP_END_MS - 1, dir = 1).mode)
        assertEquals(1, frameAt(SKETCH_SWEEP_END_MS, dir = 1).mode)
        assertEquals(1, frameAt(SKETCH_RETRACT_END_MS - 1, dir = 1).mode)
        assertEquals(2, frameAt(SKETCH_RETRACT_END_MS, dir = 1).mode)
        assertEquals(2, frameAt(SKETCH_REVEAL_END_MS - 1, dir = 1).mode)
        assertEquals(3, frameAt(SKETCH_REVEAL_END_MS, dir = 1).mode)
        assertEquals(3, frameAt(SKETCH_WAVE_DURATION_MS - 1, dir = 1).mode)
    }

    @Test
    fun incomingArtAppearsAtTheRevealBoundary() {
        assertFalse(frameAt(0, dir = 1).showIncoming)
        assertFalse(frameAt(SKETCH_RETRACT_END_MS - 1, dir = 1).showIncoming)
        assertTrue(frameAt(SKETCH_RETRACT_END_MS, dir = 1).showIncoming)
        assertTrue(frameAt(SKETCH_REVEAL_END_MS, dir = 1).showIncoming)
        assertTrue(frameAt(SKETCH_WAVE_DURATION_MS, dir = 1).showIncoming)
    }

    @Test
    fun artZoomFollowsTheRecordedRamp() {
        assertEquals(1f, frameAt(0, dir = 1).artZoom, 1e-5f)
        assertEquals(1.032f, frameAt(SKETCH_SWEEP_END_MS, dir = 1).artZoom, 1e-4f)
        assertEquals(1.032f, frameAt(SKETCH_RETRACT_END_MS - 1, dir = 1).artZoom, 1e-4f)
        // The incoming-art swap resets the reveal ramp to 1.03.
        assertEquals(1.03f, frameAt(SKETCH_RETRACT_END_MS, dir = 1).artZoom, 1e-4f)
        assertEquals(1.01f, frameAt(SKETCH_REVEAL_HOLD_START_MS, dir = 1).artZoom, 1e-4f)
        assertEquals(1.01f, frameAt(SKETCH_REVEAL_END_MS, dir = 1).artZoom, 1e-4f)
        assertEquals(1f, frameAt(SKETCH_SETTLE_END_MS, dir = 1).artZoom, 1e-5f)
        assertEquals(1f, frameAt(SKETCH_WAVE_DURATION_MS, dir = 1).artZoom, 1e-5f)
    }

    @Test
    fun artZoomIsContinuousAwayFromTheArtSwap() {
        assertContinuousAt(SKETCH_SWEEP_END_MS)
        assertContinuousAt(SKETCH_REVEAL_END_MS)
        assertContinuousAt(SKETCH_SETTLE_END_MS)
    }

    @Test
    fun glowTurnsOffForTheSettleAndStaysOffAtTheEnd() {
        assertEquals(0.26f, frameAt(0, dir = 1).glow, 1e-6f)
        assertEquals(0.22f, frameAt(SKETCH_SWEEP_END_MS, dir = 1).glow, 1e-6f)
        assertEquals(0.28f, frameAt(SKETCH_RETRACT_END_MS, dir = 1).glow, 1e-6f)
        assertEquals(0.28f, frameAt(SKETCH_REVEAL_END_MS - 1, dir = 1).glow, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_REVEAL_END_MS, dir = 1).glow, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_SETTLE_END_MS, dir = 1).glow, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_WAVE_DURATION_MS, dir = 1).glow, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_WAVE_DURATION_MS + 1000, dir = 1).glow, 1e-6f)
    }

    @Test
    fun bandOnlyChangesForTheSettle() {
        assertEquals(0.22f, frameAt(0, dir = 1).band, 1e-6f)
        assertEquals(0.22f, frameAt(SKETCH_REVEAL_END_MS - 1, dir = 1).band, 1e-6f)
        assertEquals(0.2f, frameAt(SKETCH_REVEAL_END_MS, dir = 1).band, 1e-6f)
        assertEquals(0.2f, frameAt(SKETCH_WAVE_DURATION_MS, dir = 1).band, 1e-6f)
    }

    @Test
    fun mixToWallMsHitsAllTablePoints() {
        assertEquals(0, mixToWallMs(0f))
        assertEquals(680, mixToWallMs(0.24f))
        assertEquals(1220, mixToWallMs(0.48f))
        assertEquals(1980, mixToWallMs(0.72f))
        assertEquals(2160, mixToWallMs(0.77f))
        assertEquals(2900, mixToWallMs(1f))
    }

    @Test
    fun mixToWallMsIsMonotonicIncludingTheHold() {
        var previous = mixToWallMs(0f)
        for (step in 1..1000) {
            val current = mixToWallMs(step / 1000f)
            assertTrue(current >= previous, "mix=${step / 1000f} moved backwards: $previous -> $current")
            previous = current
        }

        // The 0.72-0.77 segment still advances 1980 -> 2160; it is a visual hold,
        // not a frozen clock.
        var holdPrevious = mixToWallMs(0.72f)
        for (step in 1..5) {
            val mix = 0.72f + step * 0.01f
            val current = mixToWallMs(mix)
            assertTrue(current > holdPrevious, "hold segment did not advance at mix=$mix")
            holdPrevious = current
        }
        assertEquals(2160, holdPrevious)
    }

    @Test
    fun mixToWallMsMapsNaNToZero() {
        assertEquals(0, mixToWallMs(Float.NaN))
    }

    @Test
    fun manualSkipProfileMatchesTheRecoveredDriver() {
        val steps = ManualSkipProfile
        assertEquals(4, steps.size)

        val sweep = steps[0] as ManualSkipStep.Tween
        assertEquals(0, sweep.fromWallMs)
        assertEquals(SKETCH_SWEEP_END_MS, sweep.toWallMs)
        assertEquals(280, sweep.durationMs)

        val retract = steps[1] as ManualSkipStep.Tween
        assertEquals(SKETCH_SWEEP_END_MS, retract.fromWallMs)
        assertEquals(SKETCH_RETRACT_END_MS, retract.toWallMs)
        assertEquals(240, retract.durationMs)

        val wait = steps[2] as ManualSkipStep.WaitForArt
        assertEquals(800, wait.maxDurationMs)

        val remainder = steps[3] as ManualSkipStep.Tween
        assertEquals(SKETCH_RETRACT_END_MS, remainder.fromWallMs)
        assertEquals(SKETCH_WAVE_DURATION_MS, remainder.toWallMs)
        assertEquals(1210, remainder.durationMs)

        assertEquals(1730, steps.filterIsInstance<ManualSkipStep.Tween>().sumOf { it.durationMs })
    }

    @Test
    fun retargetFastForwardsFromTheSweep() {
        val start = retarget(0)
        assertFalse(start.restart)
        assertEquals(SKETCH_SWEEP_END_MS, start.targetWallMs)
        assertEquals(320, start.durationMs)
        assertEquals(160, retarget(340).durationMs)
        assertEquals(110, retarget(SKETCH_SWEEP_END_MS - 1).durationMs)
    }

    @Test
    fun retargetFastForwardsFromTheRetract() {
        val start = retarget(SKETCH_SWEEP_END_MS)
        assertFalse(start.restart)
        assertEquals(SKETCH_RETRACT_END_MS, start.targetWallMs)
        assertEquals(280, start.durationMs)
        assertEquals(140, retarget(950).durationMs)
        assertEquals(110, retarget(SKETCH_RETRACT_END_MS - 1).durationMs)
    }

    @Test
    fun retargetRestartsOnceTheIncomingArtIsVisible() {
        listOf(SKETCH_RETRACT_END_MS, 1500, SKETCH_WAVE_DURATION_MS, 4000).forEach { elapsed ->
            val plan = retarget(elapsed)
            assertTrue(plan.restart, "retarget($elapsed) should restart")
            assertEquals(0, plan.targetWallMs)
        }
    }

    @Test
    fun thereIsNoSidewaysPopOnTheFirstFrame() {
        assertEquals(0f, frameAt(0, dir = 1).xShiftFrac, 1e-6f)
        assertEquals(0f, frameAt(0, dir = -1).xShiftFrac, 1e-6f)
    }

    @Test
    fun sideShiftFollowsTheRecordedPerStageShape() {
        assertEquals(-SKETCH_X_SHIFT_FRACTION, frameAt(SKETCH_SWEEP_END_MS, 1).xShiftFrac, 1e-4f)
        assertEquals(SKETCH_X_SHIFT_FRACTION, frameAt(SKETCH_SWEEP_END_MS, -1).xShiftFrac, 1e-4f)
        assertEquals(SKETCH_REVEAL_X_SHIFT_FRACTION, frameAt(SKETCH_RETRACT_END_MS, 1).xShiftFrac, 1e-6f)
        assertEquals(-SKETCH_REVEAL_X_SHIFT_FRACTION, frameAt(SKETCH_RETRACT_END_MS, -1).xShiftFrac, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_REVEAL_HOLD_START_MS, 1).xShiftFrac, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_REVEAL_END_MS, 1).xShiftFrac, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_WAVE_DURATION_MS, 1).xShiftFrac, 1e-6f)
    }

    @Test
    fun stageProgressIsEasedAndRestartsPerStage() {
        assertEquals(0f, frameAt(0, dir = 1).progress, 1e-6f)
        assertTrue(frameAt(SKETCH_SWEEP_END_MS - 1, dir = 1).progress > 0.99f)
        assertEquals(0f, frameAt(SKETCH_SWEEP_END_MS, dir = 1).progress, 1e-6f)
        assertTrue(frameAt(SKETCH_RETRACT_END_MS - 1, dir = 1).progress > 0.99f)
        assertEquals(0f, frameAt(SKETCH_RETRACT_END_MS, dir = 1).progress, 1e-6f)
        assertEquals(1f, frameAt(SKETCH_REVEAL_HOLD_START_MS, dir = 1).progress, 1e-6f)
        assertEquals(1f, frameAt(SKETCH_REVEAL_END_MS - 1, dir = 1).progress, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_REVEAL_END_MS, dir = 1).progress, 1e-6f)
        assertEquals(1f, frameAt(SKETCH_SETTLE_END_MS, dir = 1).progress, 1e-6f)
        assertEquals(1f, frameAt(SKETCH_WAVE_DURATION_MS - 1, dir = 1).progress, 1e-6f)

        var previous = 0f
        for (step in 0..67) {
            val current = frameAt(step * 10, dir = 1).progress
            assertTrue(current >= previous, "sweep progress moved backwards at ${step * 10} ms")
            previous = current
        }
    }

    @Test
    fun directionIsNegatedOnlyInTheSweep() {
        assertEquals(-1f, frameAt(0, dir = 1).dir, 0f)
        assertEquals(-1f, frameAt(SKETCH_SWEEP_END_MS - 1, dir = 1).dir, 0f)
        assertEquals(1f, frameAt(SKETCH_SWEEP_END_MS, dir = 1).dir, 0f)
        assertEquals(1f, frameAt(SKETCH_RETRACT_END_MS, dir = 1).dir, 0f)
        assertEquals(1f, frameAt(SKETCH_REVEAL_END_MS, dir = 1).dir, 0f)
        assertEquals(1f, frameAt(0, dir = -1).dir, 0f)
    }

    @Test
    fun glowBoostAddsToTheStageGlowButNotTheSettle() {
        val boosted = frameAt(0, dir = 1, glowBoost = 0.1f)
        assertEquals(0.36f, boosted.glow, 1e-6f)
        assertEquals(0.1f, boosted.glowBoost, 1e-6f)
        val settle = frameAt(SKETCH_REVEAL_END_MS, dir = 1, glowBoost = 0.1f)
        assertEquals(0.1f, settle.glowBoost, 1e-6f)
        assertEquals(0f, settle.glow, 1e-6f)
    }

    @Test
    fun theFrameAtTheEndIsSettled() {
        val settled = frameAt(SKETCH_WAVE_DURATION_MS, dir = 1)
        assertEquals(3, settled.mode)
        assertEquals(1f, settled.artZoom, 1e-5f)
        assertEquals(0f, settled.glow, 1e-6f)
        assertEquals(0.2f, settled.band, 1e-6f)
        assertTrue(settled.showIncoming)
        assertEquals(0f, settled.xShiftFrac, 1e-6f)
        assertEquals(1f, settled.progress, 1e-6f)
        assertEquals(0f, settled.dir, 1e-6f)
        assertEquals(0f, settled.glowBoost, 1e-6f)
        assertEquals(settled, frameAt(SKETCH_WAVE_DURATION_MS + 5000, dir = 1))
        assertEquals(settledFrame(), settled)
    }

    @Test
    fun negativeElapsedClampsToTheFirstFrame() {
        assertEquals(frameAt(0, dir = 1), frameAt(-100, dir = 1))
    }

    private fun assertContinuousAt(boundaryMs: Int) {
        val before = frameAt(boundaryMs - 1, dir = 1).artZoom
        val after = frameAt(boundaryMs, dir = 1).artZoom
        assertEquals(before, after, 1e-3f, "art zoom jumps at $boundaryMs ms")
    }
}
