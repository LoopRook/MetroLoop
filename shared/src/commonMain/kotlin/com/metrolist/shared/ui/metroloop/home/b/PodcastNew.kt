/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T57: "New episodes" in style B's podcast side (measurements section 6): a heading, then rows of day number, detail,
 * title and cover. A row plays its episode. The first row of each day carries the day number; an episode whose day
 * could not be read goes last with no day shown.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_podcast_new_heading
import com.metrolist.shared.generated.resources.metroloop_podcast_row_desc
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.podcasts.DayGroup
import com.metrolist.shared.ui.metroloop.home.podcasts.Episode
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

private const val ROW_SIDE = 20f
private const val ROW_PAD_Y = 9f
private const val ROW_GAP = 16f
private const val NUMBER_WIDTH = 66f
private const val COVER = 58f
private const val HEADING_LEFT = 20f
private val CoverShape = RoundedCornerShape(2.dp)

/** One row: the episode, and the day it falls on when it is the first of that day. */
internal data class NewRow(
    val episode: Episode,
    val day: LocalDate?,
    val showsDay: Boolean,
)

/** The days flattened into rows, newest first, the unreadable day last; at most [limit] rows. */
internal fun newRows(
    groups: List<DayGroup>,
    limit: Int,
): List<NewRow> =
    groups
        .flatMap { group ->
            group.episodes.mapIndexed { index, episode ->
                NewRow(
                    episode,
                    group.day,
                    showsDay =
                        index == 0 && group.day != null,
                )
            }
        }.take(limit)

@Composable
fun PodcastNew(
    groups: List<DayGroup>,
    today: LocalDate,
    look: HomeLook,
    metrics: HomeBMetrics,
    maxRows: Int,
    actions: HomeBPodcastActions,
) {
    val rows = remember(groups, maxRows) { newRows(groups, maxRows) }
    if (rows.isEmpty()) return
    Box(Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.metroloop_podcast_new_heading),
            color = look.ink,
            fontFamily = homeFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            letterSpacing = (-0.04).em,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .offset(x = metrics.dp(HEADING_LEFT), y = metrics.dp(PODCAST_LIST_HEADING_TOP))
                    .padding(end = metrics.dp(HEADING_LEFT))
                    .semantics { heading() },
        )
        rows.forEachIndexed { index, row ->
            NewEpisodeRow(
                row = row,
                today = today,
                look = look,
                metrics = metrics,
                onPlay = { actions.play(row.episode.song) },
                modifier = Modifier.offset(y = metrics.dp(PODCAST_LIST_ROWS_TOP + index * PODCAST_NEW_ROW_HEIGHT)),
            )
        }
    }
}

@Composable
private fun NewEpisodeRow(
    row: NewRow,
    today: LocalDate,
    look: HomeLook,
    metrics: HomeBMetrics,
    onPlay: () -> Unit,
    modifier: Modifier,
) {
    val word = dayWord(row.day, today)
    val detail = episodeDetail(row.episode, word?.let { dayWordText(it) })
    val title = row.episode.song.title
    val description = stringResource(Res.string.metroloop_podcast_row_desc, title, detail)
    val source = remember { MutableInteractionSource() }
    val press by rememberPressScale(source)
    val fontScale = LocalDensity.current.fontScale
    val shadow = homeBShadow(look)
    Row(
        modifier
            .fillMaxWidth()
            .height(metrics.dp(PODCAST_NEW_ROW_HEIGHT))
            .graphicsLayer {
                scaleX = press
                scaleY = press
            }.semantics { contentDescription = description }
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onPlay)
            .padding(horizontal = metrics.dp(ROW_SIDE), vertical = metrics.dp(ROW_PAD_Y)),
        horizontalArrangement = Arrangement.spacedBy(metrics.dp(ROW_GAP)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(metrics.dp(NUMBER_WIDTH)).clearAndSetSemantics { }) {
            val number =
                row.day
                    ?.takeIf { row.showsDay }
                    ?.dayNumber()
                    ?.toString()
            if (number != null) {
                val sp =
                    rememberFittedSp(
                        number,
                        46f,
                        26f,
                        metrics.px(NUMBER_WIDTH),
                        metrics.px(PODCAST_NEW_ROW_HEIGHT - 2 * ROW_PAD_Y),
                        1,
                        1f,
                        -0.06f,
                    )
                Text(
                    text = number,
                    color = look.ink,
                    fontFamily = homeFontFamily(),
                    fontWeight = FontWeight.Bold,
                    fontSize = sp.sp,
                    letterSpacing = (-0.06).em,
                    lineHeight = sp.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Column(Modifier.weight(1f).clearAndSetSemantics { }) {
            if (detail.isNotEmpty()) {
                Text(
                    text = detail,
                    color = look.inkSoft,
                    fontFamily = homeFontFamily(),
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    lineHeight = (12f * 1.4f).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = title,
                color = look.ink,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                letterSpacing = (-0.025).em,
                lineHeight = (17f * 1.18f).sp,
                // Two lines fit the 76 row only at normal text size; larger text takes one so nothing is cut.
                maxLines = if (fontScale > 1.15f) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AsyncImage(
            url = row.episode.song.displayThumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .size(metrics.dp(COVER))
                    .shadow(10.dp, CoverShape, clip = false, ambientColor = shadow, spotColor = shadow)
                    .clip(CoverShape),
        )
    }
}
