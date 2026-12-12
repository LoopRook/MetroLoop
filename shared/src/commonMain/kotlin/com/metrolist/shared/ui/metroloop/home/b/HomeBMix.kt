/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T50: Your Mix in style B, in three looks (Names, Floating panels, Cubes). Every cover is one moving object that
 * travels to its slot (see [mixSlots]); the title, the info panel and the red play button are fixed parts on two rigs
 * that lean with the scroll.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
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
import com.metrolist.shared.generated.resources.metroloop_homeb_mix_lead_this
import com.metrolist.shared.generated.resources.metroloop_homeb_mix_led_by
import com.metrolist.shared.generated.resources.metroloop_homeb_mix_new_to_you
import com.metrolist.shared.generated.resources.metroloop_homeb_mix_play
import com.metrolist.shared.generated.resources.metroloop_homeb_mix_see_songs
import com.metrolist.shared.generated.resources.metroloop_picks_mix
import com.metrolist.shared.settings.HomeCubeSides
import com.metrolist.shared.settings.HomeMixLook
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.picks.KnownArtist
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private const val MIX_WIDTH = 392f
private const val MIX_HEIGHT = 692f
private const val RIG_ORIGIN_Y = 328f
private const val PERSPECTIVE = 900f
private const val MOVE_MS = 360
private const val FADE_MS = 250
private const val MAX_LEADERS = 9
private const val BLUR_DP = 2.5f
private const val BACK_SATURATION = 0.85f
private const val CUBE_TILT_X = -8f
private val MoveEasing = CubicBezierEasing(0.22f, 0.8f, 0.26f, 1f)
private val PanelInk = Color(0xFF141517)
private val PanelInkSoft = Color(0x99141517)

