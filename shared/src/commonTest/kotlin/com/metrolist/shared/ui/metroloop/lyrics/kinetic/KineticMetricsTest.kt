// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Kinetic layout presets.
package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KineticMetricsTest {
    private fun near(
        expected: Float,
        actual: Float,
    ) = assertEquals(expected, actual, 0.01f)

    @Test
    fun aPhoneInPortraitUsesThePhonePreset() {
        val m = resolveKineticMetrics(360f, 800f, statusTopDp = 24f, navBottomDp = 48f)
        assertEquals(KineticLayoutPreset.PHONE_PORTRAIT, m.preset)
        assertEquals(16, m.maxCharsPerRow)
        near(31f, m.primarySp)
        near(35f, m.primaryLineHeightSp)
        near(18f, m.connectorSp)
        near(1.75f, m.strokeDp)
        near(460f, m.maxStageWidthDp)
        near(112f, m.topClearanceDp) // max(112, 24 + 68)
        near(124f, m.bottomClearanceDp) // max(108, 48 + 76)
        near(18f, m.horizontalPaddingDp)
        near(3f, m.rowSpacingDp)
        near(8f, m.wordSpacingDp)
        near(28f, m.cursorHeightDp)
        assertFalse(m.isLandscape)
        near(62f, m.cursorReserveDp)
        near(52f, m.cursorMaxWidthDp)
    }

    @Test
    fun tallStatusBarsAndNavigationBarsPushTheClearances() {
        val m = resolveKineticMetrics(360f, 800f, statusTopDp = 80f, navBottomDp = 10f)
        near(148f, m.topClearanceDp)
        near(108f, m.bottomClearanceDp)
    }

    @Test
    fun aPortraitWindowOf600DpOrMoreIsATablet() {
        val m = resolveKineticMetrics(700f, 1000f)
        assertEquals(KineticLayoutPreset.TABLET_PORTRAIT, m.preset)
        assertEquals(16, m.maxCharsPerRow)
        near(44f, m.primarySp)
        near(620f, m.maxStageWidthDp)
        near(108f, m.topClearanceDp)
        near(112f, m.bottomClearanceDp)
        assertEquals(KineticLayoutPreset.PHONE_PORTRAIT, resolveKineticMetrics(599f, 1000f).preset)
        assertEquals(KineticLayoutPreset.TABLET_PORTRAIT, resolveKineticMetrics(600f, 600f).preset, "a square window is not landscape")
    }

    @Test
    fun landscapeNeeds840By500ToBeExpanded() {
        val big = resolveKineticMetrics(900f, 600f)
        assertEquals(KineticLayoutPreset.LANDSCAPE_EXPANDED, big.preset)
        assertEquals(18, big.maxCharsPerRow)
        near(38f, big.primarySp)
        near(640f, big.maxStageWidthDp)
        near(74f, big.topClearanceDp)
        near(96f, big.bottomClearanceDp)
        near(24f, big.horizontalPaddingDp)
        assertTrue(big.isLandscape)
        near(50f, big.cursorReserveDp)
        near(42f, big.cursorMaxWidthDp)
        assertEquals(KineticLayoutPreset.LANDSCAPE_EXPANDED, resolveKineticMetrics(840f, 500f).preset)
        assertEquals(KineticLayoutPreset.LANDSCAPE_COMPACT, resolveKineticMetrics(839f, 500f).preset)
        assertEquals(KineticLayoutPreset.LANDSCAPE_COMPACT, resolveKineticMetrics(900f, 499f).preset)
    }

    @Test
    fun aSmallLandscapeWindowIsCompact() {
        val m = resolveKineticMetrics(800f, 360f, statusTopDp = 30f, navBottomDp = 30f)
        assertEquals(KineticLayoutPreset.LANDSCAPE_COMPACT, m.preset)
        assertEquals(17, m.maxCharsPerRow)
        near(27f, m.primarySp)
        near(1.5f, m.strokeDp)
        near(480f, m.maxStageWidthDp)
        near(78f, m.topClearanceDp) // max(68, 30 + 48)
        near(94f, m.bottomClearanceDp) // max(84, 30 + 64)
    }

    @Test
    fun everyPresetKeepsItsRowWidthInTheAllowedPlannerRange() {
        for ((w, h) in listOf(360f to 800f, 700f to 1000f, 900f to 600f, 800f to 360f)) {
            assertTrue(resolveKineticMetrics(w, h).maxCharsPerRow in KineticPlanner.MIN_MAX_CHARS..KineticPlanner.MAX_MAX_CHARS)
        }
    }

    @Test
    fun stageWidthIsLimitedByThePresetAndNeverBelow160() {
        val phone = resolveKineticMetrics(360f, 800f)
        near(308f, phone.stageWidthDp(360f)) // min(360 - 36, 460) - 16
        near(444f, phone.stageWidthDp(1000f)) // 460 - 16
        near(160f, phone.stageWidthDp(100f))
    }

    @Test
    fun theDiscGrowsWithTheActiveBlockBetweenItsLimitsInPortrait() {
        val m = resolveKineticMetrics(360f, 800f, statusTopDp = 24f, navBottomDp = 48f) // free height 564
        val normal = resolveKineticDisc(m, 360f, 800f)
        near(206f, normal.diameterDp) // 120 + 86
        near(293.28f, normal.maxDiameterDp) // min(0.88 * 360, 0.52 * 564)
        near(203.04f, resolveKineticDisc(m, 360f, 800f, activeBlockHeightDp = 0f).diameterDp) // lower limit min(252, 203.04)
        near(293.28f, resolveKineticDisc(m, 360f, 800f, activeBlockHeightDp = 500f).diameterDp)
    }

    @Test
    fun theDiscStaysInItsHardLimitsOnTinyAndHugeScreens() {
        val tiny = resolveKineticDisc(resolveKineticMetrics(200f, 300f), 200f, 300f)
        assertTrue(tiny.diameterDp in 195f..270f && tiny.maxDiameterDp in 220f..430f)
        val huge = resolveKineticDisc(resolveKineticMetrics(700f, 3000f), 700f, 3000f, activeBlockHeightDp = 900f)
        assertTrue(huge.diameterDp <= 430f)
    }

    @Test
    fun theLandscapeDiscSitsInTheLeftPane() {
        val m = resolveKineticMetrics(900f, 600f) // free height 430
        val disc = resolveKineticDisc(m, 900f, 600f)
        near(260f, disc.diameterDp) // min(0.78 * 369, 0.74 * 430) = 287.8, capped at 260
        near(317.34f, disc.maxDiameterDp) // min(0.86 * 369, 0.84 * 430)
    }
}
