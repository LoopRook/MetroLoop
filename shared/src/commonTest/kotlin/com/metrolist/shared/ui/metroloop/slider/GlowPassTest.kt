/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metroloop.slider

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GlowPassTest {
    private fun assertNear(
        expected: Float,
        actual: Float,
    ) = assertTrue(abs(expected - actual) < 1e-4f, "expected $expected but was $actual")

    @Test
    fun idleTableUsesThe3_2_1Point2StrokesAtTheRecordedAlphas() {
        val (outer, middle, core) = metroLoopGlowPasses(trackHeightPx = 3.5f, blurRadiusPx = 12f, glowAlpha = 0.4f, dragging = false)
        assertNear(10.5f, outer.strokePx)
        assertNear(0.08f, outer.alpha)
        assertEquals(30, outer.blurRadiusPx)
        assertNear(7f, middle.strokePx)
        assertNear(0.2f, middle.alpha)
        assertEquals(12, middle.blurRadiusPx)
        assertNear(4.2f, core.strokePx)
        assertNear(0.36f, core.alpha)
        // 0.3 x 12 = 3.6 rounds to 4 whole pixels.
        assertEquals(4, core.blurRadiusPx)
    }

    @Test
    fun draggingTableStrengthensEveryPassAndPinsTheCoreAlphaToOne() {
        val (outer, middle, core) = metroLoopGlowPasses(trackHeightPx = 8f, blurRadiusPx = 24f, glowAlpha = 0.8f, dragging = true)
        assertNear(24f, outer.strokePx)
        assertNear(0.16f, outer.alpha)
        assertEquals(60, outer.blurRadiusPx)
        assertNear(16f, middle.strokePx)
        assertNear(0.4f, middle.alpha)
        assertEquals(24, middle.blurRadiusPx)
        assertNear(9.6f, core.strokePx)
        assertNear(1f, core.alpha)
        // 0.3 x 24 = 7.2 rounds to 7.
        assertEquals(7, core.blurRadiusPx)
    }

    @Test
    fun passesGoOuterFirstSoTheCoreDrawsOnTop() {
        val passes = metroLoopGlowPasses(3.5f, 12f, 0.4f, dragging = false)
        assertEquals(3, passes.size)
        assertTrue(passes[0].strokePx > passes[1].strokePx && passes[1].strokePx > passes[2].strokePx)
    }

    @Test
    fun blurRadiusNeverDropsBelowOnePixel() {
        val passes = metroLoopGlowPasses(3.5f, 0f, 0.4f, dragging = false)
        assertTrue(passes.all { it.blurRadiusPx == 1 })
    }

    @Test
    fun alphasStayInsideZeroToOne() {
        val passes = metroLoopGlowPasses(3.5f, 12f, 5f, dragging = false)
        assertTrue(passes.all { it.alpha in 0f..1f })
    }
}
