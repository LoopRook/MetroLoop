/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T40: pure size and inset math for the unified home bottom bar.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeBarShape
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
