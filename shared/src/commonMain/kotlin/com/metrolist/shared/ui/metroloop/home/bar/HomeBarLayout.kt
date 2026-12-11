/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T40: pure layout sizes and bottom insets for the unified home bottom bar.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.settings.HomeBarShape

/** Side margin of the floating home bar, matching `.bar0.float` (12 dp). */
val HomeBarFloatingHorizontalMargin: Dp = 12.dp

/** Gap between the floating home bar and the system bottom area, matching `.bar0.float` (14 dp). */
val HomeBarFloatingBottomMargin: Dp = 14.dp

/** Corner radius of the floating home bar, matching `.bar0.float` (30 dp). */
val HomeBarFloatingCornerRadius: Dp = 30.dp

/** Top corner radius of the edge-to-edge home bar, matching `.bar0.edge` (26 dp). */
val HomeBarEdgeTopCornerRadius: Dp = 26.dp

/** Standard height of the tabs strip, matching `.bar0 .nav` (74 dp). */
val HomeBarTabsHeight: Dp = 74.dp

/**
 * Height of the tabs strip for the current font scale: stays at [HomeBarTabsHeight] up to large text sizes and grows
 * only when scaled typography needs extra vertical room.
 */
fun homeBarTabsHeight(density: Density): Dp =
    with(density) {
        maxOf(HomeBarTabsHeight, 4.dp + 25.dp + 2.dp + 15.sp.toDp() + 11.dp + 4.dp)
    }

/** Heights and insets of the unified bottom bar, measured from the bottom of the screen. */
data class HomeBarLayout(
    val barHeight: Dp,
    val miniPlayerBottom: Dp,
    val contentInset: Dp,
)

/**
 * Computes the height of the bottom bar, the bottom edge of the mini player room inside it, and the bottom inset page
 * content needs so its last row clears the bar. [tabsShown] is 1 when tabs are shown and 0 when folded.
 */
fun homeBarLayout(
    shape: HomeBarShape,
    hasMusic: Boolean,
    miniPlayerHeight: Dp,
    tabsHeight: Dp,
    tabsShown: Float,
    systemBottom: Dp,
): HomeBarLayout {
    val safeSystem = systemBottom.coerceAtLeast(0.dp)
    val clampedTabsShown = tabsShown.coerceIn(0f, 1f)
    val visibleMini = if (hasMusic) miniPlayerHeight.coerceAtLeast(0.dp) else 0.dp
    val visibleTabs = tabsHeight.coerceAtLeast(0.dp) * clampedTabsShown
    val contentHeight = visibleMini + visibleTabs
    if (contentHeight <= 0.dp) {
        return HomeBarLayout(
            barHeight = 0.dp,
            miniPlayerBottom = safeSystem,
            contentInset = safeSystem,
        )
    }
    return when (shape) {
        HomeBarShape.FLOATING -> {
            val bottomGap = safeSystem + HomeBarFloatingBottomMargin
            HomeBarLayout(
                barHeight = contentHeight,
                miniPlayerBottom = bottomGap + visibleTabs,
                contentInset = bottomGap + contentHeight,
            )
        }

        HomeBarShape.EDGE -> {
            val barHeight = contentHeight + safeSystem
            HomeBarLayout(
                barHeight = barHeight,
                miniPlayerBottom = safeSystem + visibleTabs,
                contentInset = barHeight,
            )
        }
    }
}
