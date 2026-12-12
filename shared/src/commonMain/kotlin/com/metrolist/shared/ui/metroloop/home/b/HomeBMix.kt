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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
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
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Size
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_homeb_mix_getting_ready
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
private const val CAMERA_UNIT = 72f
private const val REVERT_AFTER_MS = 15_000L
private val MoveEasing = CubicBezierEasing(0.22f, 0.8f, 0.26f, 1f)
private val PanelInk = Color(0xFF141517)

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
    val mix = state.mix
    val leaders = state.leaders.take(MAX_LEADERS)
    // The part is drawn from the leaders alone; only the counts and the play button wait for the mix.
    if (leaders.isEmpty() && mix == null) return
    val count = leaders.size
    val density = LocalDensity.current
    val ppu = density.density * metrics.scale
    val camera = (PERSPECTIVE / CAMERA_UNIT) * metrics.scale * density.density
    val animationsOn = LocalHomeBAnimations.current

    var selected by remember(leaders) { mutableIntStateOf(leaders.indexOfFirst { it.id == mix?.leaderId }.coerceAtLeast(0)) }
    var order by remember(leaders, mixLook) { mutableStateOf(nextOrder((0 until count).toList(), selected)) }
    // The leader last asked for (or the mix's own before anything was asked).
    var requested by remember(leaders) { mutableStateOf(mix?.leaderId) }
    val leaderIndex = if (mixLook == HomeMixLook.NAMES) selected else order.firstOrNull() ?: 0
    val leader = leaders.getOrNull(leaderIndex)
    val slots = remember(mixLook, count, leaderIndex, order) { mixSlots(mixLook, count, leaderIndex, order) }
    val counts = mixCounts(leader?.id ?: mix?.leaderId.orEmpty(), mix)

    fun lead(index: Int) {
        val id = leaders[index].id
        if (id != requested) {
            requested = id
            actions.lead(id)
        }
    }

    val wheelState = remember(leaders) { LazyListState(firstVisibleItemIndex = selected) }
    val wheelScope = rememberCoroutineScope()

    // Follow the mix: take its leader when nothing was asked yet, and go back to it when asking failed.
    val target = mixFollowTarget(requested, mix?.leaderId, state.loading)
    LaunchedEffect(target, requested) {
        if (target == null) return@LaunchedEffect
        if (requested != null) delay(REVERT_AFTER_MS)
        val index = leaders.indexOfFirst { it.id == target }
        requested = target
        if (index >= 0) {
            selected = index
            if (mixLook == HomeMixLook.NAMES) wheelState.animateScrollToItem(index) else order = nextOrder(order, index)
        }
    }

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
                cameraDistance = camera
                transformOrigin = TransformOrigin(0.5f, RIG_ORIGIN_Y / MIX_HEIGHT)
            }

    // Cover rig: title, who leads, wheel, covers.
    Box(rigModifier) {
        MixTitle(look, metrics, leader)
        if (mixLook == HomeMixLook.NAMES && leaders.isNotEmpty()) {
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
                    front = front,
                    mixLook = mixLook,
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
    }

    // Button rig: the info panel and the red play button, above everything.
    Box(rigModifier) {
        MixInfoPanel(look, metrics, counts, leader?.name.orEmpty(), onSeeSongs = { mix?.let(actions.seeSongs) })
        MixPlayButton(look, metrics, enabled = counts != null, leaderName = leader?.name.orEmpty()) {
            mix?.let { actions.playSongs(it.songs, 0) }
        }
    }
}

