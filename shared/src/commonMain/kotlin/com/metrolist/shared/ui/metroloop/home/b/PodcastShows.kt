/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T57: "Your shows" in style B's podcast side (measurements section 7): two columns of cards, a cover on top, the show's
 * name and when its newest episode came. A card opens the show's page.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_podcast_newest_day
import com.metrolist.shared.generated.resources.metroloop_podcast_newest_today
import com.metrolist.shared.generated.resources.metroloop_podcast_newest_yesterday
import com.metrolist.shared.generated.resources.metroloop_podcast_open_show
import com.metrolist.shared.generated.resources.metroloop_podcast_shows_heading
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

private const val SIDE = 20f
private const val CARD_WIDTH = (392f - 2 * SIDE - PODCAST_SHOW_GAP) / PODCAST_SHOW_COLUMNS
private const val COVER_HEIGHT = 132f
private const val TEXT_LEFT = 13f
private const val TITLE_TOP = 142f
private const val SUBTITLE_BOTTOM = 11f
private val CoverShape = RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)

@Composable
fun PodcastShows(
    shows: List<Pair<PodcastItem, LocalDate?>>,
    today: LocalDate,
    look: HomeLook,
    metrics: HomeBMetrics,
    maxGridRows: Int,
    actions: HomeBPodcastActions,
) {
    val visible = shows.take(maxGridRows * PODCAST_SHOW_COLUMNS)
    if (visible.isEmpty()) return
    Box(Modifier.fillMaxSize()) {
        Text(
            text = stringResource(Res.string.metroloop_podcast_shows_heading),
            color = look.ink,
            fontFamily = homeFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            letterSpacing = (-0.04).em,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .offset(x = metrics.dp(SIDE), y = metrics.dp(PODCAST_LIST_HEADING_TOP))
                    .padding(end = metrics.dp(SIDE))
                    .semantics { heading() },
        )
        visible.forEachIndexed { index, (show, newest) ->
            val column = index % PODCAST_SHOW_COLUMNS
            val row = index / PODCAST_SHOW_COLUMNS
            ShowCard(
                show = show,
                newest = newest,
                today = today,
                look = look,
                metrics = metrics,
                onOpen = { actions.openShow(show.id) },
                modifier =
                    Modifier.offset(
                        x = metrics.dp(SIDE + column * (CARD_WIDTH + PODCAST_SHOW_GAP)),
                        y = metrics.dp(PODCAST_LIST_ROWS_TOP + row * (PODCAST_SHOW_CARD_HEIGHT + PODCAST_SHOW_GAP)),
                    ),
            )
        }
    }
}

@Composable
private fun ShowCard(
    show: PodcastItem,
    newest: LocalDate?,
    today: LocalDate,
    look: HomeLook,
    metrics: HomeBMetrics,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    val word = dayWord(newest, today)
    val subtitle =
        when (word) {
            null -> null
            DayWord.Today -> stringResource(Res.string.metroloop_podcast_newest_today)
            DayWord.Yesterday -> stringResource(Res.string.metroloop_podcast_newest_yesterday)
            is DayWord.Weekday -> stringResource(Res.string.metroloop_podcast_newest_day, dayWordText(word).lowercase())
        }
    val description = stringResource(Res.string.metroloop_podcast_open_show, show.title)
    Box(
        modifier
            .size(width = metrics.dp(CARD_WIDTH), height = metrics.dp(PODCAST_SHOW_CARD_HEIGHT))
            .homeBPanel(look)
            .semantics { contentDescription = if (subtitle != null) "$description. $subtitle" else description }
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        AsyncImage(
            url = show.displayThumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(metrics.dp(COVER_HEIGHT)).clip(CoverShape),
        )
        Text(
            text = show.title,
            color = PodcastInk,
            fontFamily = homeFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            letterSpacing = (-0.03).em,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.offset(x = metrics.dp(TEXT_LEFT), y = metrics.dp(TITLE_TOP)).padding(end = metrics.dp(TEXT_LEFT)),
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                color = PodcastInkSoft,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Medium,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = metrics.dp(TEXT_LEFT), end = metrics.dp(TEXT_LEFT), bottom = metrics.dp(SUBTITLE_BOTTOM)),
            )
        }
    }
}
