/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: the Three for today, New this week and You used to play these slots of style A's music page. T61 replaces the
 * placeholders with the real parts and owns this file. Each slot is the page width by its [HomeASlotArea.height]; for
 * Three for today and You used to play these the slot starts at the part's heading.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_picks_releases
import com.metrolist.shared.generated.resources.metroloop_picks_today
import com.metrolist.shared.generated.resources.metroloop_picks_used
import org.jetbrains.compose.resources.stringResource

@Composable
fun HomeATodaySlot(
    area: HomeASlotArea,
    context: HomeAMusicContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_picks_today), area, context.look)
}

@Composable
fun HomeANewSlot(
    area: HomeASlotArea,
    context: HomeAMusicContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_picks_releases), area, context.look)
}

@Composable
fun HomeAUsedSlot(
    area: HomeASlotArea,
    context: HomeAMusicContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_picks_used), area, context.look)
}
