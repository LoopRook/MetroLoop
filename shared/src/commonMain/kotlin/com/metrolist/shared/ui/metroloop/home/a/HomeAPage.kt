/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: style A's music side. One background that stays put on the screen, the top row (pinned while Your Mix shrinks,
 * then scrolling away with it), and the parts placed from [homeASections], each in its own slot (HomeASlots.kt). The
 * parts draw themselves (T60 to T62); this file only decides where each one goes.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.b.statusShiftDp
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.side.HomeSide

/** The tint at the top follows the cover over 0.45 s (measurements section 1: 0.4 to 0.5 s). */
internal const val HOME_A_TINT_MS = 450

/**
 * Style A's music page. [scroll] is owned by the caller, so the caller can restore it and scroll it to the top.
 * [bottomInset] is the space the bottom bar and mini player take. [animationsOn] is false when the phone's animations
 * are off.
 */
@Composable
fun HomeAPage(
    state: HomePicksState,
    look: HomeLook,
    actions: HomeAActions,
    topRow: HomeATopRow,
    topRowActions: HomeATopRowActions,
    scroll: ScrollState,
    bottomInset: Dp,
    animationsOn: Boolean,
    accountButton: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        val metrics = remember(maxWidth) { homeAMetrics(maxWidth.value) }
        val density = LocalDensity.current
        val pxPerUnit = density.density * metrics.scale
        val layoutHolder = remember { arrayOfNulls<List<HomeASection>>(1) }
        val layout = stableHomeASections(layoutHolder[0], state, state.loading)
        layoutHolder[0] = layout
        val drawn = drawnHomeASections(layout, state)
        val hasMix = drawn.any { it.part == HomeAPart.MIX }
        // Design y 0 is the top of the screen and its first 44 units are the status bar, so only a taller bar moves the page.
        val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val statusShift = statusShiftDp(statusInset.value, metrics.scale).dp
        val top = animateColorAsState(look.backgroundTop, if (animationsOn) tween(HOME_A_TINT_MS) else snap(), label = "homeATint")
        val scrollUnits: () -> Float = { scroll.value / pxPerUnit }
        val context = remember(state, look, actions) { HomeAMusicContext(state, look, actions) }
        Box(Modifier.fillMaxSize().homeABackground(look, { top.value }, pxPerUnit)) {
            // The top row sits above the parts: still while Your Mix shrinks, then it leaves with the page. It is composed first
            // so TalkBack reads it first, drawn on top with zIndex, and a drag on it scrolls the page.
            Box(
                Modifier
                    .zIndex(1f)
                    .padding(top = statusShift)
                    .fillMaxWidth()
                    .scrollable(scroll, Orientation.Vertical)
                    .graphicsLayer { translationY = homeATopRowOffset(HomeSide.MUSIC, scrollUnits(), hasMix) * pxPerUnit },
            ) {
                HomeATopRowView(topRow, look, metrics, topRowActions, accountButton)
            }
            Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight)
                        .height(metrics.dp(homeAContentEnd(drawn)) + statusShift + bottomInset),
                ) {
                    drawn.forEach { section ->
                        Box(
                            Modifier
                                .offset(y = metrics.dp(section.top) + statusShift)
                                .fillMaxWidth()
                                .height(metrics.dp(section.height)),
                        ) {
                            val area = HomeASlotArea(section.top, section.height, metrics, scrollUnits, animationsOn)
                            when (section.part) {
                                HomeAPart.MIX -> HomeAMixSlot(area, context)
                                HomeAPart.TODAY -> HomeATodaySlot(area, context)
                                HomeAPart.NEW -> HomeANewSlot(area, context)
                                HomeAPart.WEB -> HomeAWebSlot(area, context)
                                HomeAPart.USED -> HomeAUsedSlot(area, context)
                            }
                        }
                    }
                }
            }
        }
    }
}
