// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Timeline layout presets.
package com.metrolist.shared.ui.metroloop.lyrics.timeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimelineMetricsTest {
    @Test
    fun presetFollowsSizeAndOrientation() {
        assertEquals(TimelinePreset.PHONE_PORTRAIT, resolveTimelineMetrics(390f, 844f).preset)
        assertEquals(TimelinePreset.PHONE_LANDSCAPE, resolveTimelineMetrics(844f, 390f).preset)
        assertEquals(TimelinePreset.TABLET_PORTRAIT, resolveTimelineMetrics(800f, 1280f).preset)
        assertEquals(TimelinePreset.TABLET_LANDSCAPE, resolveTimelineMetrics(1280f, 800f).preset)
    }

    @Test
    fun theTabletThresholdIsTheShortSideReaching600() {
        assertEquals(TimelinePreset.PHONE_PORTRAIT, resolveTimelineMetrics(599f, 1200f).preset)
        assertEquals(TimelinePreset.TABLET_PORTRAIT, resolveTimelineMetrics(600f, 900f).preset)
        assertEquals(TimelinePreset.PHONE_LANDSCAPE, resolveTimelineMetrics(1200f, 599f).preset)
        assertEquals(TimelinePreset.TABLET_LANDSCAPE, resolveTimelineMetrics(1200f, 600f).preset)
    }

    @Test
    fun biggerScreensGetBiggerTextAndSteps() {
        val phone = resolveTimelineMetrics(390f, 844f)
        val tablet = resolveTimelineMetrics(1280f, 800f)
        assertTrue(tablet.primaryTextSp > phone.primaryTextSp)
        assertTrue(tablet.connectorSpanDp > phone.connectorSpanDp)
        assertTrue(phone.primaryLineHeightSp > phone.primaryTextSp, "a line is taller than its text")
        assertTrue(phone.previewTextSp < phone.primaryTextSp)
    }

    @Test
    fun theStepDropGrowsInProportionToTheHeightBetweenAFloorAndACap() {
        fun step(
            width: Float,
            height: Float,
        ) = resolveTimelineMetrics(width, height).stepDropDp
        // in the open middle of the band the step is proportional to the height
        assertEquals(step(390f, 800f) / 800f, step(390f, 900f) / 900f, 1e-4f)
        // below the band a floor holds and above it a cap holds, and the two differ
        assertEquals(step(390f, 500f), step(390f, 600f))
        assertEquals(step(390f, 4000f), step(390f, 6000f))
        assertTrue(step(390f, 600f) < step(390f, 800f) && step(390f, 800f) < step(390f, 6000f))
        // and it never shrinks as the screen gets taller
        var previous = 0f
        for (k in 4..60) {
            val v = step(390f, 100f * k)
            assertTrue(v >= previous, "step dropped at height ${100 * k}")
            previous = v
        }
    }

    @Test
    fun theClearancesGrowOneForOneWithTheInsetOnceAboveTheirFloor() {
        fun top(inset: Float) = resolveTimelineMetrics(390f, 844f, inset, 0f).topClearanceDp

        fun bottom(inset: Float) = resolveTimelineMetrics(390f, 844f, 0f, inset).bottomClearanceDp
        assertEquals(10f, top(210f) - top(200f))
        assertEquals(10f, bottom(210f) - bottom(200f))
        assertEquals(top(0f), top(-50f), "a negative inset counts as none")
        assertEquals(bottom(0f), bottom(-50f))
        assertTrue(top(0f) < top(200f))
        assertEquals(top(0f), top(1f), "a small inset stays under the floor")
    }

    @Test
    fun theDrawnRingAndDotSpacingAreClamped() {
        for (m in listOf(resolveTimelineMetrics(390f, 844f), resolveTimelineMetrics(1280f, 800f), resolveTimelineMetrics(844f, 390f))) {
            assertTrue(m.drawnRingRadiusDp in 8.2f..10.6f)
            assertTrue(m.drawnRingStrokeDp in 2.8f..3.6f)
            assertTrue(m.dotSpacingDp in 36f..48f)
            assertTrue(m.drawnRingRadiusDp <= m.ringRadiusDp, "the drawn ring is not larger than the layout ring")
        }
    }

    @Test
    fun zeroOrNegativeSizesGiveFiniteMetrics() {
        for (m in listOf(resolveTimelineMetrics(0f, -5f), resolveTimelineMetrics(-1f, -1f), resolveTimelineMetrics(1e9f, 1e9f))) {
            assertTrue(m.stepDropDp.isFinite() && m.stepDropDp > 0f)
            assertTrue(m.topClearanceDp.isFinite() && m.bottomClearanceDp.isFinite())
        }
    }
}
