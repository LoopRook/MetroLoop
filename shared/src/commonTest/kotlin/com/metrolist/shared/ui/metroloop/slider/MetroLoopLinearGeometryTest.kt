/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.obsidian.slider

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ObsidianLinearGeometryTest {
    private val width = 360f
    private val inset = 6f

    private fun assertNear(
        expected: Float,
        actual: Float,
    ) = assertTrue(abs(expected - actual) < 1e-3f, "expected $expected but was $actual")

    @Test
    fun playedEndSitsOnTheInsetAtZeroAndOnTheFarInsetAtOne() {
        assertNear(6f, obsidianLinearX(0f, width, inset))
        assertNear(180f, obsidianLinearX(0.5f, width, inset))
        assertNear(354f, obsidianLinearX(1f, width, inset))
    }

    @Test
    fun usableWidthIsTheWidthMinusBothInsets() {
        assertNear(348f, obsidianLinearUsableWidth(width, inset))
        assertNear(0f, obsidianLinearUsableWidth(8f, inset))
    }

    @Test
    fun outOfRangeAndNonFiniteProgressClamps() {
        assertNear(6f, obsidianLinearX(-0.5f, width, inset))
        assertNear(354f, obsidianLinearX(7f, width, inset))
        assertNear(6f, obsidianLinearX(Float.NaN, width, inset))
        assertNear(6f, obsidianLinearX(Float.NEGATIVE_INFINITY, width, inset))
    }

    @Test
    fun rtlMirrorsInsideTheWidth() {
        assertNear(354f, obsidianLinearMirror(6f, width, rtl = true))
        assertNear(6f, obsidianLinearMirror(6f, width, rtl = false))
    }

    @Test
    fun idleTargetsHaveNoThumbAndTheQuietGlow() {
        val idle = obsidianLinearTargets(dragging = false)
        assertEquals(3.5f, idle.trackHeightDp)
        assertEquals(0f, idle.thumbRadiusDp)
        assertEquals(12f, idle.blurRadiusPx)
        assertEquals(0.4f, idle.glowAlpha)
    }

    @Test
    fun draggingTargetsGrowTheBarShowTheThumbAndStrengthenTheGlow() {
        val drag = obsidianLinearTargets(dragging = true)
        assertEquals(8f, drag.trackHeightDp)
        assertEquals(9f, drag.thumbRadiusDp)
        assertEquals(24f, drag.blurRadiusPx)
        assertEquals(0.8f, drag.glowAlpha)
    }

    @Test
    fun markerSpansTheWindowOnTheInsetTrack() {
        val marker = assertNotNull(obsidianMixMarker(0.5f..1f, width, inset))
        assertNear(180f, marker.startX)
        assertNear(354f, marker.endX)
    }

    @Test
    fun markerIsAbsentWithoutAWindowOrWidth() {
        assertNull(obsidianMixMarker(null, width, inset))
        assertNull(obsidianMixMarker(0.4f..0.4f, width, inset))
        // Both ends clamp to 1, so nothing is left to draw.
        assertNull(obsidianMixMarker(1.2f..1.5f, width, inset))
    }
}
