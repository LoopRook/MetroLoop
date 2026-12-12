/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T51: "Three for today" in style B: heading plus three overlapping depth panels that tilt with page scroll.
 * Taps follow design doc section 3.3 (albums open their album page, songs play, artists open); long press opens the
 * app's bottom sheet menu with "Not today".
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_homeb_today_panel_desc
import com.metrolist.shared.generated.resources.metroloop_picks_not_today
import com.metrolist.shared.generated.resources.metroloop_picks_today
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.model.toSongItem
import com.metrolist.shared.ui.components.ModalBottomSheet
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.components.rememberModalSheetState
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.menu.MediaMenuModel
import com.metrolist.shared.ui.menu.MediaMenuSheetContent
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.picks.PickKind
import com.metrolist.shared.ui.metroloop.home.picks.TodayPick
import com.metrolist.shared.ui.metroloop.home.picks.describe
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.navigation.Navigator
import com.metrolist.shared.ui.navigation.Screen
import org.jetbrains.compose.resources.stringResource

private const val TODAY_SCENE_HEIGHT = 590f
private const val TODAY_PERSPECTIVE = 900f
private const val ANDROID_CAMERA_UNIT = 72f

// Zero-tilt projection of CSS (left: 4, top: 8, translateZ: -40) with perspective 900 at origin (196, 247.8).
private const val HEADING_X = 12.2f
private const val HEADING_Y = 18.2f
private const val PANEL_PAD_TOP = 15f
private const val PANEL_PAD_X = 16f
private const val PANEL_NEAR_PAD_START = 40f
private const val PANEL_BACK_LABEL_BOTTOM = 13f
private const val PANEL_BACK_PIC_GAP = 8f
private const val DETAIL_GAP_NEAR = 9f
private const val DETAIL_GAP_DEEPER = 10f
private const val TEXT_PIC_CLEARANCE = 4f
private const val TITLE_STEP_SP = 1f
private const val TITLE_LINE_HEIGHT_FACTOR = 0.92f
private const val DETAIL_MAX_LINES = 3

private val PanelClipShape = RoundedCornerShape(2.dp)
private val PanelInk = Color(0xFF141517)
private val PanelInkSoft = Color(0x99141517)
private val DarkPanelInk = Color(0xFFF1F1EF)
private val DarkPanelInkSoft = Color(0x9CF1F1EF)

@Composable
fun HomeBToday(
    state: HomePicksState,
    look: HomeLook,
    metrics: HomeBMetrics,
    sceneTop: Float,
    scroll: () -> Float,
    actions: HomeBActions,
) {
    if (state.today.isEmpty()) return
    val spots = remember(state.today) { todayPanels(state.today) }
    if (spots.isEmpty()) return
    val picksByKind = remember(state.today) { state.today.associateBy { it.kind } }
    val animationsOn = LocalHomeBAnimations.current
    val navigator = LocalNavigator.current
    var menuPick by remember { mutableStateOf<TodayPick?>(null) }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                rotationX = sceneTiltX(sceneTop, TODAY_SCENE_HEIGHT, scroll(), animationsOn)
                cameraDistance = (TODAY_PERSPECTIVE / ANDROID_CAMERA_UNIT) * metrics.scale * density
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            },
    ) {
        Text(
            text = stringResource(Res.string.metroloop_picks_today),
            color = look.ink,
            fontFamily = homeFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            letterSpacing = (-0.04).em,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .offset(x = metrics.dp(HEADING_X), y = metrics.dp(HEADING_Y))
                    .padding(end = metrics.dp(PANEL_PAD_X))
                    .semantics { heading() },
        )

        for (spot in spots) {
            val pick = picksByKind[spot.kind] ?: continue
            TodayPanelCard(
                spot = spot,
                pick = pick,
                look = look,
                metrics = metrics,
                onTap = { handleTodayTap(pick, actions, navigator) },
                onLongPress = { menuPick = pick },
                onNotToday = { actions.notToday(pick.kind) },
            )
        }
    }

    menuPick?.let { pick ->
        TodayNotTodaySheet(
            pick = pick,
            onNotToday = {
                menuPick = null
                actions.notToday(pick.kind)
            },
            onDismiss = { menuPick = null },
        )
    }
}

