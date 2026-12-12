/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T57: "Carry on" in style B's podcast side (measurements section 3): the big "Podcasts" title, the dial card with the
 * minutes left, the episode card with its red play button, and up to two cubes below; a tap on a cube swaps it in.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Size
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_home_side_podcasts
import com.metrolist.shared.generated.resources.metroloop_podcast_dial_desc
import com.metrolist.shared.generated.resources.metroloop_podcast_dial_label
import com.metrolist.shared.generated.resources.metroloop_podcast_play
import com.metrolist.shared.generated.resources.metroloop_podcast_swap
import com.metrolist.shared.generated.resources.metroloop_podcast_tip
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.settings.HomeCubeSides
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.podcasts.Episode
import com.metrolist.shared.ui.metroloop.home.podcasts.leftMs
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val CardShape = RoundedCornerShape(2.dp)
internal val DarkInk = Color(0xFFF1F1EF)
internal val DarkInkSoft = Color(0x9CF1F1EF)
private val TickLit = Color(0xFFF3F3F1)
private val TickOff = Color(0x4DFFFFFF)

// The dial's own drawing space (an svg of 220 x 250 in a panel of 212 x 250).
private const val DIAL_PANEL_WIDTH = 212f
private const val DIAL_VIEW_WIDTH = 220f
private const val DIAL_VIEW_HEIGHT = 250f
private const val DIAL_CENTRE_X = 110f
private const val DIAL_CENTRE_Y = 125f
private const val DIAL_OUTER = 97f
private const val DIAL_INNER_FIFTH = 82f
private const val DIAL_INNER = 88f
private const val DIAL_NUMBER_TOP = 92f
private const val DIAL_NUMBER_SP = 74f
private const val DIAL_LABEL_TOP = 164f
private const val DIAL_INNER_WIDTH = 140f

private const val CARD_PAD_TOP = 15f
private const val CARD_PAD_X = 16f
private const val CARD_COVER = 96f
private const val CARD_NAME_BOTTOM = 13f
private const val CARD_NAME_WIDTH = 80f
private const val CARD_TITLE_SP = 26f

private const val CUBE_FRONT_SIZE = 66f * 1.1152f // the 66 cube's front face, drawn 93 forward, at its own scale
private const val CUBE_CENTRE_Y = 598.2f
private const val CUBE_LEFT_X = 107.9f
private const val CUBE_RIGHT_X = 277.4f
private const val CUBE_TILT_X = -8f
private const val CUBE_TURN = 24f
private const val CUBE_AREA_WIDTH = 160f
private const val CUBE_AREA_HEIGHT = 170f
private const val CUBE_TAP_SIZE = 100f
private const val CUBE_FLOOR_Y = 652.5f
private const val CUBE_FLOOR_RADIUS = 51f

@Composable
fun PodcastCarryOn(
    episodes: List<Episode>,
    look: HomeLook,
    metrics: HomeBMetrics,
    sceneTop: Float,
    scroll: () -> Float,
    actions: HomeBPodcastActions,
    cubeSides: HomeCubeSides,
) {
    if (episodes.isEmpty()) return
    val animationsOn = LocalHomeBAnimations.current
    // A tap on a cube swaps it with the leading episode, with no transition (as the mockup does).
    // Only the ids are remembered; the episodes are read fresh so time left and position are never stale.
    val topIds = carryIds(episodes)
    var order by remember(topIds) { mutableStateOf(topIds) }
    val shown = resolveCarry(episodes, order)
    val lead = shown.first()
    val cubes = shown.drop(1)

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .podcastSceneTilt(sceneTop, PODCAST_CARRY_HEIGHT, scroll, animationsOn, metrics),
        ) {
            CarryTitle(look, metrics)
            CarryDial(lead, look, metrics)
            CarryCard(lead, look, metrics)
            CarryPlay(lead, look, metrics, actions)
            cubes.forEachIndexed { index, episode ->
                val left = index == 0
                PodcastCube(
                    episode = episode,
                    centreX = if (left) CUBE_LEFT_X else CUBE_RIGHT_X,
                    turn = if (left) CUBE_TURN else -CUBE_TURN,
                    look = look,
                    sides = cubeSides,
                    metrics = metrics,
                    onClick = { order = swapLead(order, index + 1) },
                )
            }
        }
        if (cubes.isNotEmpty()) {
            Text(
                text = stringResource(Res.string.metroloop_podcast_tip),
                color = look.inkSoft,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .offset(y = metrics.dp(CARRY_TIP_TOP))
                        .fillMaxWidth()
                        .padding(horizontal = metrics.dp(20f)),
            )
        }
    }
}

