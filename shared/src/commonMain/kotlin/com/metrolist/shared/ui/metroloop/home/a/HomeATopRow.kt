/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: style A's top row (measurements section 2): the Music/Podcasts switch with a round heart (or Saved episodes) after
 * it, or without the switch a pill that carries its name, and the account picture at the right edge.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_home_liked_music
import com.metrolist.shared.generated.resources.metroloop_home_side_music
import com.metrolist.shared.generated.resources.metroloop_home_side_podcasts
import com.metrolist.shared.generated.resources.metroloop_podcast_saved
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.side.HomeSide
import org.jetbrains.compose.resources.stringResource

/**
 * The heart and Saved episodes circle: the same purple to pink in every theme (measurements section 2), so it is not a
 * HomeLook colour. The glyph on it is white in every theme too.
 */
private val ActionGradientTop = Color(0xFF8F6DF2)
private val ActionGradientBottom = Color(0xFFF25FA8)
private val OnActionGradient = Color.White
private val ActionGradient = Brush.verticalGradient(listOf(ActionGradientTop, ActionGradientBottom))

/** What the top row does when tapped. */
class HomeATopRowActions(
    val selectSide: (HomeSide) -> Unit,
    val openLiked: () -> Unit,
    val openSaved: () -> Unit,
)

/** The switch's and the account circle's background: 8% of the ink on a light page, 11% on a dark one. */
internal fun HomeLook.topRowFill(): Color = ink.copy(alpha = if (isDark) 0.11f else 0.08f)

/**
 * The row, placed at the top of its parent (which is the page's top row layer: it is moved as a whole by the page).
 * Items are 50 tall and start at design y 43.
 */
@Composable
fun HomeATopRowView(
    row: HomeATopRow,
    look: HomeLook,
    metrics: HomeAMetrics,
    actions: HomeATopRowActions,
    accountButton: @Composable (Modifier) -> Unit,
) {
    Row(
        Modifier
            .offset(y = metrics.dp(HOME_A_TOP_ROW_ITEM_TOP))
            .fillMaxWidth()
            .height(metrics.dp(HOME_A_TOP_ROW_ITEM_HEIGHT))
            .padding(horizontal = metrics.dp(HOME_A_SIDE_PADDING)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val itemHeight = metrics.dp(HOME_A_TOP_ROW_ITEM_HEIGHT)
        if (row.switchShown) {
            SideSwitch(row.side, look, metrics, actions.selectSide, Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(metrics.dp(10f)))
            ActionCircle(row.action, itemHeight, actions)
        } else {
            ActionPill(row.action, look, itemHeight, metrics, actions, Modifier.weight(1f, fill = false))
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(maxOf(48.dp, metrics.dp(38f)))) { accountButton(Modifier.size(maxOf(48.dp, metrics.dp(38f)))) }
    }
}

@Composable
private fun SideSwitch(
    side: HomeSide,
    look: HomeLook,
    metrics: HomeAMetrics,
    onSelect: (HomeSide) -> Unit,
    modifier: Modifier,
) {
    // The pill is 50 design units tall; its halves are 48 dp, so the padding above and below them is what is left of that.
    val verticalPad = maxOf(0.dp, (metrics.dp(HOME_A_TOP_ROW_ITEM_HEIGHT) - TOUCH_TARGET) / 2)
    Row(
        modifier
            .clip(CircleShape)
            .background(look.topRowFill())
            .padding(horizontal = metrics.dp(4f), vertical = verticalPad),
        horizontalArrangement = Arrangement.spacedBy(metrics.dp(4f)),
    ) {
        SwitchButton(stringResource(Res.string.metroloop_home_side_music), side == HomeSide.MUSIC, look, metrics) {
            onSelect(HomeSide.MUSIC)
        }
        SwitchButton(stringResource(Res.string.metroloop_home_side_podcasts), side == HomeSide.PODCASTS, look, metrics) {
            onSelect(HomeSide.PODCASTS)
        }
    }
}

/** One half of the switch: 42 tall, 15 sp bold; the chosen one is filled with the lettering colour. */
@Composable
private fun SwitchButton(
    text: String,
    selected: Boolean,
    look: HomeLook,
    metrics: HomeAMetrics,
    onClick: () -> Unit,
) {
    // The drawn half is 42 tall (as measured) inside a 48 dp box, so the whole 48 is the touch area.
    Box(
        Modifier
            .height(TOUCH_TARGET)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .height(metrics.dp(42f))
                .clip(CircleShape)
                .background(if (selected) look.accent else Color.Transparent)
                .padding(horizontal = metrics.dp(17f)),
            contentAlignment = Alignment.Center,
        ) {
            SwitchLabel(text, selected, look)
        }
    }
}

@Composable
private fun SwitchLabel(
    text: String,
    selected: Boolean,
    look: HomeLook,
) {
    Text(
        text,
        color = if (selected) look.onAccent else look.ink,
        fontFamily = homeFontFamily(),
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        maxLines = 1,
        overflow = TextOverflow.Clip,
    )
}

private val TOUCH_TARGET = 48.dp

/** The round 50 dp heart or Saved episodes button that follows the switch. */
@Composable
private fun ActionCircle(
    action: HomeATopAction,
    size: Dp,
    actions: HomeATopRowActions,
) {
    val label = actionLabel(action)
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(ActionGradient)
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = { actionClick(action, actions) }),
        contentAlignment = Alignment.Center,
    ) {
        ActionGlyph(action, size * 0.48f)
    }
}

/** The pill used without the switch: a 36 dp gradient circle with the glyph, then the name. */
@Composable
private fun ActionPill(
    action: HomeATopAction,
    look: HomeLook,
    height: Dp,
    metrics: HomeAMetrics,
    actions: HomeATopRowActions,
    modifier: Modifier,
) {
    val label = actionLabel(action)
    Row(
        modifier
            .height(height)
            .clip(CircleShape)
            .background(look.topRowFill())
            .clickable(role = Role.Button, onClick = { actionClick(action, actions) })
            .padding(start = metrics.dp(8f), end = metrics.dp(20f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(metrics.dp(36f)).clip(CircleShape).background(ActionGradient), contentAlignment = Alignment.Center) {
            ActionGlyph(action, metrics.dp(19f))
        }
        Text(
            label,
            modifier = Modifier.padding(start = metrics.dp(10f)),
            color = look.ink,
            fontFamily = homeFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun actionLabel(action: HomeATopAction): String =
    stringResource(if (action == HomeATopAction.SAVED) Res.string.metroloop_podcast_saved else Res.string.metroloop_home_liked_music)

private fun actionClick(
    action: HomeATopAction,
    actions: HomeATopRowActions,
) = if (action == HomeATopAction.SAVED) actions.openSaved() else actions.openLiked()

@Composable
private fun ActionGlyph(
    action: HomeATopAction,
    size: Dp,
) {
    if (action == HomeATopAction.LIKED) {
        Icon(MetrolistIcons.Filled.Favorite, contentDescription = null, tint = OnActionGradient, modifier = Modifier.size(size))
    } else {
        Canvas(Modifier.size(size)) {
            val k = this.size.width / 24f
            val path =
                Path().apply {
                    moveTo(6f * k, 2f * k)
                    lineTo(18f * k, 2f * k)
                    lineTo(19f * k, 3f * k)
                    lineTo(19f * k, 22f * k)
                    lineTo(12f * k, 18.5f * k)
                    lineTo(5f * k, 22f * k)
                    lineTo(5f * k, 3f * k)
                    close()
                }
            drawPath(path, OnActionGradient)
        }
    }
}
