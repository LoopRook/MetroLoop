/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: the Your Mix slot of style A's music page. T60 replaces the placeholder with the real part and owns this file.
 * The slot is the page width by [HomeASlotArea.height] (676 design units: it holds the top row's 92 and the sticky part).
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
