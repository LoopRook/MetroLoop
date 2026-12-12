/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: style A's podcast side. The same background as the music side, the top row (it scrolls with the page from the
 * start), the "Podcasts" title, and the parts placed from [homeAPodcastSections], each in its own slot (HomeASlots.kt).
 * The parts draw themselves (T63); this file only decides where each one goes.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_home_side_podcasts
import com.metrolist.shared.settings.HomeAPodcasts
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.b.statusShiftDp
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.podcasts.PodcastHomeState
import org.jetbrains.compose.resources.stringResource

private const val TITLE_SP = 66f
private const val TITLE_MIN_SP = 40f
private const val TITLE_LINE = 0.95f

/**
 * Style A's podcast page. [scroll] is owned by the caller. [placement] says where the Music/Podcasts choice sits, which
 * moves the title (see [homeAPodcastSections]). [top] is built by [homeATopRow] for the podcast side.
 */
@Composable
fun HomeAPodcastPage(
    state: PodcastHomeState,
    look: HomeLook,
    actions: HomeAPodcastActions,
    placement: HomeAPodcasts,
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
        val layoutHolder = remember(placement) { arrayOfNulls<List<HomeAPodcastSection>>(1) }
        val layout = stableHomeAPodcastSections(layoutHolder[0], state, placement, state.loading)
        layoutHolder[0] = layout
        val drawn = drawnHomeAPodcastSections(layout, state)
        val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val statusShift = statusShiftDp(statusInset.value, metrics.scale).dp
        val top = animateColorAsState(look.backgroundTop, if (animationsOn) tween(HOME_A_TINT_MS) else snap(), label = "homeATint")
        val scrollUnits: () -> Float = { scroll.value / pxPerUnit }
        val context = remember(state, look, actions) { HomeAPodcastContext(state, look, actions) }
        Box(Modifier.fillMaxSize().homeABackground(look, { top.value }, pxPerUnit)) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight)
                        .height(metrics.dp(homeAPodcastContentEnd(drawn)) + statusShift + bottomInset),
                ) {
                    // The top row is part of the page here: it scrolls away from the first pixel.
                    Box(Modifier.offset(y = statusShift).fillMaxWidth()) {
                        HomeATopRowView(topRow, look, metrics, topRowActions, accountButton)
                    }
                    drawn.forEach { section ->
                        Box(
                            Modifier
                                .offset(y = metrics.dp(section.top) + statusShift)
                                .fillMaxWidth()
                                .height(metrics.dp(section.height)),
                        ) {
                            val area = HomeASlotArea(section.top, section.height, metrics, scrollUnits, animationsOn)
                            when (section.part) {
                                HomeAPodcastPart.TITLE -> HomeAPodcastTitle(look, metrics, placement)
                                HomeAPodcastPart.CARRY_ON -> HomeACarryOnSlot(area, context)
                                HomeAPodcastPart.ALSO -> HomeAAlsoSlot(area, context)
                                HomeAPodcastPart.HOW_LONG -> HomeAHowLongSlot(area, context)
                                HomeAPodcastPart.NEW -> HomeANewEpisodesSlot(area, context)
                                HomeAPodcastPart.SHOWS -> HomeAShowsSlot(area, context)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Podcasts": 66 sp, weight 900, line height .95, in the lettering colour, shrunk to fit one line at large text sizes. */
@Composable
private fun HomeAPodcastTitle(
    look: HomeLook,
    metrics: HomeAMetrics,
    placement: HomeAPodcasts,
) {
    // With the button in the bar the title box carries 14 of padding on top; the shadow is for Dark and From the cover only.
    val topPadding = if (placement == HomeAPodcasts.BUTTON_IN_BAR) metrics.dp(14f) else 0.dp
    BasicText(
        text = stringResource(Res.string.metroloop_home_side_podcasts),
        modifier = Modifier.fillMaxWidth().padding(horizontal = metrics.dp(HOME_A_SIDE_PADDING)).padding(top = topPadding),
        style =
            TextStyle(
                color = look.accent,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Black,
                fontSize = TITLE_SP.sp,
                lineHeight = (TITLE_SP * TITLE_LINE).sp,
                letterSpacing = (-0.06).em,
                shadow = if (look.isDark && !look.isCustom) Shadow(Color(0x55000000), Offset(0f, 2f), 26f) else null,
            ),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = TITLE_MIN_SP.sp, maxFontSize = TITLE_SP.sp, stepSize = 2.sp),
    )
}