@Composable
private fun MixTitle(
    look: HomeLook,
    metrics: HomeBMetrics,
    leader: KnownArtist?,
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
    if (leader == null) return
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
    leaderName: String,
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
        if (counts == null) {
            // The mix is not ready: one sentence that shrinks, then ends in an ellipsis, so it never leaves the panel.
            Text(
                stringResource(Res.string.metroloop_homeb_mix_getting_ready, leaderName),
                modifier = Modifier.fillMaxSize(),
                color = look.inkSoft,
                fontFamily = font,
                fontWeight = FontWeight.Medium,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            return@Box
        }
        Text(
            counts.first.toString(),
            color = PanelInk,
            fontFamily = font,
            fontWeight = FontWeight.Bold,
            fontSize = 40.sp,
            lineHeight = 40.sp,
            letterSpacing = (-0.05).em,
            maxLines = 1,
        )
        Text(
            stringResource(Res.string.metroloop_homeb_mix_new_to_you, counts.second),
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
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onSeeSongs,
                    ),
            color = PanelInk,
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
    leaderName: String,
    onPlay: () -> Unit,
) {
    val label =
        if (enabled) {
            stringResource(Res.string.metroloop_homeb_mix_play)
        } else {
            stringResource(Res.string.metroloop_homeb_mix_getting_ready, leaderName)
        }
    Box(
        Modifier
            .offset(metrics.dp(18.1f), metrics.dp(364.4f))
            .size(metrics.dp(102.9f))
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .homeBPanel(look, highlight = false)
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

/** One cover's position, size and turn: the numbers it travels with, shared by the cover and its label. */
private class CoverMotion(
    slot: CoverSlot,
) {
    val x = Animatable(slot.x)
    val y = Animatable(slot.y)
    val extent = Animatable(slot.size)
    val turn = Animatable(slot.rotateY)

    suspend fun moveTo(
        slot: CoverSlot,
        animate: Boolean,
    ) {
        if (animate) {
            val spec = tween<Float>(MOVE_MS, easing = MoveEasing)
            coroutineScope {
                launch { x.animateTo(slot.x, spec) }
                launch { y.animateTo(slot.y, spec) }
                launch { extent.animateTo(slot.size, spec) }
                launch { turn.animateTo(slot.rotateY, spec) }
            }
        } else {
            x.snapTo(slot.x)
            y.snapTo(slot.y)
            extent.snapTo(slot.size)
            turn.snapTo(slot.rotateY)
        }
    }
}

private val CoverShape = RoundedCornerShape(2.dp)

/** One artist's cover, and in Floating panels and Cubes its name label when it is a front one; both travel together. */
@Composable
private fun MixCover(
    artist: KnownArtist,
    slot: CoverSlot,
    look: HomeLook,
    metrics: HomeBMetrics,
    front: Boolean,
    mixLook: HomeMixLook,
    cubeSides: HomeCubeSides,
    back: Boolean,
    onTap: (() -> Unit)?,
) {
    val density = LocalDensity.current
    val ppu = density.density * metrics.scale
    val animationsOn = LocalHomeBAnimations.current
    val motion = remember { CoverMotion(slot) }
    LaunchedEffect(slot, animationsOn) { motion.moveTo(slot, animationsOn) }
    val cubes = mixLook == HomeMixLook.CUBES
    val shown = animateFloatAsState(if (slot.shown) 1f else 0f, tween(FADE_MS), label = "mixCoverShown")
    val cubeAmount = animateFloatAsState(if (front && cubes) 1f else 0f, tween(FADE_MS), label = "mixCoverCube")
    val blurPx = BLUR_DP * ppu * MIX_LEAD_SIZE / slot.size
    val blur = remember(blurPx) { BlurEffect(blurPx, blurPx, TileMode.Decal) }
    val shadow = homeBShadow(look)
    // An artist the app has no picture for would draw nothing but its shadow: a pale empty box. It gets a plain panel square.
    val noPicture = artist.thumbnail.isNullOrBlank()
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
    val leadSize = metrics.dp(MIX_LEAD_SIZE)
    Box(
        Modifier
            .size(leadSize)
            .zIndex(slot.z)
            .graphicsLayer {
                val k = motion.extent.value / MIX_LEAD_SIZE
                scaleX = k
                scaleY = k
                translationX = (motion.x.value - half) * ppu
                translationY = (motion.y.value - half) * ppu
                alpha = shown.value
                if (cubes || noPicture) {
                    clip = false
                } else {
                    shadowElevation = 14f * ppu * k * shown.value
                    ambientShadowColor = shadow
                    spotShadowColor = shadow
                    this.shape = CoverShape
                    clip = true
                }
                if (slot.blurred) renderEffect = blur
            }.then(tapModifier),
    ) {
        if (noPicture) {
            HomeBMissingCover(artist.name, look, CoverShape, leadSize, Modifier.fillMaxSize())
        } else if (cubes) {
            MixCubeCover(artist.name, artist.thumbnail, look, cubeSides, motion, cubeAmount, front, shadow, ppu)
        } else {
            val fallback = rememberMissingCoverPainter(artist.name, look, MIX_LEAD_SIZE * ppu)
            AsyncImage(
                url = artist.thumbnail,
                modifier = Modifier.fillMaxSize(),
                contentDescription = null,
                error = fallback,
                saturation = if (back) BACK_SATURATION else 1f,
            )
        }
    }
    if (mixLook != HomeMixLook.NAMES) {
        MixFrontLabel(artist.name, motion, slot.z, front, look, metrics, ppu, if (cubes) CUBE_LABEL_DROP else FLOATING_LABEL_DROP)
    }
}

/** The name under a front cover. It rides on the cover's own motion and fades in and out with the front place. */
@Composable
private fun MixFrontLabel(
    name: String,
    motion: CoverMotion,
    z: Float,
    front: Boolean,
    look: HomeLook,
    metrics: HomeBMetrics,
    ppu: Float,
    drop: Float,
) {
    val visible = animateFloatAsState(if (front) 1f else 0f, tween(FADE_MS), label = "mixLabel")
    Text(
        name,
        modifier =
            Modifier
                .width(metrics.dp(LABEL_WIDTH))
                .zIndex(z)
                .graphicsLayer {
                    translationX = (motion.x.value - LABEL_WIDTH / 2f) * ppu
                    translationY = (motion.y.value + motion.extent.value / 2f + drop) * ppu
                    alpha = visible.value
                },
        color = look.ink,
        fontFamily = homeFontFamily(),
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private const val LABEL_WIDTH = 120f
private const val FLOATING_LABEL_DROP = 10f
private const val CUBE_LABEL_DROP = 30f

/** The Canvas a cover draws on in the Cubes look: the flat cover when it leads, a cube when it is a front one. */
@Composable
private fun MixCubeCover(
    artistName: String,
    url: String?,
    look: HomeLook,
    sides: HomeCubeSides,
    motion: CoverMotion,
    amountState: State<Float>,
    cubeFront: Boolean,
    shadow: Color,
    ppu: Float,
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
    val asyncPainter = rememberAsyncImagePainter(request)
    val asyncState by asyncPainter.state.collectAsState()
    val fallback = rememberMissingCoverPainter(artistName, look, MIX_LEAD_SIZE * ppu)
    val painter = if (asyncState is AsyncImagePainter.State.Error) fallback else asyncPainter
    // The colour is only read for a cover that has been a front one.
    var wantsColour by remember { mutableStateOf(false) }
    if (cubeFront) wantsColour = true
    val colour = if (sides == HomeCubeSides.COVER_ART || !wantsColour) look.panelDark else rememberCoverColour(url, look.panelDark)
    val scratch = remember { CubeScratch() }
    val tools = remember(ppu, shadow) { CubeTools(ppu, shadow) }
    Canvas(Modifier.fillMaxSize()) {
        val amount = amountState.value
        val extent = motion.extent.value
        val turn = motion.turn.value
        if (amount > 0f) {
            // The floor shadow: an ellipse 100 x 16 on screen, centred 56 below the cube's middle.
            val k = MIX_LEAD_SIZE / extent
            drawCubeFloor(tools, amount, size.width / 2f, size.height / 2f + 56f * k * ppu, 50f * k * ppu)
        }
        if (amount <= 0.001f && turn == 0f) {
            with(painter) { draw(size) }
        } else {
            cubeFacesInto(scratch, MIX_LEAD_SIZE * ppu, CUBE_TILT_X * amount, turn, PERSPECTIVE * MIX_LEAD_SIZE / extent * ppu, sides)
            drawCube(scratch, tools, sides, painter, colour, amount)
        }
    }
}