@Composable
fun HomeBMix(
    state: HomePicksState,
    look: HomeLook,
    metrics: HomeBMetrics,
    sceneTop: Float,
    scroll: () -> Float,
    actions: HomeBActions,
    mixLook: HomeMixLook,
    cubeSides: HomeCubeSides,
) {
    val mix = state.mix ?: return
    val leaders = state.leaders.take(MAX_LEADERS)
    if (leaders.isEmpty()) return
    val count = leaders.size
    val density = LocalDensity.current
    val ppu = density.density * metrics.scale
    val animationsOn = LocalHomeBAnimations.current

    var selected by remember(leaders) { mutableIntStateOf(leaders.indexOfFirst { it.id == mix.leaderId }.coerceAtLeast(0)) }
    var order by remember(leaders, mixLook) { mutableStateOf(nextOrder((0 until count).toList(), selected)) }
    var lastLed by remember(leaders) { mutableStateOf(mix.leaderId) }
    val leaderIndex = if (mixLook == HomeMixLook.NAMES) selected else order.first()
    val leader = leaders[leaderIndex.coerceIn(0, count - 1)]
    val slots = remember(mixLook, count, leaderIndex, order) { mixSlots(mixLook, count, leaderIndex, order) }
    val counts = mixCounts(leader.id, mix)

    fun lead(index: Int) {
        val id = leaders[index].id
        if (id != lastLed) {
            lastLed = id
            actions.lead(id)
        }
    }

    val wheelState = remember(leaders) { LazyListState(firstVisibleItemIndex = selected) }
    val wheelScope = rememberCoroutineScope()

    // Both rigs lean together with the scroll, easing 250 ms behind it.
    val tilt = remember { Animatable(0f) }
    LaunchedEffect(sceneTop, animationsOn) {
        snapshotFlow { sceneTiltX(sceneTop, MIX_HEIGHT, scroll(), animationsOn) }.collectLatest {
            if (animationsOn) tilt.animateTo(it, tween(FADE_MS, easing = EaseOut)) else tilt.snapTo(0f)
        }
    }
    val rigModifier =
        Modifier
            .size(metrics.dp(MIX_WIDTH), metrics.dp(MIX_HEIGHT))
            .graphicsLayer {
                rotationX = tilt.value
                cameraDistance = PERSPECTIVE * ppu
                transformOrigin = TransformOrigin(0.5f, RIG_ORIGIN_Y / MIX_HEIGHT)
            }

    // Cover rig: title, who leads, wheel, covers.
    Box(rigModifier) {
        MixTitle(look, metrics, leader)
        if (mixLook == HomeMixLook.NAMES) {
            val names = remember(leaders) { leaders.map { it.name } }
            MixWheel(
                names = names,
                look = look,
                metrics = metrics,
                state = wheelState,
                onNearest = { selected = it },
                onSettled = { lead(it) },
                onTap = { index -> wheelScope.launch { wheelState.animateScrollToItem(index) } },
                modifier = Modifier.offset(metrics.dp(WHEEL_LEFT), metrics.dp(WHEEL_TOP)),
            )
            Box(
                Modifier
                    .offset(metrics.dp(22f), metrics.dp(554f))
                    .size(metrics.dp(5f), metrics.dp(38f))
                    .background(look.accent),
            )
        }
        leaders.forEachIndexed { index, artist ->
            val slot = slots[index]
            val position = if (mixLook == HomeMixLook.NAMES) -1 else order.indexOf(index)
            val front = position in 1..MIX_FRONT_COUNT
            val isLead = slot.size == MIX_LEAD_SIZE
            key(artist.id) {
                MixCover(
                    artist = artist,
                    slot = slot,
                    look = look,
                    metrics = metrics,
                    cubeFront = front && mixLook == HomeMixLook.CUBES,
                    cubes = mixLook == HomeMixLook.CUBES,
                    cubeSides = cubeSides,
                    back = !front && !isLead,
                    onTap =
                        if (!slot.shown || isLead) {
                            null
                        } else if (mixLook == HomeMixLook.NAMES) {
                            { wheelScope.launch { wheelState.animateScrollToItem(index) } }
                        } else {
                            {
                                order = nextOrder(order, index)
                                selected = index
                                lead(index)
                            }
                        },
                )
            }
        }
        if (mixLook != HomeMixLook.NAMES) {
            for (position in 1..MIX_FRONT_COUNT) {
                val index = order.getOrNull(position) ?: continue
                MixFrontLabel(leaders[index].name, slots[index], look, metrics, labelDrop = if (mixLook == HomeMixLook.CUBES) 30f else 10f)
            }
        }
    }

    // Button rig: the info panel and the red play button, above everything.
    Box(rigModifier) {
        MixInfoPanel(look, metrics, counts, onSeeSongs = { actions.seeSongs(mix) })
        MixPlayButton(look, metrics, enabled = counts != null, onPlay = { actions.playSongs(mix.songs, 0) })
    }
}

