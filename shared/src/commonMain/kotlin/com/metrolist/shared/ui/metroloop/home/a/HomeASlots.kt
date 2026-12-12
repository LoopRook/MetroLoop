/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: the slot API of style A's page. HomeAPage and HomeAPodcastPage place one box per part at its measured page y and
 * height, and call one slot function for it. Each slot function lives in its own file, owned by one task:
 *
 *   HomeAMixSlot.kt            T60   Your Mix
 *   HomeATodaySlots.kt         T61   Three for today, New this week, You used to play these
 *   HomeAWebSlot.kt            T62   the web
 *   HomeAPodcastSlots.kt       T63   Carry on, Also unfinished, How long, New episodes, Your shows
 *
 * To fill a slot, replace the placeholder call in that function with the real part; do not edit the page files, so four
 * builders can work at once without touching the same lines. The part is drawn inside a box that is exactly the page
 * width and [HomeASlotArea.height] tall, so a part lays itself out in design units from its own top-left corner.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.b.HomeBActions
import com.metrolist.shared.ui.metroloop.home.b.HomeBPodcastActions
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.podcasts.PodcastHomeState

/** What the music parts can ask the app to do: the same set style B uses (play, open, Not today, lead, go to). */
typealias HomeAActions = HomeBActions

/** What the podcast parts can ask the app to do: the same set style B uses. */
typealias HomeAPodcastActions = HomeBPodcastActions

/**
 * Where a part sits. [top] and [height] are design units (a 392 wide phone) from the top of the scroll content; use
 * [metrics] to turn a design number into dp. [scrollUnits] is how far the page is scrolled, in design units: read it only
 * inside a graphics layer, a draw block or a snapshot flow, never in composition, so scrolling does not recompose the part.
 * [animationsOn] is false when the phone's animations are off: then nothing may move over time.
 */
class HomeASlotArea(
    val top: Float,
    val height: Float,
    val metrics: HomeAMetrics,
    val scrollUnits: () -> Float,
    val animationsOn: Boolean,
)

/** What every music slot gets besides its [HomeASlotArea]: the picks, the colours and the actions. */
class HomeAMusicContext(
    val state: HomePicksState,
    val look: HomeLook,
    val actions: HomeAActions,
)

/** What every podcast slot gets besides its [HomeASlotArea]: the podcast state, the colours and the actions. */
class HomeAPodcastContext(
    val state: PodcastHomeState,
    val look: HomeLook,
    val actions: HomeAPodcastActions,
)

/**
 * The plain labelled box a slot draws until its part is built: the part's name in the look's ink, on a faint panel, with
 * the page y and height it was given, so the frame can be checked against the measurements by eye.
 */
@Composable
fun HomeAPlaceholder(
    label: String,
    area: HomeASlotArea,
    look: HomeLook,
) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(horizontal = area.metrics.dp(HOME_A_SIDE_PADDING), vertical = area.metrics.dp(4f))
            .clip(RoundedCornerShape(area.metrics.dp(16f)))
            .background(look.ink.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$label  y ${area.top.toInt()}, ${area.height.toInt()} tall",
            color = look.inkSoft,
            fontFamily = homeFontFamily(),
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
        )
    }
}
