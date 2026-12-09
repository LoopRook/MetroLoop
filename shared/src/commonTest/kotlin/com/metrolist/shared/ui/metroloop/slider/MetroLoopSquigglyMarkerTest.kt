/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metroloop.slider

import com.metrolist.shared.playback.automix.PlannedMixWindow
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetroLoopSquigglyMarkerTest {
    private fun assertNear(
        expected: Float,
        actual: Float,
    ) = assertTrue(abs(expected - actual) < 1e-4f, "expected $expected but was $actual")

    @Test
    fun nullWindowGivesNoMarker() {
        assertNull(metroLoopSquigglyMarker(null, 1000f))
    }

    @Test
    fun wavesInsetIsZeroSoTheMarkerSpansTheWavesXRange() {
        assertEquals(0f, METROLOOP_SQUIGGLY_INSET_PX)
        val full = assertNotNull(metroLoopSquigglyMarker(0f..1f, 1000f))
        assertNear(0f, full.startX)
        assertNear(1000f, full.endX)
    }

    @Test
    fun fractionsMapLinearlyAcrossTheFullWidth() {
        val marker = assertNotNull(metroLoopSquigglyMarker(0.75f..1f, 800f))
        assertNear(600f, marker.startX)
        assertNear(800f, marker.endX)
        val middle = assertNotNull(metroLoopSquigglyMarker(0.25f..0.5f, 400f))
        assertNear(100f, middle.startX)
        assertNear(200f, middle.endX)
    }

    @Test
    fun outOfRangeAndNonFiniteFractionsClamp() {
        val clamped = assertNotNull(metroLoopSquigglyMarker(-0.5f..2f, 500f))
        assertNear(0f, clamped.startX)
        assertNear(500f, clamped.endX)
        assertNull(metroLoopSquigglyMarker(Float.NaN..Float.NaN, 500f))
    }

    @Test
    fun emptyOrZeroWidthSpansGiveNoMarker() {
        assertNull(metroLoopSquigglyMarker(0.5f..0.5f, 500f))
        assertNull(metroLoopSquigglyMarker(0.2f..0.9f, 0f))
    }

    @Test
    fun matchesTheLinearBarsMappingWhenTheInsetIsZero() {
        val window = 0.6f..0.95f
        assertEquals(metroLoopMixMarker(window, 720f, 0f), metroLoopSquigglyMarker(window, 720f))
    }

    @Test
    fun rightToLeftMirrorsTheSpanWithinTheWidth() {
        val marker = assertNotNull(metroLoopSquigglyMarker(0.75f..1f, 800f))
        assertNear(200f, metroLoopLinearMirror(marker.startX, 800f, rtl = true))
        assertNear(0f, metroLoopLinearMirror(marker.endX, 800f, rtl = true))
    }

    @Test
    fun staleOrMissingWindowsNeverReachTheTrack() {
        val window = PlannedMixWindow(trackId = "old", startMs = 150_000, endMs = 200_000)
        assertNull(metroLoopSquigglyMarker(metroLoopMixWindowFractions(window, "new", 200_000), 800f))
        assertNull(metroLoopSquigglyMarker(metroLoopMixWindowFractions(null, "new", 200_000), 800f))
        assertNull(metroLoopSquigglyMarker(metroLoopMixWindowFractions(window, "old", 0L), 800f))
        val live = assertNotNull(metroLoopSquigglyMarker(metroLoopMixWindowFractions(window, "old", 200_000), 800f))
        assertNear(600f, live.startX)
        assertNear(800f, live.endX)
    }
}
