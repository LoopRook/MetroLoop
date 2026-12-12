/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T40: unified bottom bar drawing the material surface and navigation tabs while leaving room at its top for
 * Metrolist's mini player sheet. Sheet progress and height are read in layout/draw so dragging never recomposes.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import com.metrolist.shared.settings.HomeBarMaterial
import com.metrolist.shared.settings.HomeBarShape
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.ui.components.PlayerSheetMotion
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.navigation.AdaptiveNavigationItem
import com.metrolist.shared.ui.utils.nativeBlurCompat
import com.metrolist.shared.ui.utils.supportsNativeBlur
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * T58: the Podcasts/Music button beside the tabs on style B's bar. [label] is the short name under the icon (shown only
 * with tab names) and [description] is what a screen reader says.
 */
class HomeBarSideButton(
    val icon: ImageVector,
    val label: String,
    val description: String,
    val onClick: () -> Unit,
)

/** True when [MiniPlayer] is sitting inside [HomeBar] and should drop its own card background, border and shadow. */
val LocalInHomeBar: ProvidableCompositionLocal<Boolean> = compositionLocalOf { false }

/**
 * Room the folded bar's Home button takes from the start of the mini player, read in layout only. T42: the tab strip
 * folds away and leaves Home beside the player, so the player's width follows the same progress value.
 */
val LocalHomeBarHomeRoom: ProvidableCompositionLocal<() -> Dp> = compositionLocalOf { { 0.dp } }

/**
 * Paint and shape passed from the active home bar to [MiniPlayer] via composition local so the player sheet stays
 * outside [HomeLookTheme].
 */
data class HomeBarMiniPlayerStyle(
    val paint: HomeBarPaint,
    val shape: HomeBarShape,
)

/** Active home bar styling for [MiniPlayer], or null when the home bar is not active. */
val LocalHomeBarMiniPlayerStyle: ProvidableCompositionLocal<HomeBarMiniPlayerStyle?> = compositionLocalOf { null }