@Composable
private fun MixTitle(
    look: HomeLook,
    metrics: HomeBMetrics,
    leader: KnownArtist,
) {
    val font = homeFontFamily()
    Text(
        stringResource(Res.string.metroloop_picks_mix),
        modifier = Modifier.offset(metrics.dp(23.7f), metrics.dp(105.4f)),
        color = look.ink,
        fontFamily = font,
        fontWeight = FontWeight.Bold,
        fontSize = 52.sp,
        lineHeight = 52.sp,
        letterSpacing = (-0.06).em,
        maxLines = 1,
        softWrap = false,
    )
    Text(
        stringResource(Res.string.metroloop_homeb_mix_led_by, leader.name),
        modifier = Modifier.offset(metrics.dp(22f), metrics.dp(160f)).width(metrics.dp(MIX_WIDTH - 44f)),
        color = look.inkSoft,
        fontFamily = font,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun MixInfoPanel(
    look: HomeLook,
    metrics: HomeBMetrics,
    counts: Pair<Int, Int>?,
    onSeeSongs: () -> Unit,
) {
    val font = homeFontFamily()
    Box(
        Modifier
            .offset(metrics.dp(240f), metrics.dp(374f))
            .size(metrics.dp(142.3f), metrics.dp(90f))
            .homeBPanel(look, highlight = false)
            .padding(horizontal = metrics.dp(14f), vertical = metrics.dp(12f)),
    ) {
        Text(
            counts?.first?.toString() ?: "-",
            color = PanelInk,
            fontFamily = font,
            fontWeight = FontWeight.Bold,
            fontSize = 40.sp,
            lineHeight = 40.sp,
            letterSpacing = (-0.05).em,
            maxLines = 1,
        )
        Text(
            if (counts != null) stringResource(Res.string.metroloop_homeb_mix_new_to_you, counts.second) else "",
            modifier = Modifier.offset(metrics.dp(56f), metrics.dp(3f)),
            color = PanelInk,
            fontFamily = font,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 15.6.sp,
            maxLines = 2,
        )
        Text(
            stringResource(Res.string.metroloop_homeb_mix_see_songs),
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .clickable(
                        enabled = counts != null,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onSeeSongs,
                    ),
            color = if (counts != null) PanelInk else PanelInkSoft,
            fontFamily = font,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            textDecoration = TextDecoration.Underline,
            maxLines = 1,
        )
    }
}

@Composable
private fun MixPlayButton(
    look: HomeLook,
    metrics: HomeBMetrics,
    enabled: Boolean,
    onPlay: () -> Unit,
) {
    val label = stringResource(Res.string.metroloop_homeb_mix_play)
    Box(
        Modifier
            .offset(metrics.dp(18.1f), metrics.dp(364.4f))
            .size(metrics.dp(102.9f))
            .homeBPanel(look, highlight = false)
            .alpha(if (enabled) 1f else 0.6f)
            .background(look.accent, RoundedCornerShape(2.dp))
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onPlay,
            ).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(MetrolistIcons.Filled.PlayArrow, contentDescription = null, tint = look.onAccent, modifier = Modifier.size(metrics.dp(44f)))
    }
}

@Composable
private fun MixFrontLabel(
    name: String,
    slot: CoverSlot,
    look: HomeLook,
    metrics: HomeBMetrics,
    labelDrop: Float,
) {
    Text(
        name,
        modifier =
            Modifier
                .offset(metrics.dp(slot.x - 60f), metrics.dp(slot.y + slot.size / 2f + labelDrop))
                .width(metrics.dp(120f)),
        color = look.ink,
        fontFamily = homeFontFamily(),
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private val SaturationFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(BACK_SATURATION) })

/** One artist's cover: a single moving object that is built once at 232 units and moved and scaled to its slot. */
@Composable
private fun MixCover(
    artist: KnownArtist,
    slot: CoverSlot,
    look: HomeLook,
    metrics: HomeBMetrics,
    cubeFront: Boolean,
    cubes: Boolean,
    cubeSides: HomeCubeSides,
    back: Boolean,
    onTap: (() -> Unit)?,
) {
    val density = LocalDensity.current
    val ppu = density.density * metrics.scale
    val animationsOn = LocalHomeBAnimations.current
    val x = remember { Animatable(slot.x) }
    val y = remember { Animatable(slot.y) }
    val size = remember { Animatable(slot.size) }
    val turn = remember { Animatable(slot.rotateY) }
    LaunchedEffect(slot, animationsOn) {
        if (animationsOn) {
            val spec = tween<Float>(MOVE_MS, easing = MoveEasing)
            launch { x.animateTo(slot.x, spec) }
            launch { y.animateTo(slot.y, spec) }
            launch { size.animateTo(slot.size, spec) }
            launch { turn.animateTo(slot.rotateY, spec) }
        } else {
            x.snapTo(slot.x)
            y.snapTo(slot.y)
            size.snapTo(slot.size)
            turn.snapTo(slot.rotateY)
        }
    }
    val shown by animateFloatAsState(if (slot.shown) 1f else 0f, tween(FADE_MS), label = "mixCoverShown")
    val cubeAmount by animateFloatAsState(if (cubeFront) 1f else 0f, tween(FADE_MS), label = "mixCoverCube")
    val blurPx = BLUR_DP * ppu * MIX_LEAD_SIZE / slot.size
    val blur = remember(blurPx) { BlurEffect(blurPx, blurPx, TileMode.Decal) }
    val shadow = homeBShadow(look)
    val half = MIX_LEAD_SIZE / 2f
    val description = stringResource(Res.string.metroloop_homeb_mix_lead_this, artist.name)
    val tapModifier =
        if (onTap != null && slot.shown) {
            Modifier
                .semantics {
                    contentDescription = description
                    role = Role.Button
                }.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap)
        } else {
            Modifier
        }
    Box(
        Modifier
            .size(metrics.dp(MIX_LEAD_SIZE))
            .zIndex(slot.z)
            .graphicsLayer {
                val k = size.value / MIX_LEAD_SIZE
                scaleX = k
                scaleY = k
                translationX = (x.value - half) * ppu
                translationY = (y.value - half) * ppu
                this.alpha = shown
                if (cubes) {
                    clip = false
                } else {
                    shadowElevation = 14f * ppu * k * shown
                    ambientShadowColor = shadow
                    spotShadowColor = shadow
                    shape = CoverShape
                    clip = true
                }
                if (slot.blurred) renderEffect = blur
            }.then(tapModifier),
    ) {
        if (cubes) {
            MixCubeCover(artist.thumbnail, look, cubeSides, size, turn, cubeAmount, shadow, ppu, metrics)
        } else {
            AsyncImage(
                url = artist.thumbnail,
                modifier = Modifier.fillMaxSize(),
                contentDescription = null,
                saturation = if (back) BACK_SATURATION else 1f,
            )
        }
    }
}

