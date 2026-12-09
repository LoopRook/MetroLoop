/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metroloop.slider

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MetroLoopSquigglyGeometryTest {
    private val fullWidth = 320f

    private fun offsets(playedLength: Float): List<Float> =
        List(metroLoopSquigglySampleCount(playedLength)) { metroLoopSquigglySampleOffset(it, playedLength) }

    @Test
    fun samplesThePlayedPartEveryFourPixels() {
        val playedLength = 100f
        val offsets = offsets(playedLength)
        assertEquals(26, offsets.size)
        assertEquals(listOf(0f, 4f, 8f), offsets.take(3))
        offsets.zipWithNext().forEach { (previous, next) ->
            assertTrue(next - previous > 0f)
            assertTrue(next - previous <= METROLOOP_SQUIGGLY_SAMPLE_STEP_PX)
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
            val count = metroLoopSquigglySampleCount(playedLength)
            val first = metroLoopSquigglySampleX(metroLoopSquigglySampleOffset(0, playedLength), fullWidth, rtl)
            val last =
                metroLoopSquigglySampleX(
                    metroLoopSquigglySampleOffset(count - 1, playedLength),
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
        for (index in 0 until metroLoopSquigglySampleCount(playedLength)) {
            val offset = metroLoopSquigglySampleOffset(index, playedLength)
            for (rtl in listOf(false, true)) {
                val x = metroLoopSquigglySampleX(offset, fullWidth, rtl)
                assertEquals(midY, metroLoopSquigglySampleY(x, midY, amplitudePx = 0f, phase = 1.3f), 0f)
            }
        }
    }

    @Test
    fun rtlMirrorsEndpointsAndSamples() {
        val playedLength = 200f
        val count = metroLoopSquigglySampleCount(playedLength)
        val lastOffset = metroLoopSquigglySampleOffset(count - 1, playedLength)
        // Independent expectations: the played part spans 0..200 of a 320 wide track.
        assertEquals(expected = 0f, actual = metroLoopSquigglySampleX(0f, fullWidth, rtl = false), absoluteTolerance = 0f)
        assertEquals(expected = 200f, actual = metroLoopSquigglySampleX(lastOffset, fullWidth, rtl = false), absoluteTolerance = 0f)
        assertEquals(expected = 320f, actual = metroLoopSquigglySampleX(0f, fullWidth, rtl = true), absoluteTolerance = 0f)
        assertEquals(expected = 120f, actual = metroLoopSquigglySampleX(lastOffset, fullWidth, rtl = true), absoluteTolerance = 0f)
        assertEquals(expected = 220f, actual = metroLoopSquigglySampleX(100f, fullWidth, rtl = true), absoluteTolerance = 0f)
        assertEquals(expected = 316f, actual = metroLoopSquigglySampleX(4f, fullWidth, rtl = true), absoluteTolerance = 0f)
    }

    @Test
    fun amplitudeTargetFlattensWhenPausedHiddenOrMotionOff() {
        assertEquals(1f, metroLoopSquigglyAmplitudeTarget(isPlaying = true, motionEnabled = true, visible = true))
        assertEquals(0f, metroLoopSquigglyAmplitudeTarget(isPlaying = false, motionEnabled = true, visible = true))
        assertEquals(0f, metroLoopSquigglyAmplitudeTarget(isPlaying = true, motionEnabled = false, visible = true))
        assertEquals(0f, metroLoopSquigglyAmplitudeTarget(isPlaying = true, motionEnabled = true, visible = false))
    }

    @Test
    fun phaseFallsAtEightRadiansPerSecond() {
        assertEquals(0f, metroLoopSquigglyPhase(0f), 1e-6f)
        assertEquals(-PI.toFloat() / 2f, metroLoopSquigglyPhase(0.25f), 1e-6f)
        assertTrue(metroLoopSquigglyPhase(0.6f) < metroLoopSquigglyPhase(0.5f))
        val radiansPerSecond = 2f * PI.toFloat() * 1_000f / METROLOOP_SQUIGGLY_PHASE_CYCLE_MILLIS
        assertEquals(8f, radiansPerSecond, 0.1f)
    }

    @Test
    fun waveStaysWithinTheAmplitudeBand() {
        val midY = 24f
        val amplitudePx = 4f
        for (step in 0..400) {
            val y = metroLoopSquigglySampleY(step.toFloat(), midY, amplitudePx, phase = 0.7f)
            assertTrue(y >= midY - amplitudePx)
            assertTrue(y <= midY + amplitudePx)
        }
    }
}
