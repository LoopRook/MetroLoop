/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T50: the names wheel of the Names look. Rows snap to the middle; the row nearest the middle is the leader shown, and
 * the app is told only once the wheel has stopped.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import kotlinx.coroutines.flow.filter
import kotlin.math.abs
import kotlin.math.roundToInt

const val WHEEL_LEFT = 0f
const val WHEEL_TOP = 470f
const val WHEEL_WIDTH = 258f
const val WHEEL_HEIGHT = 206f
private const val ROW_HEIGHT = 46f
private const val ROW_PAD = 38f
private const val NAME_MAX_SP = 36f
private const val NAME_MIN_SP = 18f

/** The row of [state] nearest the middle, as a row number. */
internal fun LazyListState.nearestRow(
    rowPx: Float,
    count: Int,
): Int = (((firstVisibleItemIndex * rowPx) + firstVisibleItemScrollOffset) / rowPx).roundToInt().coerceIn(0, maxOf(0, count - 1))

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MixWheel(
    names: List<String>,
    look: HomeLook,
    metrics: HomeBMetrics,
    state: LazyListState,
    onNearest: (Int) -> Unit,
    onSettled: (Int) -> Unit,
    onTap: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val rowPx = with(density) { metrics.dp(ROW_HEIGHT).toPx() }
    val measurer = rememberTextMeasurer()
    val font = homeFontFamily()
    val maxTextPx = with(density) { metrics.dp(WHEEL_WIDTH - ROW_PAD - 8f).toPx() }.roundToInt()
    val nearest by remember(state, rowPx, names.size) { derivedStateOf { state.nearestRow(rowPx, names.size) } }
    LaunchedEffect(nearest) { onNearest(nearest) }
    LaunchedEffect(state, rowPx, names.size) {
        androidx.compose.runtime
            .snapshotFlow { state.isScrollInProgress }
            .filter { !it }
            .collect { onSettled(state.nearestRow(rowPx, names.size)) }
    }
    val fade =
        remember { Brush.verticalGradient(0f to Color.Transparent, 0.3f to Color.Black, 0.7f to Color.Black, 1f to Color.Transparent) }
    Box(
        modifier
            .width(metrics.dp(WHEEL_WIDTH))
            .height(metrics.dp(WHEEL_HEIGHT))
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(fade, blendMode = BlendMode.DstIn)
            },
    ) {
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(vertical = metrics.dp(80f)),
            flingBehavior = rememberSnapFlingBehavior(state),
        ) {
            itemsIndexed(names) { index, name ->
                val size =
                    remember(name, maxTextPx, rowPx, density.fontScale) {
                        fitTextSize(NAME_MAX_SP, NAME_MIN_SP, 2f) { sp ->
                            val style =
                                TextStyle(fontFamily = font, fontSize = sp.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.045).em)
                            val measured = measurer.measure(name, style, maxLines = 1, softWrap = false)
                            // It must fit across and inside its own row, so a tall text size never reaches the next row.
                            measured.size.width <= maxTextPx && measured.size.height <= rowPx
                        }
                    }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(metrics.dp(ROW_HEIGHT))
                        .graphicsLayer {
                            val d = abs(index - (state.firstVisibleItemIndex * rowPx + state.firstVisibleItemScrollOffset) / rowPx)
                            val s = wheelScale(d)
                            scaleX = s
                            scaleY = s
                            alpha = wheelAlpha(d)
                            transformOrigin = TransformOrigin(ROW_PAD / WHEEL_WIDTH, 0.5f)
                        }.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = { onTap(index) },
                        ),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        name,
                        modifier = Modifier.padding(start = metrics.dp(ROW_PAD)),
                        color = look.ink,
                        fontFamily = font,
                        fontWeight = FontWeight.Medium,
                        fontSize = size.sp,
                        letterSpacing = (-0.045).em,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
