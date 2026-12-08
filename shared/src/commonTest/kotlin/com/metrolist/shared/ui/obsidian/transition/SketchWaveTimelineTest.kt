/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.obsidian.transition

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
    fun artZoomFollowsTheRecordedRampAndStaysContinuousAtTheBoundaries() {
        assertEquals(1f, frameAt(0, dir = 1).artZoom, 1e-4f)
        assertEquals(1.032f, frameAt(SKETCH_SWEEP_END_MS, dir = 1).artZoom, 1e-4f)
        assertEquals(1.032f, frameAt(SKETCH_RETRACT_END_MS, dir = 1).artZoom, 1e-4f)
        assertEquals(1.01f, frameAt(SKETCH_REVEAL_HOLD_START_MS, dir = 1).artZoom, 1e-4f)
        assertEquals(1.01f, frameAt(SKETCH_REVEAL_END_MS, dir = 1).artZoom, 1e-4f)
        assertEquals(1f, frameAt(SKETCH_WAVE_DURATION_MS, dir = 1).artZoom, 1e-4f)

        assertContinuousAt(SKETCH_SWEEP_END_MS)
        assertContinuousAt(SKETCH_RETRACT_END_MS)
        assertContinuousAt(SKETCH_REVEAL_END_MS)
        assertContinuousAt(SKETCH_WAVE_DURATION_MS)
    }

    @Test
    fun glowTurnsOffForTheSettleAndStaysOffAtTheEnd() {
        assertEquals(0f, frameAt(SKETCH_REVEAL_END_MS, dir = 1).glow, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_WAVE_DURATION_MS, dir = 1).glow, 1e-6f)
        assertEquals(0f, frameAt(SKETCH_WAVE_DURATION_MS + 1000, dir = 1).glow, 1e-6f)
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
    fun retargetNeverMovesBackwardsPastTheFirstStage() {
        for (elapsed in 0..SKETCH_WAVE_DURATION_MS step 10) {
            val retargeted = retarget(elapsed)
            assertTrue(retargeted >= SKETCH_SWEEP_END_MS, "retarget($elapsed) entered stage 1 again")
            assertTrue(retargeted >= elapsed, "retarget($elapsed) moved backwards")
            assertEquals(retargeted, retarget(retargeted), "retarget($elapsed) is not idempotent")
        }
        assertEquals(SKETCH_SWEEP_END_MS, retarget(0))
        assertEquals(SKETCH_RETRACT_END_MS, retarget(SKETCH_RETRACT_END_MS))
        assertEquals(SKETCH_WAVE_DURATION_MS, retarget(SKETCH_WAVE_DURATION_MS))
    }

    @Test
    fun theFrameAtTheEndIsSettled() {
        val settled = frameAt(SKETCH_WAVE_DURATION_MS, dir = 1)
        assertEquals(3, settled.mode)
        assertEquals(1f, settled.artZoom, 1e-6f)
        assertEquals(0f, settled.glow, 1e-6f)
        assertEquals(0.2f, settled.band, 1e-6f)
        assertTrue(settled.showIncoming)
        assertEquals(0f, settled.xShiftFrac, 1e-6f)
        assertEquals(settled, frameAt(SKETCH_WAVE_DURATION_MS + 5000, dir = 1))
        assertEquals(settledFrame(), settled)
    }

    @Test
    fun directionControlsTheHorizontalShiftSign() {
        assertEquals(SKETCH_X_SHIFT_FRACTION, frameAt(0, dir = 1).xShiftFrac, 1e-6f)
        assertEquals(-SKETCH_X_SHIFT_FRACTION, frameAt(0, dir = -1).xShiftFrac, 1e-6f)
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
