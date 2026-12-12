/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T51: "New this week" in style B: giant sliding words behind a horizontal snapping card strip with two-speed parallax
 * and a light-under-finger glow on each cover. Tap the picture to play the album; tap the caption card to open it.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import com.metrolist.shared.generated.resources.metroloop_homeb_new_caption_desc
import com.metrolist.shared.generated.resources.metroloop_homeb_new_heading
import com.metrolist.shared.generated.resources.metroloop_homeb_new_open_album
import com.metrolist.shared.generated.resources.metroloop_homeb_new_play_album
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.picks.NewRelease
import com.metrolist.shared.ui.metroloop.home.picks.describe
import org.jetbrains.compose.resources.stringResource

private const val STRIP_TOP = 108f
private const val STRIP_PAD_START = 20f
private const val STRIP_PAD_END = 60f
private const val SLAB_WIDTH = 312f
private const val SLAB_HEIGHT = 350f
private const val SLAB_GAP = 26f
private const val STRIP_BOTTOM_BLEED = 22f
private const val SLAB_PIC_SIZE = 282f
private const val SLAB_IMAGE_WIDTH = 322f
private const val SLAB_IMAGE_SLACK = 20f
private const val CAP_WIDTH = 196f
private const val CAP_HEIGHT = 116f
private const val CAP_BOTTOM = 8f
private const val CAP_PAD_X = 15f
private const val CAP_PAD_TOP = 14f
private const val CAP_PAD_BOTTOM = 12f
private const val CAP_TITLE_MAX_SP = 25f
private const val CAP_TITLE_MIN_SP = 16f
private const val CAP_TITLE_STEP_SP = 1f
private const val CAP_TITLE_MAX_LINES = 2
private const val CAP_TITLE_LINE_HEIGHT_FACTOR = 0.98f
private const val CAP_REASON_MAX_LINES = 2
private const val CAP_TEXT_GAP = 4f
private const val LIT_RADIUS = 130f
private const val LIT_IN_MS = 80
private const val LIT_OUT_MS = 350
private const val LIT_MAX_ALPHA = 0x5C / 255f
private const val HORIZONTAL_CLIP_VERTICAL_BLEED = 1000f

private val SlabShape = RoundedCornerShape(2.dp)
private val CapTitleInk = Color(0xFF16171A)
private val CapReasonInk = Color(0x99141517)
private val CapShadow = Color(0xAA000000)

@Suppress("UNUSED_PARAMETER")
@Composable
fun HomeBNew(
    state: HomePicksState,
    look: HomeLook,
    metrics: HomeBMetrics,
    sceneTop: Float,
    scroll: () -> Float,
    actions: HomeBActions,
) {
    if (state.releases.isEmpty()) return

    val density = LocalDensity.current
    val pxPerUnit = density.density * metrics.scale
    val pitchPx = NEW_SLAB_PITCH * pxPerUnit
    val animationsOn = LocalHomeBAnimations.current
    val listState = rememberLazyListState()
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState, snapPosition = SnapPosition.Start)

    val rawHeading = stringResource(Res.string.metroloop_homeb_new_heading)
    val words = remember(rawHeading) { rawHeading.split(' ').filter { it.isNotEmpty() } }
    val headingText = remember(words) { words.joinToString(" ") }
    val wordCharStarts =
        remember(words) {
            buildList(words.size) {
                var pos = 0
                words.forEachIndexed { index, word ->
                    add(pos)
                    pos += word.length + if (index < words.lastIndex) 1 else 0
                }
            }
        }
    var wordStarts by remember(headingText, pxPerUnit) { mutableStateOf<List<Float>>(emptyList()) }

    val stripScroll: () -> Float = {
        (listState.firstVisibleItemIndex * pitchPx + listState.firstVisibleItemScrollOffset) / pxPerUnit
    }

    // Clip horizontally like CSS "overflow: visible; overflow-x: clip" so vertical shadows fall unobstructed.
    Box(
        Modifier
            .fillMaxSize()
            .drawWithContent {
                clipRect(
                    left = 0f,
                    top = -HORIZONTAL_CLIP_VERTICAL_BLEED,
                    right = size.width,
                    bottom = size.height + HORIZONTAL_CLIP_VERTICAL_BLEED,
                ) {
                    this@drawWithContent.drawContent()
                }
            },
    ) {
        Box(Modifier.padding(start = metrics.dp(STRIP_PAD_START))) {
            Text(
                text = headingText,
                color = look.ink,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Bold,
                fontSize = 72.sp,
                letterSpacing = (-0.065).em,
                lineHeight = (72f * 1.1f).sp,
                maxLines = 1,
                softWrap = false,
                onTextLayout = { result ->
                    wordStarts =
                        wordCharStarts.map { charIndex ->
                            result.getHorizontalPosition(charIndex, usePrimaryDirection = true) / pxPerUnit
                        }
                },
                modifier =
                    Modifier
                        .wrapContentWidth(unbounded = true, align = Alignment.Start)
                        .graphicsLayer {
                            translationX = giantOffset(stripScroll(), wordStarts) * pxPerUnit
                        }.semantics { heading() },
            )
        }

        LazyRow(
            state = listState,
            flingBehavior = flingBehavior,
            contentPadding = PaddingValues(start = metrics.dp(STRIP_PAD_START), end = metrics.dp(STRIP_PAD_END)),
            horizontalArrangement = Arrangement.spacedBy(metrics.dp(SLAB_GAP)),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = metrics.dp(STRIP_TOP))
                    .height(metrics.dp(SLAB_HEIGHT + STRIP_BOTTOM_BLEED)),
        ) {
            itemsIndexed(
                items = state.releases,
                key = { index, release -> "${release.album.id}_$index" },
            ) { index, release ->
                NewReleaseSlab(
                    release = release,
                    index = index,
                    look = look,
                    metrics = metrics,
                    pxPerUnit = pxPerUnit,
                    animationsOn = animationsOn,
                    stripScroll = stripScroll,
                    actions = actions,
                )
            }
        }
    }
}

