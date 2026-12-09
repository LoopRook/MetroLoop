// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): easings, scroll lead and cascade.
package com.metrolist.shared.ui.metroloop.lyrics.core

import androidx.compose.animation.core.Easing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LyricsMotionTokensTest {
    /** y of a CSS cubic-bezier(x1, y1, x2, y2) at progress x, solved by bisection (independent of Compose). */
    private fun reference(
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        x: Double,
    ): Double {
        fun axis(
            a: Double,
            b: Double,
            t: Double,
        ) = 3 * a * t * (1 - t) * (1 - t) + 3 * b * t * t * (1 - t) + t * t * t
        var lo = 0.0
        var hi = 1.0
        repeat(60) {
            val mid = (lo + hi) / 2
            if (axis(x1, x2, mid) < x) lo = mid else hi = mid
        }
        return axis(y1, y2, (lo + hi) / 2)
    }

    private val curves: List<Pair<String, Easing>> =
        listOf(
            "fluid" to LyricsMotionTokens.FluidEasing,
            "kinetic" to LyricsMotionTokens.KineticScrollEasing,
            "timeline fluid" to LyricsMotionTokens.TimelineFluidEasing,
            "timeline decel" to LyricsMotionTokens.TimelineDecelEasing,
        )

    private val numbers =
        mapOf(
            "fluid" to doubleArrayOf(0.41, 0.0, 0.12, 0.99),
            "kinetic" to doubleArrayOf(0.28, 0.0, 0.14, 1.0),
            "timeline fluid" to doubleArrayOf(0.32, 0.0, 0.16, 1.0),
            "timeline decel" to doubleArrayOf(0.22, 1.0, 0.36, 1.0),
        )

    @Test
    fun easingsStartAtZeroAndEndAtOne() {
        for ((name, easing) in curves) {
            assertEquals(0f, easing.transform(0f), 1e-4f, name)
            assertEquals(1f, easing.transform(1f), 1e-4f, name)
        }
    }

    @Test
    fun easingsMatchTheRecordedBezierNumbers() {
        for ((name, easing) in curves) {
            val n = numbers.getValue(name)
            for (x in listOf(0.1, 0.25, 0.5, 0.75, 0.9)) {
                assertEquals(reference(n[0], n[1], n[2], n[3], x).toFloat(), easing.transform(x.toFloat()), 2e-3f, "$name at $x")
            }
        }
    }

    @Test
    fun easingsNeverRunBackwards() {
        for ((name, easing) in curves) {
            var previous = -1f
            for (i in 0..100) {
                val y = easing.transform(i / 100f)
                assertTrue(y >= previous - 1e-5f, "$name at $i/100")
                previous = y
            }
        }
    }

    @Test
    fun staggerDelayCountsStepsUpToTheMaximum() {
        assertEquals(0f, LyricsMotionTokens.staggerDelayFraction(0, 4, 0.085f))
        assertEquals(0.17f, LyricsMotionTokens.staggerDelayFraction(2, 4, 0.085f), 1e-6f)
        assertEquals(0.34f, LyricsMotionTokens.staggerDelayFraction(9, 4, 0.085f), 1e-6f)
        assertEquals(0f, LyricsMotionTokens.staggerDelayFraction(-3, 4, 0.085f))
    }

    @Test
    fun cascadeSpanAddsTheLongestDelay() {
        assertEquals(670f, LyricsMotionTokens.cascadeSpanMs(500f, 4, 0.085f), 1e-3f)
        assertEquals(590f, LyricsMotionTokens.cascadeSpanMs(500f, 3, 0.06f), 1e-3f)
    }

    @Test
    fun cascadeOffsetIsZeroAtTheStartAndAtTheEnd() {
        val easing = LyricsMotionTokens.KineticScrollEasing
        val duration = 500f
        val delay = LyricsMotionTokens.staggerDelayFraction(4, 4, 0.085f)
        val span = LyricsMotionTokens.cascadeSpanMs(duration, 4, 0.085f)
        assertEquals(0f, LyricsMotionTokens.cascadeOffset(120f, 0f, duration, delay, easing), 1e-4f)
        assertEquals(0f, LyricsMotionTokens.cascadeOffset(120f, span, duration, delay, easing), 1e-3f)
        assertEquals(0f, LyricsMotionTokens.cascadeOffset(120f, span * 2, duration, delay, easing), 1e-3f)
    }

    @Test
    fun aDelayedLineTrailsThePlainScrollInTheMiddle() {
        val easing = LyricsMotionTokens.KineticScrollEasing
        val delta = 100f
        val mid = LyricsMotionTokens.cascadeOffset(delta, 250f, 500f, 0.34f, easing)
        assertTrue(mid > 0f, "a delayed line is behind, so it still has an offset to make up")
        assertEquals(0f, LyricsMotionTokens.cascadeOffset(delta, 250f, 500f, 0f, easing), 1e-4f, "no delay, no trailing")
        assertEquals(-mid, LyricsMotionTokens.cascadeOffset(-delta, 250f, 500f, 0.34f, easing), 1e-4f)
    }

    @Test
    fun cascadeOffsetHandlesAZeroDuration() {
        assertEquals(0f, LyricsMotionTokens.cascadeOffset(100f, 10f, 0f, 0.2f, LyricsMotionTokens.FluidEasing))
    }

    @Test
    fun scrollLeadsAreClamped() {
        assertEquals(350, LyricsMotionTokens.fluidScrollLeadMs(0))
        assertEquals(350, LyricsMotionTokens.fluidScrollLeadMs(-900))
        assertEquals(420, LyricsMotionTokens.fluidScrollLeadMs(420))
        assertEquals(500, LyricsMotionTokens.fluidScrollLeadMs(60_000))
        assertEquals(460, LyricsMotionTokens.kineticScrollLeadMs(100))
        assertEquals(520, LyricsMotionTokens.kineticScrollLeadMs(520))
        assertEquals(600, LyricsMotionTokens.kineticScrollLeadMs(9000))
    }
}