@Composable
private fun CarryTitle(
    look: HomeLook,
    metrics: HomeBMetrics,
) {
    val text = stringResource(Res.string.metroloop_home_side_podcasts)
    val sp = rememberFittedSp(text, 60f, 30f, metrics.px(CARRY_TITLE.width), metrics.px(CARRY_TITLE.height * 1.6f), 1, 0.9f, -0.06f)
    Box(Modifier.podcastDepth(CARRY_TITLE, CARRY_ORIGIN_Y, metrics).zIndex(CARRY_TITLE.z)) {
        Text(
            text = text,
            color = look.ink,
            fontFamily = homeFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = sp.sp,
            letterSpacing = (-0.06).em,
            lineHeight = (sp * 0.9f).sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
private fun CarryDial(
    episode: Episode,
    look: HomeLook,
    metrics: HomeBMetrics,
) {
    val left = episode.leftMs
    val lit = ticksLit(left)
    val number = dialNumber(left)
    val label = stringResource(Res.string.metroloop_podcast_dial_label)
    val description = number?.let { stringResource(Res.string.metroloop_podcast_dial_desc, it) }
    val fitted =
        rememberFittedSp(
            text = number ?: "0",
            maxSp = DIAL_NUMBER_SP,
            minSp = 30f,
            widthPx = metrics.px(DIAL_INNER_WIDTH),
            heightPx = metrics.px(DIAL_LABEL_TOP - DIAL_NUMBER_TOP + 4f),
            maxLines = 1,
            lineHeightFactor = 1f,
            letterSpacingEm = -0.06f,
        )
    Box(
        Modifier
            .podcastDepth(CARRY_DIAL, CARRY_ORIGIN_Y, metrics)
            .zIndex(CARRY_DIAL.z)
            .homeBPanel(look, dark = true, highlight = true)
            .semantics(mergeDescendants = true) { if (description != null) contentDescription = description },
    ) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            val scale = minOf(size.width / DIAL_VIEW_WIDTH, size.height / DIAL_VIEW_HEIGHT)
            val originX = (size.width - DIAL_VIEW_WIDTH * scale) / 2f
            val originY = (size.height - DIAL_VIEW_HEIGHT * scale) / 2f
            for (i in 0 until 60) {
                val angle = i * PI.toFloat() / 30f
                val dx = sin(angle)
                val dy = -cos(angle)
                val inner = if (i % 5 == 0) DIAL_INNER_FIFTH else DIAL_INNER
                val on = i < lit
                drawLine(
                    color = if (on) TickLit else TickOff,
                    start = Offset(originX + (DIAL_CENTRE_X + dx * inner) * scale, originY + (DIAL_CENTRE_Y + dy * inner) * scale),
                    end = Offset(originX + (DIAL_CENTRE_X + dx * DIAL_OUTER) * scale, originY + (DIAL_CENTRE_Y + dy * DIAL_OUTER) * scale),
                    strokeWidth = (if (on) 3f else 1.5f) * scale,
                    cap = StrokeCap.Butt,
                )
            }
        }
        if (number != null) {
            Text(
                text = number,
                color = DarkInk,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Bold,
                fontSize = fitted.sp,
                letterSpacing = (-0.06).em,
                lineHeight = fitted.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.offset(y = metrics.dp(DIAL_NUMBER_TOP)).fillMaxWidth().clearAndSetSemantics { },
            )
            Text(
                text = label,
                color = DarkInkSoft,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Medium,
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.offset(y = metrics.dp(DIAL_LABEL_TOP)).fillMaxWidth().clearAndSetSemantics { },
            )
        }
    }
}

@Composable
private fun CarryCard(
    episode: Episode,
    look: HomeLook,
    metrics: HomeBMetrics,
) {
    val title = episode.song.title
    val titleWidth = CARRY_EPISODE.width - 2 * CARD_PAD_X
    val titleHeight = CARRY_EPISODE.height - CARD_COVER - CARD_PAD_TOP - 4f
    val sp = rememberFittedSp(title, CARD_TITLE_SP, 16f, metrics.px(titleWidth), metrics.px(titleHeight), 3, 0.92f, -0.05f)
    Box(
        Modifier
            .podcastDepth(CARRY_EPISODE, CARRY_ORIGIN_Y, metrics)
            .zIndex(CARRY_EPISODE.z)
            .homeBPanel(look)
            .semantics(mergeDescendants = true) {},
    ) {
        Box(Modifier.fillMaxSize().clip(CardShape)) {
            AsyncImage(
                url = episode.song.displayThumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.align(Alignment.BottomEnd).size(metrics.dp(CARD_COVER)),
            )
            Text(
                text = title,
                color = PodcastInk,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Bold,
                fontSize = sp.sp,
                letterSpacing = (-0.05).em,
                lineHeight = (sp * 0.92f).sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .align(
                            Alignment.TopStart,
                        ).padding(start = metrics.dp(CARD_PAD_X), top = metrics.dp(CARD_PAD_TOP), end = metrics.dp(CARD_PAD_X)),
            )
            Text(
                text = episode.showName(),
                color = PodcastInkSoft,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Medium,
                fontSize = 11.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = metrics.dp(CARD_PAD_X), bottom = metrics.dp(CARD_NAME_BOTTOM))
                        .widthIn(max = metrics.dp(CARD_NAME_WIDTH)),
            )
        }
    }
}