private val CoverShape = RoundedCornerShape(2.dp)

/** The Canvas a cover draws on in the Cubes look: the flat cover when it leads, a cube when it is a front one. */
@Composable
private fun MixCubeCover(
    url: String?,
    look: HomeLook,
    sides: HomeCubeSides,
    size: Animatable<Float, *>,
    turn: Animatable<Float, *>,
    amount: Float,
    shadow: Color,
    ppu: Float,
    metrics: HomeBMetrics,
) {
    val context = LocalPlatformContext.current
    val px = (MIX_LEAD_SIZE * ppu).roundToInt()
    val request =
        remember(url, px) {
            ImageRequest
                .Builder(context)
                .data(url)
                .size(Size(px, px))
                .build()
        }
    val painter = rememberAsyncImagePainter(request)
    val colour = if (sides == HomeCubeSides.COVER_ART) look.panelDark else rememberCoverColour(url, look.panelDark)
    Canvas(Modifier.fillMaxSize()) {
        val s = size.value
        if (amount > 0f) {
            // The floor shadow: an ellipse 100 x 16 on screen, centred 56 below the cube's middle.
            val k = MIX_LEAD_SIZE / s
            val centre = Offset(this.size.width / 2f, this.size.height / 2f + 56f * k * ppu)
            val radius = 50f * k * ppu
            scale(1f, 0.16f, pivot = centre) {
                drawCircle(
                    Brush.radialGradient(listOf(shadow.copy(alpha = shadow.alpha * amount), Color.Transparent), centre, radius),
                    radius,
                    centre,
                )
            }
        }
        if (amount <= 0.001f && turn.value == 0f) {
            with(painter) { draw(this@Canvas.size) }
            return@Canvas
        }
        val persp = PERSPECTIVE * MIX_LEAD_SIZE / s * ppu
        val faces = cubeFaces(MIX_LEAD_SIZE * ppu, CUBE_TILT_X * amount, turn.value, persp, sides)
        drawCube(faces, sides, painter, colour, amount, ppu)
    }
}