/**
 * Draws the unified home bottom bar: material background (including Mica's blurred cover + veil), bottom tabs with
 * icon above label, and empty room at the top for the mini player.
 *
 * [sheetValue] and [sheetProgress] are read only in layout and draw so dragging the player sheet never triggers
 * recomposition of the bar or scaffold. [tabsShown] is read in layout and draw too; composition only sees the threshold
 * that decides whether the tabs can be tapped or focused.
 *
 * [homeItem] is the Home tab when this page folds its tabs: the bar keeps a 48 dp button at its start that fades in as
 * they fold, so Home stays reachable with the player beside it or with nothing playing at all.
 *
 * Without [showNames] the tabs are icons only, and screen readers still get each name. [tabsHeight] must match.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> HomeBar(
    look: HomeLook,
    shape: HomeBarShape,
    material: HomeBarMaterial,
    paint: HomeBarPaint,
    coverUrl: String?,
    hasMusic: Boolean,
    miniPlayerHeight: Dp,
    tabsHeight: Dp,
    tabsShown: () -> Float,
    systemBottom: Dp,
    sheetValue: () -> Dp,
    sheetProgress: () -> Float,
    items: List<AdaptiveNavigationItem<T>>,
    selectedKey: T?,
    onSelect: (T) -> Unit,
    itemModifier: @Composable (T) -> Modifier,
    backdrop: LiveBackdrop? = null,
    homeItem: AdaptiveNavigationItem<T>? = null,
    showNames: Boolean = true,
    sideButton: HomeBarSideButton? = null, // MetroLoop: T58
    modifier: Modifier = Modifier,
) {
    val latestTabsShown = rememberUpdatedState(tabsShown)
    val tabsInteractive by remember { derivedStateOf { latestTabsShown.value() >= TABS_INTERACTIVE_THRESHOLD } }
    val barLayout =
        remember(shape, hasMusic, miniPlayerHeight, tabsHeight, systemBottom, homeItem) {
            homeBarLayout(
                shape = shape,
                hasMusic = hasMusic,
                miniPlayerHeight = miniPlayerHeight,
                tabsHeight = tabsHeight,
                tabsShown = 1f,
                systemBottom = systemBottom,
                homeButton = homeItem != null,
            )
        }
    if (barLayout.barHeight <= 0.dp) return

    val safeSystemBottom = systemBottom.coerceAtLeast(0.dp)
    val barShape =
        remember(shape) {
            when (shape) {
                HomeBarShape.FLOATING -> {
                    RoundedCornerShape(HomeBarFloatingCornerRadius)
                }

                HomeBarShape.EDGE -> {
                    RoundedCornerShape(
                        topStart = HomeBarEdgeTopCornerRadius,
                        topEnd = HomeBarEdgeTopCornerRadius,
                    )
                }
            }
        }
    val horizontalMargin = if (shape == HomeBarShape.FLOATING) HomeBarFloatingHorizontalMargin else 0.dp
    val outerBottomPadding = if (shape == HomeBarShape.FLOATING) safeSystemBottom + HomeBarFloatingBottomMargin else 0.dp
    val shadowColor = if (look.isDark) ShadowDarkColor else ShadowLightColor
    val activeTabColor = remember(look, paint, material) { homeBarActiveTabColor(look, paint, material) }
    val motionScheme = MaterialTheme.motionScheme
    val motion = remember(motionScheme) { PlayerSheetMotion(motionScheme) }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = horizontalMargin, end = horizontalMargin, bottom = outerBottomPadding)
                .graphicsLayer {
                    alpha = homeBarAlphaForProgress(sheetProgress(), motion::collapsedAlpha)
                }.layout { measurable, constraints ->
                    val currentHeightDp =
                        homeBarHeightForSheet(
                            shape = shape,
                            sheetValue = sheetValue(),
                            hasMusic = hasMusic,
                            miniPlayerHeight = miniPlayerHeight,
                            tabsHeight = tabsHeight,
                            tabsShown = tabsShown(),
                            systemBottom = systemBottom,
                            homeButton = homeItem != null,
                        )
                    val currentHeightPx = currentHeightDp.roundToPx().coerceAtLeast(0)
                    if (currentHeightPx <= 0) {
                        layout(constraints.maxWidth, 0) {}
                    } else {
                        val placeable =
                            measurable.measure(
                                constraints.copy(
                                    minHeight = currentHeightPx,
                                    maxHeight = currentHeightPx,
                                ),
                            )
                        layout(placeable.width, currentHeightPx) {
                            placeable.placeRelative(0, 0)
                        }
                    }
                },
    ) {
        // MetroLoop: T42 the material is full width while the tabs or the mini player are there and shrinks to the Home
        // button alone when a page with nothing playing folds them.
        val materialModifier =
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxHeight()
                .then(
                    if (hasMusic) {
                        Modifier.fillMaxWidth()
                    } else {
                        Modifier.layout { measurable, constraints ->
                            val shown = tabsShown().coerceIn(0f, 1f)
                            val narrowPx = HomeBarHomeButtonSize.roundToPx()
                            val homePx = narrowPx.coerceAtMost(constraints.maxWidth)
                            val widthPx =
                                (homePx + (constraints.maxWidth - homePx).coerceAtLeast(0) * shown)
                                    .roundToInt()
                                    .coerceIn(homePx, constraints.maxWidth)
                            val placeable = measurable.measure(constraints.copy(minWidth = widthPx, maxWidth = widthPx))
                            layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(0, 0) }
                        }
                    },
                ).then(
                    if (shape == HomeBarShape.FLOATING) {
                        Modifier.shadow(
                            elevation = if (look.isDark) 12.dp else 10.dp,
                            shape = barShape,
                            ambientColor = shadowColor,
                            spotColor = shadowColor,
                        )
                    } else {
                        Modifier
                    },
                ).clip(barShape)
                .drawBackdrop(backdrop, paint, pageColor = look.background)
                .background(paint.base)
        Box(modifier = materialModifier) {
            if (material == HomeBarMaterial.ACRYLIC && paint.liveBlur > 0.dp) {
                AcrylicGrain(Modifier.matchParentSize())
            }
            if (material == HomeBarMaterial.MICA && !coverUrl.isNullOrBlank()) {
                HomeBarMicaBackdrop(
                    coverUrl = coverUrl,
                    veilColor = homeBarMicaVeil(look),
                    modifier = Modifier.matchParentSize(),
                )
            }
        }

        if (homeItem != null) {
            val homeEnabled = !tabsInteractive
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(bottom = if (shape == HomeBarShape.EDGE) safeSystemBottom else 0.dp)
                        .size(
                            width = HomeBarHomeButtonSize,
                            height = if (hasMusic) maxOf(miniPlayerHeight, HomeBarHomeButtonSize) else HomeBarHomeButtonSize,
                        ).graphicsLayer { alpha = ((1f - tabsShown()) * 2f).coerceIn(0f, 1f) }
                        .focusProperties { canFocus = homeEnabled }
                        .then(if (homeEnabled) Modifier else Modifier.clearAndSetSemantics {})
                        .clickable(
                            enabled = homeEnabled,
                            role = Role.Button,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(bounded = false, color = paint.ink),
                            onClick = { onSelect(homeItem.key) },
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = homeItem.icon,
                    contentDescription = homeItem.label,
                    tint = paint.ink,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = if (shape == HomeBarShape.EDGE) safeSystemBottom else 0.dp)
                    .layout { measurable, constraints ->
                        val shown = tabsShown().coerceIn(0f, 1f)
                        val fullPx = tabsHeight.roundToPx().coerceAtLeast(0)
                        val visiblePx = (tabsHeight * shown).roundToPx().coerceIn(0, fullPx)
                        if (visiblePx <= 0) {
                            layout(constraints.maxWidth, 0) {}
                        } else {
                            val placeable =
                                measurable.measure(
                                    constraints.copy(
                                        minHeight = fullPx,
                                        maxHeight = fullPx,
                                    ),
                                )
                            layout(placeable.width, visiblePx) {
                                placeable.placeRelative(0, 0)
                            }
                        }
                    }.clipToBounds()
                    .graphicsLayer { alpha = tabsShown().coerceIn(0f, 1f) },
        ) {
            Row(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(tabsHeight)
                        .padding(top = if (showNames) 4.dp else 0.dp, bottom = if (showNames) 11.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    // MetroLoop: T58 the side button sits before the last tab (the mockup's third of four)
                    if (sideButton != null && index == items.size - 1) {
                        HomeBarSideButtonView(sideButton, paint, showNames, look, tabsInteractive)
                    }
                    val selected = item.key == selectedKey
                    val tint = if (selected) activeTabColor else paint.inkSoft
                    Column(
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 48.dp)
                                .then(itemModifier(item.key))
                                .focusProperties { canFocus = tabsInteractive }
                                .then(if (!tabsInteractive) Modifier.clearAndSetSemantics {} else Modifier)
                                .selectable(
                                    selected = selected,
                                    enabled = tabsInteractive,
                                    onClick = { onSelect(item.key) },
                                    role = Role.Tab,
                                    interactionSource = remember(item.key) { MutableInteractionSource() },
                                    indication = ripple(bounded = false, color = paint.ink),
                                ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = if (selected) item.selectedIcon else item.icon,
                            contentDescription = if (showNames) null else item.label,
                            tint = tint,
                            modifier = Modifier.size(25.dp),
                        )
                        if (!showNames) return@Column
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            color = tint,
                            fontSize = if (look.style == HomeStyle.HOME_B) 11.sp else 11.5.sp,
                            lineHeight = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.HomeBarSideButtonView(
    button: HomeBarSideButton,
    paint: HomeBarPaint,
    showNames: Boolean,
    look: HomeLook,
    enabled: Boolean,
) {
    val tint = paint.inkSoft
    Column(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .heightIn(min = 48.dp)
                .focusProperties { canFocus = enabled }
                .then(if (!enabled) Modifier.clearAndSetSemantics {} else Modifier)
                .semantics(mergeDescendants = true) { contentDescription = button.description }
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = false, color = paint.ink),
                    onClick = button.onClick,
                ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = button.icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(25.dp),
        )
        if (!showNames) return@Column
        Spacer(Modifier.height(2.dp))
        Text(
            text = button.label,
            color = tint,
            fontSize = if (look.style == HomeStyle.HOME_B) 11.sp else 11.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            // The button's description already says the name; the visible label must not be read a second time.
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/**
 * T42: the floating Home button a deep page keeps once the tabs are hidden entirely. It draws the bar's material as a
 * 48 dp pill and does what the Home tab does.
 */