/** The ink on the light panels (--pink): the panels are light in every theme. */
internal val PodcastInk = Color(0xFF141517)
internal val PodcastInkSoft = Color(0x99141517)

@Composable
private fun CarryPlay(
    episode: Episode,
    look: HomeLook,
    metrics: HomeBMetrics,
    actions: HomeBPodcastActions,
) {
    PodcastPlayButton(episode, CARRY_PLAY, CARRY_ORIGIN_Y, look, metrics, actions)
}

/** The red play button: it plays [episode] (one-item queue, resuming where the owner stopped) and opens the player. */
@Composable
internal fun PodcastPlayButton(
    episode: Episode,
    place: Place,
    originY: Float,
    look: HomeLook,
    metrics: HomeBMetrics,
    actions: HomeBPodcastActions,
) {
    val description = stringResource(Res.string.metroloop_podcast_play, episode.song.title)
    Box(
        Modifier
            .podcastDepth(place, originY, metrics)
            .zIndex(place.z)
            .homeBPanel(look, fill = look.accent)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = { actions.play(episode.song) }),
        contentAlignment = Alignment.Center,
    ) {
        Icon(MetrolistIcons.Filled.PlayArrow, contentDescription = null, tint = look.onAccent, modifier = Modifier.size(50.dp))
    }
}

/** One cube: the front of [episode]'s cover with its sides, turned by [turn] degrees, and its floor shadow. */
@Composable
private fun PodcastCube(
    episode: Episode,
    centreX: Float,
    turn: Float,
    look: HomeLook,
    sides: HomeCubeSides,
    metrics: HomeBMetrics,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val ppu = density.density * metrics.scale
    val context = LocalPlatformContext.current
    val url = episode.song.displayThumbnailUrl
    val frontPx = (CUBE_FRONT_SIZE * ppu).roundToInt().coerceAtLeast(1)
    val request =
        remember(url, frontPx) {
            ImageRequest
                .Builder(context)
                .data(url)
                .size(Size(frontPx, frontPx))
                .build()
        }
    val painter = rememberAsyncImagePainter(request)
    val colour = if (sides == HomeCubeSides.COVER_ART) look.panelDark else rememberCoverColour(url, look.panelDark)
    val scratch = remember { CubeScratch() }
    val shadow = homeBShadow(look)
    val tools = remember(ppu, shadow) { CubeTools(ppu / 3f, shadow) }
    val description = stringResource(Res.string.metroloop_podcast_swap, episode.song.title)
    Box(
        Modifier
            .offset(x = metrics.dp(centreX - CUBE_AREA_WIDTH / 2f), y = metrics.dp(CUBE_CENTRE_Y - CUBE_AREA_HEIGHT / 2f))
            .size(width = metrics.dp(CUBE_AREA_WIDTH), height = metrics.dp(CUBE_AREA_HEIGHT))
            .zIndex(CARRY_CUBE_Z),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCubeFloor(
                tools = tools,
                amount = 1f,
                centreX = size.width / 2f,
                centreY = size.height / 2f + (CUBE_FLOOR_Y - CUBE_CENTRE_Y) * ppu,
                radius = CUBE_FLOOR_RADIUS * ppu,
            )
            cubeFacesInto(scratch, CUBE_FRONT_SIZE * ppu, CUBE_TILT_X, turn, PODCAST_PERSPECTIVE * ppu, sides)
            drawCube(scratch, tools, sides, painter, colour, 1f)
        }
        // Only the cube itself is the button, not the room around it that holds the floor shadow.
        Box(
            Modifier
                .align(Alignment.Center)
                .size(metrics.dp(CUBE_TAP_SIZE))
                .semantics { contentDescription = description }
                .clickable(role = Role.Button, onClick = onClick),
        )
    }
}
