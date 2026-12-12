/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: the web slot of style A's music page. T62 replaces the placeholder with the real part and owns this file. The slot
 * is the page width by 756 design units; the web's centre is at (196, 184) from the slot's top-left corner.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_homeb_web_heading
import org.jetbrains.compose.resources.stringResource

@Composable
fun HomeAWebSlot(
    area: HomeASlotArea,
    context: HomeAMusicContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_homeb_web_heading), area, context.look)
}
