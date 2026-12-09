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
        assertEquals(TimelinePreset.PHONE_PORTRAIT, resolveTimelineMetrics(599f, 1200f).preset)
        assertEquals(TimelinePreset.TABLET_PORTRAIT, resolveTimelineMetrics(600f, 900f).preset)
    }

    @Test
    fun theStepDropScalesWithTheHeightButStaysInItsBand() {
        assertEquals(64f, resolveTimelineMetrics(360f, 500f).stepDropDp)
        assertEquals(78f, resolveTimelineMetrics(360f, 2000f).stepDropDp)
        val mid = resolveTimelineMetrics(390f, 844f).stepDropDp
        assertTrue(mid in 64f..78f)
        assertEquals(60f, resolveTimelineMetrics(500f, 200f).stepDropDp)
        assertEquals(74f, resolveTimelineMetrics(599f, 580f).stepDropDp)
    }

    @Test
    fun theClearancesGrowWithTheInsetsButNeverShrinkBelowTheirFloor() {
        val bare = resolveTimelineMetrics(390f, 844f, 0f, 0f)
        val inset = resolveTimelineMetrics(390f, 844f, 80f, 90f)
        assertTrue(inset.topClearanceDp > bare.topClearanceDp)
        assertTrue(inset.bottomClearanceDp > bare.bottomClearanceDp)
        assertEquals(inset.topClearanceDp, 80f + 56f)
        assertEquals(inset.bottomClearanceDp, 90f + 70f)
        val negative = resolveTimelineMetrics(390f, 844f, -50f, -50f)
        assertEquals(bare.topClearanceDp, negative.topClearanceDp)
    }

    @Test
    fun theDrawnRingAndDotSpacingAreClamped() {
        for (m in listOf(resolveTimelineMetrics(390f, 844f), resolveTimelineMetrics(1280f, 800f), resolveTimelineMetrics(844f, 390f))) {
            assertTrue(m.drawnRingRadiusDp in 8.2f..10.6f)
            assertTrue(m.drawnRingStrokeDp in 2.8f..3.6f)
            assertTrue(m.dotSpacingDp in 36f..48f)
        }
    }

    @Test
    fun zeroOrNegativeSizesDoNotCrash() {
        val m = resolveTimelineMetrics(0f, -5f)
        assertTrue(m.stepDropDp.isFinite())
    }
}
