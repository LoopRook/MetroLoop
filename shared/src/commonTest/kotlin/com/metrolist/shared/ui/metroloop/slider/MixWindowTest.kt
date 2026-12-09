/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metroloop.slider

import com.metrolist.shared.playback.automix.PlannedMixWindow
import com.metrolist.shared.playback.automix.plainCrossfadeMixWindow
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MixWindowTest {
    private fun window(
        trackId: String = "a",
        startMs: Long,
        endMs: Long,
    ) = PlannedMixWindow(trackId = trackId, startMs = startMs, endMs = endMs)

    private fun assertNear(
        expected: Float,
        actual: Float,
    ) = assertTrue(abs(expected - actual) < 1e-5f, "expected $expected but was $actual")

    @Test
    fun absoluteMillisecondsBecomeFractionsOfTheDuration() {
        val fractions = assertNotNull(metroLoopMixWindowFractions(window(startMs = 150_000, endMs = 200_000), "a", 200_000))
        assertNear(0.75f, fractions.start)
        assertNear(1f, fractions.endInclusive)
    }

    @Test
    fun endAtOrBeforeStartGivesNull() {
        assertNull(metroLoopMixWindowFractions(window(startMs = 100_000, endMs = 100_000), "a", 200_000))
        assertNull(metroLoopMixWindowFractions(window(startMs = 120_000, endMs = 100_000), "a", 200_000))
    }

    @Test
    fun fractionsClampToTheTrack() {
        val fractions = assertNotNull(metroLoopMixWindowFractions(window(startMs = -5_000, endMs = 260_000), "a", 200_000))
        assertNear(0f, fractions.start)
        assertNear(1f, fractions.endInclusive)
        // A window that lies wholly past the end clamps to an empty span.
        assertNull(metroLoopMixWindowFractions(window(startMs = 210_000, endMs = 260_000), "a", 200_000))
    }

    @Test
    fun aWindowOfAnotherTrackIsDropped() {
        assertNull(metroLoopMixWindowFractions(window(trackId = "previous", startMs = 150_000, endMs = 200_000), "next", 200_000))
        assertNull(metroLoopMixWindowFractions(window(startMs = 150_000, endMs = 200_000), null, 200_000))
    }

    @Test
    fun noWindowOrNoDurationGivesNull() {
        assertNull(metroLoopMixWindowFractions(null, "a", 200_000))
        assertNull(metroLoopMixWindowFractions(window(startMs = 0, endMs = 10), "a", 0))
        assertNull(metroLoopMixWindowFractions(window(startMs = 0, endMs = 10), "a", -1))
    }

    @Test
    fun plainCrossfadeWindowIsDurationMinusFadeToDuration() {
        val result = assertNotNull(plainCrossfadeMixWindow("a", durationMs = 200_000, crossfadeDurationMs = 8_000))
        assertEquals("a", result.trackId)
        assertEquals(192_000L, result.startMs)
        assertEquals(200_000L, result.endMs)
        assertEquals(false, result.isRealMix)
        val fractions = assertNotNull(metroLoopMixWindowFractions(result, "a", 200_000))
        assertNear(0.96f, fractions.start)
    }

    @Test
    fun plainCrossfadeWindowCannotStartBeforeTheTrack() {
        val result = assertNotNull(plainCrossfadeMixWindow("a", durationMs = 5_000, crossfadeDurationMs = 12_000))
        assertEquals(0L, result.startMs)
        assertEquals(5_000L, result.endMs)
    }

    @Test
    fun plainCrossfadeWindowIsNullWhenNoCrossfadeWillHappen() {
        // The caller passes 0 for crossfade off, same-album gapless, repeat-one and stop-after-song.
        assertNull(plainCrossfadeMixWindow("a", durationMs = 200_000, crossfadeDurationMs = 0))
        assertNull(plainCrossfadeMixWindow("a", durationMs = 0, crossfadeDurationMs = 8_000))
        assertNull(plainCrossfadeMixWindow(null, durationMs = 200_000, crossfadeDurationMs = 8_000))
    }
}
