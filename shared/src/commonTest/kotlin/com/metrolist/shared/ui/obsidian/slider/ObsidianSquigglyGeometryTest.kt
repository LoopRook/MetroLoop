/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.obsidian.slider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ObsidianSquigglyGeometryTest {
    private val fullWidth = 320f

    private fun offsets(playedLength: Float): List<Float> =
        List(obsidianSquigglySampleCount(playedLength)) { obsidianSquigglySampleOffset(it, playedLength) }

    @Test
    fun samplesThePlayedPartEveryFourPixels() {
        val playedLength = 100f
        val offsets = offsets(playedLength)
        assertEquals(26, offsets.size)
        assertEquals(listOf(0f, 4f, 8f), offsets.take(3))
        offsets.zipWithNext().forEach { (previous, next) ->
            assertTrue(next - previous > 0f)
            assertTrue(next - previous <= OBSIDIAN_SQUIGGLY_SAMPLE_STEP_PX)
        }
        // A remainder shorter than the step still gets its own sample at the end.
        val withRemainder = offsets(101f)
        assertEquals(27, withRemainder.size)
        assertEquals(100f, withRemainder[25])
        assertEquals(101f, withRemainder.last())
    }

    @Test
    fun firstAndLastSamplesSitOnTheProgressEnds() {
        val playedLength = 200f
        for (rtl in listOf(false, true)) {
            val count = obsidianSquigglySampleCount(playedLength)
            val first = obsidianSquigglySampleX(obsidianSquigglySampleOffset(0, playedLength), fullWidth, rtl)
            val last =
                obsidianSquigglySampleX(
                    obsidianSquigglySampleOffset(count - 1, playedLength),
                    fullWidth,
                    rtl,
                )
            val expectedStart = if (rtl) fullWidth else 0f
            val expectedEnd = if (rtl) fullWidth - playedLength else playedLength
            assertEquals(expectedStart, first, 1e-4f)
            assertEquals(expectedEnd, last, 1e-4f)
        }
    }

    @Test
    fun zeroAmplitudeDrawsAFlatLine() {
        val midY = 24f
        val playedLength = 120f
        for (index in 0 until obsidianSquigglySampleCount(playedLength)) {
            val offset = obsidianSquigglySampleOffset(index, playedLength)
            for (rtl in listOf(false, true)) {
                val x = obsidianSquigglySampleX(offset, fullWidth, rtl)
                assertEquals(midY, obsidianSquigglySampleY(x, midY, amplitudePx = 0f, phase = 1.3f), 0f)
            }
        }
    }

    @Test
    fun rtlMirrorsThePlayedPolyline() {
        // Full width here, so every mirrored sample lands on another sample.
        val playedLength = fullWidth
        val count = obsidianSquigglySampleCount(playedLength)
        val midY = 24f
        val amplitudePx = 4f
        val phase = 0.7f
        for (index in 0 until count) {
            val offset = obsidianSquigglySampleOffset(index, playedLength)
            val ltrX = obsidianSquigglySampleX(offset, fullWidth, rtl = false)
            val rtlX = obsidianSquigglySampleX(offset, fullWidth, rtl = true)
            assertEquals(fullWidth - ltrX, rtlX, 1e-4f)
            // The mirrored sample sits at the reversed sample's screen position, with the same wave height.
            val mirroredX =
                obsidianSquigglySampleX(
                    obsidianSquigglySampleOffset(count - 1 - index, playedLength),
                    fullWidth,
                    rtl = false,
                )
            assertEquals(mirroredX, rtlX, 1e-4f)
            assertEquals(
                obsidianSquigglySampleY(mirroredX, midY, amplitudePx, phase),
                obsidianSquigglySampleY(rtlX, midY, amplitudePx, phase),
                0f,
            )
        }
    }

    @Test
    fun waveStaysWithinTheAmplitudeBand() {
        val midY = 24f
        val amplitudePx = 4f
        for (step in 0..400) {
            val y = obsidianSquigglySampleY(step.toFloat(), midY, amplitudePx, phase = 0.7f)
            assertTrue(y >= midY - amplitudePx)
            assertTrue(y <= midY + amplitudePx)
        }
    }
}
