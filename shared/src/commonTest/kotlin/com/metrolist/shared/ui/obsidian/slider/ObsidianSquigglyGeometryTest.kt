/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.obsidian.slider

import kotlin.math.PI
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
    fun rtlMirrorsEndpointsAndSamples() {
        val playedLength = 200f
        val count = obsidianSquigglySampleCount(playedLength)
        val lastOffset = obsidianSquigglySampleOffset(count - 1, playedLength)
        // Independent expectations: the played part spans 0..200 of a 320 wide track.
        assertEquals(expected = 0f, actual = obsidianSquigglySampleX(0f, fullWidth, rtl = false), absoluteTolerance = 0f)
        assertEquals(expected = 200f, actual = obsidianSquigglySampleX(lastOffset, fullWidth, rtl = false), absoluteTolerance = 0f)
        assertEquals(expected = 320f, actual = obsidianSquigglySampleX(0f, fullWidth, rtl = true), absoluteTolerance = 0f)
        assertEquals(expected = 120f, actual = obsidianSquigglySampleX(lastOffset, fullWidth, rtl = true), absoluteTolerance = 0f)
        assertEquals(expected = 220f, actual = obsidianSquigglySampleX(100f, fullWidth, rtl = true), absoluteTolerance = 0f)
        assertEquals(expected = 316f, actual = obsidianSquigglySampleX(4f, fullWidth, rtl = true), absoluteTolerance = 0f)
    }

    @Test
    fun amplitudeTargetFlattensWhenPausedHiddenOrMotionOff() {
        assertEquals(1f, obsidianSquigglyAmplitudeTarget(isPlaying = true, motionEnabled = true, visible = true))
        assertEquals(0f, obsidianSquigglyAmplitudeTarget(isPlaying = false, motionEnabled = true, visible = true))
        assertEquals(0f, obsidianSquigglyAmplitudeTarget(isPlaying = true, motionEnabled = false, visible = true))
        assertEquals(0f, obsidianSquigglyAmplitudeTarget(isPlaying = true, motionEnabled = true, visible = false))
    }

    @Test
    fun phaseFallsAtEightRadiansPerSecond() {
        assertEquals(0f, obsidianSquigglyPhase(0f), 1e-6f)
        assertEquals(-PI.toFloat() / 2f, obsidianSquigglyPhase(0.25f), 1e-6f)
        assertTrue(obsidianSquigglyPhase(0.6f) < obsidianSquigglyPhase(0.5f))
        val radiansPerSecond = 2f * PI.toFloat() * 1_000f / OBSIDIAN_SQUIGGLY_PHASE_CYCLE_MILLIS
        assertEquals(8f, radiansPerSecond, 0.1f)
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