@Composable
private fun TodayPanelCard(
    spot: PanelSpot,
    pick: TodayPick,
    look: HomeLook,
    metrics: HomeBMetrics,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onNotToday: () -> Unit,
) {
    val reason = pick.reason.describe()
    val notTodayLabel = stringResource(Res.string.metroloop_picks_not_today)
    val panelDesc = stringResource(Res.string.metroloop_homeb_today_panel_desc, pick.item.title, reason)
    val fontFamily = homeFontFamily()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val titleColor = if (spot.dark) DarkPanelInk else PanelInk
    val detailColor = if (spot.dark) DarkPanelInkSoft else PanelInkSoft
    val padStart = if (spot.kind == PickKind.SOMEWHERE_NEAR) PANEL_NEAR_PAD_START else PANEL_PAD_X
    val detailStyle =
        remember(fontFamily, detailColor) {
            TextStyle(
                color = detailColor,
                fontFamily = fontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 11.5.sp,
                lineHeight = (11.5f * 1.35f).sp,
            )
        }

    val titleMaxWidthPx = with(density) { metrics.dp(spot.w - padStart - PANEL_PAD_X).roundToPx().coerceAtLeast(1) }
    val detailWidthPx =
        with(density) {
            val widthDesign =
                if (spot.kind == PickKind.COME_BACK) {
                    spot.w - PANEL_PAD_X - spot.picture - PANEL_BACK_PIC_GAP
                } else {
                    spot.w - padStart - PANEL_PAD_X
                }
            metrics.dp(widthDesign).roundToPx().coerceAtLeast(1)
        }

    val fittedTitle =
        remember(pick.item.title, reason, spot, titleMaxWidthPx, detailWidthPx, density.density, density.fontScale, fontFamily) {
            val detailHeightPx =
                textMeasurer
                    .measure(
                        text = reason,
                        style = detailStyle,
                        maxLines = DETAIL_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(maxWidth = detailWidthPx),
                    ).size.height
            val availableTitleHeightPx =
                with(density) {
                    if (spot.kind == PickKind.COME_BACK) {
                        val bottomBandPx =
                            maxOf(
                                metrics.dp(spot.picture).roundToPx(),
                                detailHeightPx + metrics.dp(PANEL_BACK_LABEL_BOTTOM).roundToPx(),
                            )
                        metrics.dp(spot.h - PANEL_PAD_TOP - TEXT_PIC_CLEARANCE).roundToPx() - bottomBandPx
                    } else {
                        val gap = if (spot.kind == PickKind.SOMEWHERE_NEAR) DETAIL_GAP_NEAR else DETAIL_GAP_DEEPER
                        metrics.dp(spot.h - spot.picture - PANEL_PAD_TOP - gap - TEXT_PIC_CLEARANCE).roundToPx() - detailHeightPx
                    }
                }.coerceAtLeast(0).toFloat()
            val oneLineFloorPx = with(density) { (PANEL_TITLE_MIN_SP * TITLE_LINE_HEIGHT_FACTOR).sp.toPx() }

            fitTitleForBudget(
                maxSp = spot.titleSp,
                minSp = PANEL_TITLE_MIN_SP,
                stepSp = TITLE_STEP_SP,
                maxLines = PANEL_TITLE_MAX_LINES,
                availableHeight = availableTitleHeightPx,
                oneLineFloorHeight = oneLineFloorPx,
            ) { sp, maxLines ->
                val result =
                    textMeasurer.measure(
                        text = pick.item.title,
                        style =
                            TextStyle(
                                fontFamily = fontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = sp.sp,
                                letterSpacing = (-0.05).em,
                                lineHeight = (sp * TITLE_LINE_HEIGHT_FACTOR).sp,
                            ),
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(maxWidth = titleMaxWidthPx),
                    )
                TitleMeasure(height = result.size.height.toFloat(), overflow = result.hasVisualOverflow)
            }
        }

    val interactionSource = remember { MutableInteractionSource() }
    Box(
        Modifier
            .offset(x = metrics.dp(spot.x), y = metrics.dp(spot.y))
            .size(width = metrics.dp(spot.w), height = metrics.dp(spot.h))
            .homeBPanel(look, dark = spot.dark, highlight = true)
            .semantics(mergeDescendants = true) {
                contentDescription = panelDesc
                role = Role.Button
                customActions =
                    listOf(
                        CustomAccessibilityAction(notTodayLabel) {
                            onNotToday()
                            true
                        },
                    )
            }.combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onTap,
                onLongClick = onLongPress,
                onLongClickLabel = notTodayLabel,
            ),
    ) {
        Box(Modifier.fillMaxSize().clip(PanelClipShape)) {
            AsyncImage(
                url = pick.item.displayThumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.align(Alignment.BottomEnd).size(metrics.dp(spot.picture)),
            )

            if (spot.kind == PickKind.COME_BACK) {
                Text(
                    text = pick.item.title,
                    color = titleColor,
                    fontFamily = fontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = fittedTitle.sp.sp,
                    letterSpacing = (-0.05).em,
                    lineHeight = (fittedTitle.sp * TITLE_LINE_HEIGHT_FACTOR).sp,
                    maxLines = fittedTitle.maxLines,
                    overflow = if (fittedTitle.ellipsize) TextOverflow.Ellipsis else TextOverflow.Clip,
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(
                                start = metrics.dp(PANEL_PAD_X),
                                top = metrics.dp(PANEL_PAD_TOP),
                                end = metrics.dp(PANEL_PAD_X),
                            ),
                )
                Text(
                    text = reason,
                    style = detailStyle,
                    maxLines = DETAIL_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(
                                start = metrics.dp(PANEL_PAD_X),
                                bottom = metrics.dp(PANEL_BACK_LABEL_BOTTOM),
                                end = metrics.dp(spot.picture + PANEL_BACK_PIC_GAP),
                            ),
                )
            } else {
                val gap = if (spot.kind == PickKind.SOMEWHERE_NEAR) DETAIL_GAP_NEAR else DETAIL_GAP_DEEPER
                Column(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(
                            start = metrics.dp(padStart),
                            top = metrics.dp(PANEL_PAD_TOP),
                            end = metrics.dp(PANEL_PAD_X),
                        ),
                ) {
                    Text(
                        text = pick.item.title,
                        color = titleColor,
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = fittedTitle.sp.sp,
                        letterSpacing = (-0.05).em,
                        lineHeight = (fittedTitle.sp * TITLE_LINE_HEIGHT_FACTOR).sp,
                        maxLines = fittedTitle.maxLines,
                        overflow = if (fittedTitle.ellipsize) TextOverflow.Ellipsis else TextOverflow.Clip,
                    )
                    Spacer(Modifier.height(metrics.dp(gap)))
                    Text(
                        text = reason,
                        style = detailStyle,
                        maxLines = DETAIL_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodayNotTodaySheet(
    pick: TodayPick,
    onNotToday: () -> Unit,
    onDismiss: () -> Unit,
) {
    val reason = pick.reason.describe()
    val notTodayLabel = stringResource(Res.string.metroloop_picks_not_today)
    val model =
        MediaMenuModel(
            title = pick.item.title,
            subtitle = reason,
            thumbnail = pick.item.displayThumbnailUrl,
            artistId = (pick.item as? ArtistItem)?.id,
            actionGroups =
                listOf(
                    listOf(
                        PlayerMenuAction(
                            icon = MetrolistIcons.Filled.VisibilityOff,
                            title = notTodayLabel,
                            onClick = onNotToday,
                        ),
                    ),
                ),
        )
    ModalBottomSheet(
        sheetState = rememberModalSheetState(),
        onDismissRequest = onDismiss,
    ) {
        MediaMenuSheetContent(model)
    }
}

private fun handleTodayTap(
    pick: TodayPick,
    actions: HomeBActions,
    navigator: Navigator,
) {
    when (todayTap(pick)) {
        TodayTap.OPEN_ALBUM -> actions.openAlbum(pick.item.id)
        TodayTap.OPEN_ARTIST -> actions.openArtist(pick.item.id)
        TodayTap.PLAY_SONG -> pick.item.asSongItem()?.let { actions.playSongs(listOf(it), 0) }
        TodayTap.OPEN_PLAYLIST -> openPlaylist(pick.item, navigator)
    }
}

private fun openPlaylist(
    item: YTItem,
    navigator: Navigator,
) {
    if (item is PlaylistItem) {
        navigator.navigate(Screen.Playlist(id = item.id, thumbnailHint = item.thumbnail))
    }
}

private fun YTItem.asSongItem(): SongItem? =
    when (this) {
        is SongItem -> this
        is EpisodeItem -> toSongItem()
        else -> null
    }