@Composable
fun <T> FloatingHomeButton(
    item: AdaptiveNavigationItem<T>,
    look: HomeLook,
    shape: HomeBarShape,
    paint: HomeBarPaint,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val corner =
        remember(shape) {
            if (shape == HomeBarShape.EDGE) HomeBarEdgeTopCornerRadius else HomeBarFloatingCornerRadius
        }
    val shadowColor = if (look.isDark) ShadowDarkColor else ShadowLightColor
    Box(
        modifier =
            modifier
                .size(HomeBarHomeButtonSize)
                .shadow(8.dp, RoundedCornerShape(corner), ambientColor = shadowColor, spotColor = shadowColor)
                .clip(RoundedCornerShape(corner))
                .background(paint.base.compositeOver(look.background))
                .clickable(
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = false, color = paint.ink),
                    onClick = { onSelect(item.key) },
                ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = item.label,
            tint = paint.ink,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun HomeBarMicaBackdrop(
    coverUrl: String,
    veilColor: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalPlatformContext.current
    val density = LocalDensity.current
    val nativeBlur = supportsNativeBlur()
    val request =
        remember(coverUrl, context, nativeBlur) {
            val decodePx = if (nativeBlur) MICA_BLUR_DECODE_PX else MICA_FALLBACK_DECODE_PX
            val cacheTag = if (nativeBlur) "mica_blur_$decodePx" else "mica_fallback_$decodePx"
            ImageRequest
                .Builder(context)
                .data(coverUrl)
                .size(decodePx, decodePx)
                .memoryCacheKeyExtra("home_bar_mica", cacheTag)
                .build()
        }
    val painter = rememberAsyncImagePainter(model = request, contentScale = ContentScale.Crop)
    val saturationFilter =
        remember {
            ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(MICA_SATURATION) })
        }
    val blurRadiusPx = with(density) { MICA_BLUR_RADIUS.toPx() }
    Box(modifier = modifier.clipToBounds()) {
        Image(
            painter = painter,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = saturationFilter,
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = MICA_IMAGE_SCALE_X
                        scaleY = MICA_IMAGE_SCALE_Y
                    }.then(
                        if (nativeBlur) {
                            Modifier.nativeBlurCompat(blurRadiusPx)
                        } else {
                            Modifier
                        },
                    ),
        )
        Box(Modifier.fillMaxSize().background(veilColor))
    }
}

