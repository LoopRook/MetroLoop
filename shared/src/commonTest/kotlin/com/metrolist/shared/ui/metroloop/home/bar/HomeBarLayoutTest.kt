/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T40: pure size and inset math for the unified home bottom bar.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeBarShape
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeBarLayoutTest {
    @Test
    fun floatingBarHoldsMiniPlayerAndTabs() {
        val layout =
            homeBarLayout(
                shape = HomeBarShape.FLOATING,
                hasMusic = true,
                miniPlayerHeight = 64.dp,
                tabsHeight = 74.dp,
                tabsShown = 1f,
                systemBottom = 24.dp,
            )
        assertEquals(138.dp, layout.barHeight)
        assertEquals(112.dp, layout.miniPlayerBottom)
        assertEquals(176.dp, layout.contentInset)
    }

    @Test
    fun barWithoutMusicIsTabsOnly() {
        val layout =
            homeBarLayout(
                shape = HomeBarShape.FLOATING,
                hasMusic = false,
                miniPlayerHeight = 64.dp,
                tabsHeight = 74.dp,
                tabsShown = 1f,
                systemBottom = 24.dp,
            )
        assertEquals(74.dp, layout.barHeight)
        assertEquals(112.dp, layout.contentInset)
    }

    @Test
    fun foldedTabsLeaveTheMiniPlayer() {
        val layout =
            homeBarLayout(
                shape = HomeBarShape.FLOATING,
                hasMusic = true,
                miniPlayerHeight = 64.dp,
                tabsHeight = 74.dp,
                tabsShown = 0f,
                systemBottom = 24.dp,
            )
        assertEquals(64.dp, layout.barHeight)
        assertEquals(38.dp, layout.miniPlayerBottom)
        assertEquals(102.dp, layout.contentInset)
    }

    @Test
    fun edgeBarReachesTheScreenBottom() {
        val layout =
            homeBarLayout(
                shape = HomeBarShape.EDGE,
                hasMusic = true,
                miniPlayerHeight = 64.dp,
                tabsHeight = 74.dp,
                tabsShown = 1f,
                systemBottom = 24.dp,
            )
        assertEquals(162.dp, layout.barHeight)
        assertEquals(98.dp, layout.miniPlayerBottom)
        assertEquals(162.dp, layout.contentInset)
    }

    @Test
    fun contentInsetAlwaysCoversTheBar() {
        for (shape in HomeBarShape.entries) {
            for (hasMusic in listOf(false, true)) {
                for (tabsShown in listOf(0f, 0.5f, 1f)) {
                    for (systemBottom in listOf(0.dp, 24.dp, 48.dp)) {
                        for (miniPlayerHeight in listOf(64.dp, 84.dp)) {
                            val layout =
                                homeBarLayout(
                                    shape = shape,
                                    hasMusic = hasMusic,
                                    miniPlayerHeight = miniPlayerHeight,
                                    tabsHeight = 74.dp,
                                    tabsShown = tabsShown,
                                    systemBottom = systemBottom,
                                )
                            val label = "$shape music=$hasMusic tabs=$tabsShown sys=$systemBottom mini=$miniPlayerHeight"
                            if (layout.barHeight > 0.dp) {
                                val barBottom =
                                    if (shape == HomeBarShape.FLOATING) {
                                        systemBottom + 14.dp
                                    } else {
                                        0.dp
                                    }
                                assertEquals(barBottom + layout.barHeight, layout.contentInset, label)
                                if (hasMusic) {
                                    assertEquals(layout.miniPlayerBottom + miniPlayerHeight, layout.contentInset, "$label mini top")
                                }
                            } else {
                                assertEquals(systemBottom, layout.contentInset, "$label empty bar")
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun materialStaysBehindTheLiftingSheet() {
        val miniPlayer = 64.dp
        val tabs = 74.dp
        val system = 24.dp
        for (shape in HomeBarShape.entries) {
            val base =
                homeBarLayout(
                    shape = shape,
                    hasMusic = true,
                    miniPlayerHeight = miniPlayer,
                    tabsHeight = tabs,
                    tabsShown = 1f,
                    systemBottom = system,
                )
            val collapsed = base.miniPlayerBottom + miniPlayer
            for (sheetHeight in listOf(700.dp, 832.dp, 1000.dp)) {
                for (step in 0..100) {
                    val progress = step / 100f
                    val sheetValue = collapsed + (sheetHeight - collapsed) * progress
                    val fill = (progress / HOME_BAR_SHEET_FILL_END).coerceIn(0f, 1f)
                    val height =
                        homeBarHeightForSheet(
                            shape = shape,
                            sheetValue = sheetValue,
                            hasMusic = true,
                            miniPlayerHeight = miniPlayer,
                            tabsHeight = tabs,
                            tabsShown = 1f,
                            systemBottom = system,
                        )
                    val barTop = homeBarBottomGap(shape, system) + height
                    val alpha = homeBarAlphaForProgress(progress) { 0f }
                    val label = "$shape sheet=$sheetHeight progress=$progress"
                    if (fill < 1f) {
                        assertTrue(barTop >= sheetValue - 0.01.dp, "$label barTop=$barTop sheetTop=$sheetValue")
                        assertEquals(1f, alpha, "$label alpha")
                    }
                }
            }
        }
    }

    @Test
    fun theMiniPlayerIsDrawnWhereTheMovingTabsLeaveIt() {
        val folded = 102.dp
        val unfolded = 176.dp
        for (moving in listOf(176.dp, 150.dp, 102.dp)) {
            // The sheet has already jumped to its new resting height, whichever way the tabs are going.
            for (resting in listOf(folded, unfolded)) {
                val offset = homeBarSheetOffset(moving, collapsedBound = resting, sheetValue = resting, sheetProgress = 0f)
                assertEquals(moving, resting + offset)
            }
        }
    }

    @Test
    fun theSheetIsNotMovedOnceOpenOrSwipedAway() {
        assertEquals(0.dp, homeBarSheetOffset(176.dp, collapsedBound = 102.dp, sheetValue = 832.dp, sheetProgress = 1f))
        assertEquals(0.dp, homeBarSheetOffset(176.dp, collapsedBound = 102.dp, sheetValue = 0.dp, sheetProgress = -0.14f))
        assertEquals(0.dp, homeBarSheetOffset(176.dp, collapsedBound = 0.dp, sheetValue = 0.dp, sheetProgress = 0f))
        assertEquals(0.dp, homeBarSheetOffset(102.dp, collapsedBound = 102.dp, sheetValue = 102.dp, sheetProgress = 0f))
    }

    @Test
    fun theFoldOffsetFadesAsTheSheetOpensOrIsSwipedAway() {
        // The tabs still have 74 dp to travel; the sheet is half open, then half swiped away.
        assertEquals(37.dp, homeBarSheetOffset(176.dp, collapsedBound = 102.dp, sheetValue = 467.dp, sheetProgress = 0.5f))
        assertEquals(37.dp, homeBarSheetOffset(176.dp, collapsedBound = 102.dp, sheetValue = 51.dp, sheetProgress = -0.07f))
        // A spring can overshoot either end.
        assertEquals(0.dp, homeBarSheetOffset(176.dp, collapsedBound = 102.dp, sheetValue = 840.dp, sheetProgress = 1.01f))
        assertEquals(0.dp, homeBarSheetOffset(176.dp, collapsedBound = 102.dp, sheetValue = (-5).dp, sheetProgress = -0.15f))
    }

    @Test
    fun withoutNamesTheTabsAreLowerAndStayTappable() {
        for (fontScale in listOf(0.85f, 1f, 1.3f, 2f)) {
            val density = Density(density = 2.6f, fontScale = fontScale)
            assertEquals(54.dp, homeBarTabsHeight(density, names = false))
            assertTrue(homeBarTabsHeight(density, names = true) >= 74.dp)
        }
        val layout = homeBarLayout(HomeBarShape.FLOATING, true, 64.dp, HomeBarIconTabsHeight, 1f, 24.dp)
        assertEquals(118.dp, layout.barHeight)
        assertEquals(92.dp, layout.miniPlayerBottom)
    }
}
