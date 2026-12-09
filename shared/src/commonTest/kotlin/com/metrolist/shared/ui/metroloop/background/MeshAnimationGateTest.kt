// MetroLoop (Metrolist fork), GPL-3.0. Live Background gate and clock step; pure logic, no timing.
package com.metrolist.shared.ui.metroloop.background

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MeshAnimationGateTest {
    private val bools = listOf(false, true)

    @Test
    fun truthTableAtSettledProgress() {
        // Settled collapsed (0) and settled expanded (1) are never "moving", so only `playing` can run the mesh.
        for (progress in listOf(0f, 1f)) {
            for (live in bools) {
                for (reduced in bools) {
                    for (visible in bools) {
                        for (occluded in bools) {
                            for (playing in bools) {
                                val expected =
                                    when {
                                        !live -> false
                                        reduced -> false
                                        !visible -> false
                                        occluded -> false
                                        else -> playing
                                    }
                                assertEquals(
                                    expected,
                                    shouldAnimateMeshBackground(live, reduced, visible, occluded, playing, progress),
                                    "live=$live reduced=$reduced visible=$visible occluded=$occluded playing=$playing p=$progress",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun midMorphRunsWhilePaused() {
        assertTrue(shouldAnimateMeshBackground(true, false, true, false, playing = false, sheetProgress = 0.5f))
        assertTrue(shouldAnimateMeshBackground(true, false, true, false, playing = true, sheetProgress = 0.5f))
    }

    @Test
    fun midMorphDoesNotOverrideTheHardFreezes() {
        assertFalse(shouldAnimateMeshBackground(false, false, true, false, playing = false, sheetProgress = 0.5f))
        assertFalse(shouldAnimateMeshBackground(true, true, true, false, playing = true, sheetProgress = 0.5f))
        assertFalse(shouldAnimateMeshBackground(true, false, false, false, playing = true, sheetProgress = 0.5f))
        assertFalse(shouldAnimateMeshBackground(true, false, true, true, playing = false, sheetProgress = 0.5f))
    }

    @Test
    fun morphWindowIsOpenAtTheLowEndAndClosedAtTheTop() {
        assertFalse(isSheetMidMorph(0f))
        assertFalse(isSheetMidMorph(0.01f))
        assertTrue(isSheetMidMorph(0.011f))
        assertTrue(isSheetMidMorph(0.99f))
        assertFalse(isSheetMidMorph(0.991f))
        assertFalse(isSheetMidMorph(1f))
    }

    @Test
    fun frameStepIsCappedAndNeverNegative() {
        assertEquals(0f, meshTimeStepSeconds(0L))
        assertEquals(0f, meshTimeStepSeconds(-5_000_000L))
        assertEquals(0.016f, meshTimeStepSeconds(16_000_000L), 1e-6f)
        assertEquals(0.05f, meshTimeStepSeconds(50_000_000L), 1e-6f)
        assertEquals(0.05f, meshTimeStepSeconds(2_000_000_000L), 1e-6f)
    }
}
