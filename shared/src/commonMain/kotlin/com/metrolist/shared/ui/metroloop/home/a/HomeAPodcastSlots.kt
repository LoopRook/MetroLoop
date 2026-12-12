/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: the podcast side's slots of style A (everything below the "Podcasts" title, which the frame draws). T63 replaces
 * the placeholders with the real parts and owns this file. Each slot is the page width by its [HomeASlotArea.height];
 * for Also unfinished, How long have you got?, and Your shows the slot starts at the part's heading.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_homea_also_unfinished
import com.metrolist.shared.generated.resources.metroloop_homea_carry_on
import com.metrolist.shared.generated.resources.metroloop_podcast_new_heading
import com.metrolist.shared.generated.resources.metroloop_podcast_shows_heading
import com.metrolist.shared.generated.resources.metroloop_podcast_time_heading
import org.jetbrains.compose.resources.stringResource

@Composable
fun HomeACarryOnSlot(
    area: HomeASlotArea,
    context: HomeAPodcastContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_homea_carry_on), area, context.look)
}

@Composable
fun HomeAAlsoSlot(
    area: HomeASlotArea,
    context: HomeAPodcastContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_homea_also_unfinished), area, context.look)
}

@Composable
fun HomeAHowLongSlot(
    area: HomeASlotArea,
    context: HomeAPodcastContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_podcast_time_heading), area, context.look)
}

@Composable
fun HomeANewEpisodesSlot(
    area: HomeASlotArea,
    context: HomeAPodcastContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_podcast_new_heading), area, context.look)
}

@Composable
fun HomeAShowsSlot(
    area: HomeASlotArea,
    context: HomeAPodcastContext,
) {
    HomeAPlaceholder(stringResource(Res.string.metroloop_podcast_shows_heading), area, context.look)
}
