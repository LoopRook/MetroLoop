/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T42: the tabs fold on opened pages, and the folded bar still gives a way home.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeBarShape
import com.metrolist.shared.settings.OpenedPageTabs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TabsFoldingTest {
    private fun folding(choice: OpenedPageTabs) = TabsFolding(choice, thresholdPx = 24f)

    @Test
    fun topLevelPagesAlwaysShowTabs() {
        for (choice in OpenedPageTabs.entries) {
            val state = folding(choice)
            state.onPage(isTopLevel = true, pageKey = "home")
            assertTrue(state.tabsShown, "$choice on a top level page")
            state.onScroll(consumedY = -200f, leftoverY = 0f)
            state.onScroll(consumedY = 0f, leftoverY = -200f)
            state.onScroll(consumedY = 200f, leftoverY = 0f)
            assertTrue(state.tabsShown, "$choice after scrolling")
        }
    }

    @Test
    fun shrinkNowFoldsAsThePageOpens() {
        val state = folding(OpenedPageTabs.SHRINK_NOW)
        state.onPage(isTopLevel = false, pageKey = "album")
        assertFalse(state.tabsShown)
    }

    @Test
    fun scrollingUpUnfoldsAndDownFolds() {
        val state = folding(OpenedPageTabs.SHRINK_NOW)
        state.onPage(isTopLevel = false, pageKey = "album")
        state.onScroll(consumedY = 25f, leftoverY = 0f)
        assertTrue(state.tabsShown)
        state.onScroll(consumedY = -25f, leftoverY = 0f)
        assertFalse(state.tabsShown)
    }

    @Test
    fun smallMovesChangeNothing() {
        val state = folding(OpenedPageTabs.SHRINK_NOW)
        state.onPage(isTopLevel = false, pageKey = "album")
        state.onScroll(consumedY = 20f, leftoverY = 0f)
        assertFalse(state.tabsShown, "20 dp down")
        state.onScroll(consumedY = -20f, leftoverY = 0f)
        assertFalse(state.tabsShown, "20 dp back up")
        state.onScroll(consumedY = 20f, leftoverY = 0f)
        assertFalse(state.tabsShown, "20 dp down again")
    }

    @Test
    fun pullingDownOnAShortPageUnfolds() {
        val state = folding(OpenedPageTabs.SHRINK_NOW)
        state.onPage(isTopLevel = false, pageKey = "short page")
        state.onScroll(consumedY = 0f, leftoverY = 25f)
        assertTrue(state.tabsShown)
    }

    @Test
    fun shrinkOnScrollWaitsForScrolling() {
        val state = folding(OpenedPageTabs.SHRINK_ON_SCROLL)
        state.onPage(isTopLevel = false, pageKey = "album")
        assertTrue(state.tabsShown)
        state.onScroll(consumedY = -25f, leftoverY = 0f)
        assertFalse(state.tabsShown)
    }

    @Test
    fun stayNeverFoldsAndHideNeverShows() {
        val stay = folding(OpenedPageTabs.STAY)
        stay.onPage(isTopLevel = false, pageKey = "album")
        assertTrue(stay.tabsShown)
        stay.onScroll(consumedY = -200f, leftoverY = 0f)
        assertTrue(stay.tabsShown)

        val hide = folding(OpenedPageTabs.HIDE)
        hide.onPage(isTopLevel = false, pageKey = "album")
        assertFalse(hide.tabsShown)
        hide.onScroll(consumedY = 200f, leftoverY = 0f)
        assertFalse(hide.tabsShown)
    }

    @Test
    fun openingAnotherPageFoldsAgain() {
        val state = folding(OpenedPageTabs.SHRINK_NOW)
        state.onPage(isTopLevel = false, pageKey = "album")
        state.onScroll(consumedY = 25f, leftoverY = 0f)
        assertTrue(state.tabsShown)
        state.onPage(isTopLevel = false, pageKey = "artist")
        assertFalse(state.tabsShown)
    }

    @Test
    fun goingBackToATopLevelPageShowsTabs() {
        val state = folding(OpenedPageTabs.HIDE)
        state.onPage(isTopLevel = false, pageKey = "album")
        assertFalse(state.tabsShown)
        state.onPage(isTopLevel = true, pageKey = "library")
        assertTrue(state.tabsShown)
    }

    @Test
    fun homeIsAlwaysReachable() {
        for (choice in OpenedPageTabs.entries) {
            assertEquals(
                HomeButtonPlace.NONE,
                homeButtonPlace(choice, isTopLevel = true, tabsShown = true, pagesDeep = 0),
                "$choice on a top level page",
            )
        }
        assertEquals(HomeButtonPlace.IN_BAR, homeButtonPlace(OpenedPageTabs.SHRINK_NOW, false, false, 1))
        assertEquals(HomeButtonPlace.IN_BAR, homeButtonPlace(OpenedPageTabs.SHRINK_ON_SCROLL, false, false, 3))
        assertEquals(HomeButtonPlace.NONE, homeButtonPlace(OpenedPageTabs.STAY, false, true, 2))
        assertEquals(HomeButtonPlace.NONE, homeButtonPlace(OpenedPageTabs.HIDE, false, false, 1))
        assertEquals(HomeButtonPlace.BESIDE_BACK, homeButtonPlace(OpenedPageTabs.HIDE, false, false, 2))
        assertEquals(HomeButtonPlace.BESIDE_BACK, homeButtonPlace(OpenedPageTabs.HIDE, false, false, 4))
    }

    @Test
    fun foldedBarWithoutMusicIsTheHomeButton() {
        val floating =
            homeBarLayout(
                shape = HomeBarShape.FLOATING,
                hasMusic = false,
                miniPlayerHeight = 64.dp,
                tabsHeight = 74.dp,
                tabsShown = 0f,
                systemBottom = 24.dp,
                homeButton = true,
            )
        assertEquals(48.dp, floating.barHeight)
        assertEquals(86.dp, floating.contentInset)
        val edge =
            homeBarLayout(
                shape = HomeBarShape.EDGE,
                hasMusic = false,
                miniPlayerHeight = 64.dp,
                tabsHeight = 74.dp,
                tabsShown = 0f,
                systemBottom = 24.dp,
                homeButton = true,
            )
        assertEquals(72.dp, edge.barHeight)
        assertEquals(72.dp, edge.contentInset)
        // The tabs keep their own height once they are wider than the button, and the animated height stays above it.
        val unfolding =
            homeBarLayout(
                shape = HomeBarShape.FLOATING,
                hasMusic = false,
                miniPlayerHeight = 64.dp,
                tabsHeight = 74.dp,
                tabsShown = 0.2f,
                systemBottom = 24.dp,
                homeButton = true,
            )
        assertEquals(48.dp, unfolding.barHeight)
        assertEquals(
            48.dp,
            homeBarHeightForSheet(
                shape = HomeBarShape.FLOATING,
                sheetValue = 0.dp,
                hasMusic = false,
                miniPlayerHeight = 64.dp,
                tabsHeight = 74.dp,
                tabsShown = 0f,
                systemBottom = 24.dp,
                homeButton = true,
            ),
        )
    }

    @Test
    fun foldedBarWithoutMusicIsEmptyWithoutTheHomeButton() {
        // Metrolist's own style, and a page Home cannot reach from the bar, still show nothing at all.
        val layout =
            homeBarLayout(
                shape = HomeBarShape.FLOATING,
                hasMusic = false,
                miniPlayerHeight = 64.dp,
                tabsHeight = 74.dp,
                tabsShown = 0f,
                systemBottom = 24.dp,
            )
        assertEquals(0.dp, layout.barHeight)
        assertEquals(24.dp, layout.contentInset)
    }
}