@Composable
private fun AcrylicGrain(modifier: Modifier = Modifier) {
    val tile = remember { grainTile() }
    val brush = remember(tile) { ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated)) }
    Box(
        modifier =
            modifier.fillMaxSize().drawBehind {
                drawRect(brush, alpha = ACRYLIC_GRAIN_ALPHA)
            },
    )
}

/**
 * One small tile, made once and repeated over the Acrylic bar at [ACRYLIC_GRAIN_ALPHA]. As in the picture's noise, every
 * speck is white and only its strength varies, gathered around the middle, so the grain is felt more than seen.
 */
private fun grainTile(): ImageBitmap {
    val side = GRAIN_TILE_PX
    val bitmap = ImageBitmap(side, side)
    val canvas = Canvas(bitmap)
    val paint = Paint()
    val random = Random(GRAIN_SEED)
    for (y in 0 until side) {
        for (x in 0 until side) {
            val strength = (random.nextFloat() + random.nextFloat() + random.nextFloat()) / 3f
            paint.color = Color.White.copy(alpha = strength)
            canvas.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, paint)
        }
    }
    return bitmap
}

private val ShadowDarkColor = Color(0x70000000)
private val ShadowLightColor = Color(0x382A2C33)
private const val TABS_INTERACTIVE_THRESHOLD = 0.5f
private val MICA_BLUR_RADIUS = 38.dp
private const val MICA_SATURATION = 1.7f
private const val MICA_IMAGE_SCALE_X = 1.4f
private const val MICA_IMAGE_SCALE_Y = 2.2f
private const val MICA_BLUR_DECODE_PX = 160
private const val MICA_FALLBACK_DECODE_PX = 24

/** Acrylic's fine grain, from the `.bar0.acr:before` rule: one repeated image of white specks at 9%. */
private const val ACRYLIC_GRAIN_ALPHA = 0.09f
private const val GRAIN_TILE_PX = 64
private const val GRAIN_SEED = 0x1415
