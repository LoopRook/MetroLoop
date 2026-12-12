/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: the Your Mix slot of style A's music page. T60 replaces the placeholder with the real part and owns this file.
 * The slot is the page width by [HomeASlotArea.height] (676 design units: it holds the top row's 92 and the sticky part).
 *
 * Owner's answers (plan Decisions): five covers, the mix itself still drawn from all the artists; and the numbers line
 * "See songs · 12 new to you, 30 songs" replaces the hint under "Led by". Nothing more is needed from the frame: the mix is
 * `context.state.mix` (`songs.size` is the song count, `newIds.size` the new-to-you count), `context.actions.seeSongs(mix)`
 * opens the list, `context.actions.lead(id)` changes the leader, and `area.scrollUnits()` drives the shrink. The top row is
 * drawn above this slot by the page, so leave its first 92 units free.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_picks_mix
import org.jetbrains.compose.resources.stringResource

@Composable
fun HomeAMixSlot(
    area: HomeASlotArea,
    context: HomeAMusicContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_picks_mix), area, context.look)
}