@Composable
private fun NewReleaseSlab(
    release: NewRelease,
    index: Int,
    look: HomeLook,
    metrics: HomeBMetrics,
    pxPerUnit: Float,
    animationsOn: Boolean,
    stripScroll: () -> Float,
    actions: HomeBActions,
) {
    val reason = release.describe()
    val playLabel = stringResource(Res.string.metroloop_homeb_new_play_album, release.album.title)
    val openLabel = stringResource(Res.string.metroloop_homeb_new_open_album)
    val captionDesc = stringResource(Res.string.metroloop_homeb_new_caption_desc, release.album.title, reason)
    val shadowColor = homeBShadow(look)
    val fontFamily = homeFontFamily()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    var litActive by remember { mutableStateOf(false) }
    var litPosition by remember { mutableStateOf(Offset.Unspecified) }
    val litAlpha by animateFloatAsState(
        targetValue = if (litActive) 1f else 0f,
        animationSpec =
            when {
                !animationsOn -> snap()
                litActive -> tween(durationMillis = LIT_IN_MS)
                else -> tween(durationMillis = LIT_OUT_MS)
            },
        label = "slabLit",
    )

    val reasonStyle =
        remember(fontFamily) {
            TextStyle(
                color = CapReasonInk,
                fontFamily = fontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 11.5.sp,
                lineHeight = (11.5f * 1.3f).sp,
            )
        }
    val capInnerWidthPx = with(density) { metrics.dp(CAP_WIDTH - CAP_PAD_X * 2f).roundToPx().coerceAtLeast(1) }
    val fittedTitle =
        remember(release.album.title, reason, capInnerWidthPx, density.density, density.fontScale, fontFamily) {
            val reasonHeightPx =
                textMeasurer
                    .measure(
                        text = reason,
                        style = reasonStyle,
                        maxLines = CAP_REASON_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(maxWidth = capInnerWidthPx),
                    ).size.height
            val availableTitleHeightPx =
                with(density) {
                    metrics.dp(CAP_HEIGHT - CAP_PAD_TOP - CAP_PAD_BOTTOM - CAP_TEXT_GAP).roundToPx() - reasonHeightPx
                }.coerceAtLeast(0).toFloat()
            val oneLineFloorPx = with(density) { (CAP_TITLE_MIN_SP * CAP_TITLE_LINE_HEIGHT_FACTOR).sp.toPx() }

            fitTitleForBudget(
                maxSp = CAP_TITLE_MAX_SP,
                minSp = CAP_TITLE_MIN_SP,
                stepSp = CAP_TITLE_STEP_SP,
                maxLines = CAP_TITLE_MAX_LINES,
                availableHeight = availableTitleHeightPx,
                oneLineFloorHeight = oneLineFloorPx,
            ) { sp, maxLines ->
                val result =
                    textMeasurer.measure(
                        text = release.album.title,
                        style =
                            TextStyle(
                                fontFamily = fontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = sp.sp,
                                letterSpacing = (-0.045).em,
                                lineHeight = (sp * CAP_TITLE_LINE_HEIGHT_FACTOR).sp,
                            ),
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(maxWidth = capInnerWidthPx),
                    )
                TitleMeasure(height = result.size.height.toFloat(), overflow = result.hasVisualOverflow)
            }
        }

    Box(Modifier.size(width = metrics.dp(SLAB_WIDTH), height = metrics.dp(SLAB_HEIGHT))) {
        val picInteraction = remember { MutableInteractionSource() }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(metrics.dp(SLAB_PIC_SIZE))
                .shadow(elevation = 14.dp, shape = SlabShape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
                .clip(SlabShape)
                .semantics {
                    contentDescription = playLabel
                    role = Role.Button
                }.pointerInput(Unit) {
                    // Observe without consuming so horizontal strip drags, vertical page drags and taps stay untouched.
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val active = event.changes.firstOrNull { it.pressed }
                            if (active != null) {
                                litPosition = active.position
                                litActive = true
                            } else {
                                litActive = false
                            }
                        }
                    }
                }.clickable(
                    interactionSource = picInteraction,
                    indication = null,
                    onClickLabel = playLabel,
                    onClick = { actions.playAlbum(release.album) },
                ).drawWithContent {
                    drawContent()
                    if (litAlpha > 0f && litPosition != Offset.Unspecified) {
                        drawRect(
                            brush =
                                Brush.radialGradient(
                                    colors = listOf(Color.White.copy(alpha = LIT_MAX_ALPHA * litAlpha), Color.Transparent),
                                    center = litPosition,
                                    radius = LIT_RADIUS * pxPerUnit,
                                ),
                        )
                    }
                },
        ) {
            AsyncImage(
                url = release.album.displayThumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .requiredSize(width = metrics.dp(SLAB_IMAGE_WIDTH), height = metrics.dp(SLAB_PIC_SIZE))
                        .graphicsLayer {
                            val shift = slabPictureShift(index, stripScroll()).coerceIn(-SLAB_IMAGE_SLACK, SLAB_IMAGE_SLACK)
                            translationX = shift * pxPerUnit
                        },
            )
        }

        val capInteraction = remember { MutableInteractionSource() }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = metrics.dp(CAP_BOTTOM))
                .graphicsLayer {
                    translationX = slabCaptionShift(index, stripScroll()) * pxPerUnit
                }.size(width = metrics.dp(CAP_WIDTH), height = metrics.dp(CAP_HEIGHT))
                .shadow(elevation = 12.dp, shape = SlabShape, clip = false, ambientColor = CapShadow, spotColor = CapShadow)
                .background(look.panel, SlabShape)
                .clip(SlabShape)
                .semantics(mergeDescendants = true) {
                    contentDescription = captionDesc
                    role = Role.Button
                }.clickable(
                    interactionSource = capInteraction,
                    indication = null,
                    onClickLabel = openLabel,
                    onClick = { actions.openAlbum(release.album.id) },
                ),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(
                        start = metrics.dp(CAP_PAD_X),
                        top = metrics.dp(CAP_PAD_TOP),
                        end = metrics.dp(CAP_PAD_X),
                        bottom = metrics.dp(CAP_PAD_BOTTOM),
                    ),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = release.album.title,
                    color = CapTitleInk,
                    fontFamily = fontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = fittedTitle.sp.sp,
                    letterSpacing = (-0.045).em,
                    lineHeight = (fittedTitle.sp * CAP_TITLE_LINE_HEIGHT_FACTOR).sp,
                    maxLines = fittedTitle.maxLines,
                    overflow = if (fittedTitle.ellipsize) TextOverflow.Ellipsis else TextOverflow.Clip,
                )
                Text(
                    text = reason,
                    style = reasonStyle,
                    maxLines = CAP_REASON_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
