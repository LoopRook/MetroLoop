/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metroloop.slider

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetroLoopLinearGeometryTest {
    private val width = 360f
    private val inset = 6f

    private fun assertNear(
        expected: Float,
        actual: Float,
    ) = assertTrue(abs(expected - actual) < 1e-3f, "expected $expected but was $actual")

    @Test
    fun playedEndSitsOnTheInsetAtZeroAndOnTheFarInsetAtOne() {
        assertNear(6f, metroLoopLinearX(0f, width, inset))
        assertNear(180f, metroLoopLinearX(0.5f, width, inset))
        assertNear(354f, metroLoopLinearX(1f, width, inset))
    }

    @Test
    fun usableWidthIsTheWidthMinusBothInsets() {
        assertNear(348f, metroLoopLinearUsableWidth(width, inset))
        assertNear(0f, metroLoopLinearUsableWidth(8f, inset))
    }

    @Test
    fun outOfRangeAndNonFiniteProgressClamps() {
        assertNear(6f, metroLoopLinearX(-0.5f, width, inset))
        assertNear(354f, metroLoopLinearX(7f, width, inset))
        assertNear(6f, metroLoopLinearX(Float.NaN, width, inset))
        assertNear(6f, metroLoopLinearX(Float.NEGATIVE_INFINITY, width, inset))
    }

    @Test
    fun rtlMirrorsInsideTheWidth() {
        assertNear(354f, metroLoopLinearMirror(6f, width, rtl = true))
        assertNear(6f, metroLoopLinearMirror(6f, width, rtl = false))
    }

    @Test
    fun idleTargetsHaveNoThumbAndTheQuietGlow() {
        val idle = metroLoopLinearTargets(dragging = false)
        assertEquals(3.5f, idle.trackHeightDp)
        assertEquals(0f, idle.thumbRadiusDp)
        assertEquals(12f, idle.blurRadiusPx)
        assertEquals(0.4f, idle.glowAlpha)
    }

    @Test
    fun draggingTargetsGrowTheBarShowTheThumbAndStrengthenTheGlow() {
        val drag = metroLoopLinearTargets(dragging = true)
        assertEquals(8f, drag.trackHeightDp)
        assertEquals(9f, drag.thumbRadiusDp)
        assertEquals(24f, drag.blurRadiusPx)
        assertEquals(0.8f, drag.glowAlpha)
    }

    @Test
    fun markerSpansTheWindowOnTheInsetTrack() {
        val marker = assertNotNull(metroLoopMixMarker(0.5f..1f, width, inset))
        assertNear(180f, marker.startX)
        assertNear(354f, marker.endX)
    }

    @Test
    fun markerIsAbsentWithoutAWindowOrWidth() {
        assertNull(metroLoopMixMarker(null, width, inset))
        assertNull(metroLoopMixMarker(0.4f..0.4f, width, inset))
        // Both ends clamp to 1, so nothing is left to draw.
        assertNull(metroLoopMixMarker(1.2f..1.5f, width, inset))
    }
}
