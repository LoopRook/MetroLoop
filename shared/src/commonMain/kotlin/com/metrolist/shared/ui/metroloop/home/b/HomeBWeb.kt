/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T52: the web, "Go somewhere new". One artist in the middle, up to five around it, a line from the middle to each, and
 * each artist's name under its cover. There is no sound yet: tapping an outer cover makes it the middle and opens that
 * artist, and tapping the middle opens the artist page. Every artist is one moving object, keyed by its id, so a tap
 * moves the cover rather than replacing it.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_homeb_web_heading
import com.metrolist.shared.generated.resources.metroloop_homeb_web_help
import com.metrolist.shared.generated.resources.metroloop_homeb_web_open_artist
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.picks.WebMoveResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

// Design units, from measurements section 7.
private const val SIDE = 24f
private const val HEADING_TOP = 54f
private const val HELP_TOP = 92f
private const val WEB_TOP = 142f

/**
 * The name under a cover is [WEB_LABEL_WIDTH] design units wide and about 14 sp on screen (measurements section 7). It is
 * drawn in its own layer above all covers, placed from [webLabelRect], not inside the cover's 0.6 scale.
 */
private const val LABEL_SP = 13.8f

private const val LINE_ALPHA = 0.26f
private const val LINE_WIDTH = 1.5f

/** A cover that is new to the web grows from the middle at this size. */
private const val ENTER_SCALE = 0.2f
private const val MOVE_MS = 500
private const val FADE_MS = 300
private const val PRESS_MS = 120
private const val PRESS_SCALE = 0.95f

private val MoveEasing = CubicBezierEasing(0.2f, 1f, 0.3f, 1f)
private val FadeEasing = LinearEasing
private val NodeShape = RoundedCornerShape(4.dp)
private val NodeShadow = 14.dp

/** The covers that are drawn now, including ones that are fading out. */
private class WebNodeMotion(
    val artistId: String,
    /** Kept here, not looked up in the newest stop, so a cover that is leaving still draws while it fades. */
    val artist: ArtistItem?,
    x: Float,
    y: Float,
    scale: Float,
    alpha: Float,
) {
    val x = Animatable(x)
    val y = Animatable(y)
    val scale = Animatable(scale)
    val alpha = Animatable(alpha)

    /** Whether this cover is drawn with a name under it; false for the middle and for a middle that is fading out. */
    var around by mutableStateOf(false)
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun HomeBWeb(
    state: HomePicksState,
    look: HomeLook,
    metrics: HomeBMetrics,
    sceneTop: Float,
    scroll: () -> Float,
    actions: HomeBActions,
) {
    // A held slot may have no web (or no artists around the middle) to draw. Guard before any composable state.
    val stop = state.web?.takeIf { webNodes(it).size > 1 } ?: return
    val shown = remember(stop) { webNodes(stop) }
    val artists = remember(stop) { (listOf(stop.centre) + stop.around).associateBy { it.id } }
    // The cover just tapped, until the new web arrives (a new stop starts this over) or the move ends without moving.
    var tapped by remember(stop) { mutableStateOf<String?>(null) }
    var active by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { active = false } }
    val nodes = tapped?.let { optimisticWebNodes(shown, it) } ?: shown
    val motions = rememberWebMotions(nodes, artists, LocalHomeBAnimations.current)
    val centreId = nodes.firstOrNull { it.centre }?.artistId
    val pxPerDesign = LocalDensity.current.density * metrics.scale
    val nodeSize = metrics.dp(WEB_NODE_SIZE)
    val heading = stringResource(Res.string.metroloop_homeb_web_heading)
    val help = stringResource(Res.string.metroloop_homeb_web_help)
    val side = metrics.dp(SIDE)

    Box(Modifier.fillMaxSize()) {
        Text(
            text = heading,
            modifier =
                Modifier
                    .offset(x = side, y = metrics.dp(HEADING_TOP))
                    .width(metrics.dp(WEB_AREA_WIDTH - SIDE * 2f)),
            color = look.ink,
            fontFamily = homeFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            letterSpacing = (-0.04).em,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = help,
            modifier =
                Modifier
                    .offset(x = side, y = metrics.dp(HELP_TOP))
                    .width(metrics.dp(WEB_AREA_WIDTH - SIDE * 2f)),
            color = look.inkSoft,
            fontFamily = homeFontFamily(),
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 1.3.em,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier
                .offset(y = metrics.dp(WEB_TOP))
                .fillMaxWidth()
                .height(metrics.dp(WEB_AREA_HEIGHT)),
        ) {
            WebLines(motions, centreId, look, pxPerDesign)
            // The middle cover is drawn last, over the others.
            motions.sortedBy { if (it.artistId == centreId) 1 else 0 }.forEach { motion ->
                key(motion.artistId) {
                    WebCover(motion, look, nodeSize, pxPerDesign) { artist ->
                        if (motion.artistId == centreId) {
                            actions.openArtist(artist.id)
                        } else if (tapped == null) {
                            tapped = artist.id
                            // If the web has not moved when this ends, the covers go back; if the artist has no similar
                            // artists, open that artist's page instead of leaving a dead-end web.
                            actions.goTo(artist) { result ->
                                tapped = null
                                if (active && result == WebMoveResult.NO_SIMILAR) {
                                    actions.openArtist(artist.id)
                                }
                            }
                        }
                    }
                }
            }
            // The names are above every cover, so the big middle cover never hides one.
            motions.forEach { motion -> key(motion.artistId) { WebName(motion, look, pxPerDesign) } }
        }
    }
}

/** The lines from the middle to each cover around it, following the covers while they move. */
@Composable
private fun WebLines(
    motions: List<WebNodeMotion>,
    centreId: String?,
    look: HomeLook,
    pxPerDesign: Float,
) {
    val centre = motions.firstOrNull { it.artistId == centreId } ?: return
    val ink = look.ink
    Canvas(Modifier.fillMaxSize()) {
        val stroke = LINE_WIDTH * pxPerDesign
        for (motion in motions) {
            if (!motion.around) continue
            val alpha = LINE_ALPHA * minOf(motion.alpha.value, centre.alpha.value)
            if (alpha <= 0f) continue
            drawLine(
                color = ink.copy(alpha = alpha),
                start = Offset(centre.x.value * pxPerDesign, centre.y.value * pxPerDesign),
                end = Offset(motion.x.value * pxPerDesign, motion.y.value * pxPerDesign),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** One cover and its 0.95 press. */
@Composable
private fun WebCover(
    motion: WebNodeMotion,
    look: HomeLook,
    nodeSize: Dp,
    pxPerDesign: Float,
    onTap: (ArtistItem) -> Unit,
) {
    val artist = motion.artist ?: return
    val openLabel = stringResource(Res.string.metroloop_homeb_web_open_artist, artist.title)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) PRESS_SCALE else 1f,
        animationSpec = if (LocalHomeBAnimations.current) tween(PRESS_MS) else snap(),
        label = "webNodePress",
    )
    val shadow = homeBShadow(look)
    var loadFailed by remember(artist.thumbnail) { mutableStateOf(false) }
    val noPicture = artist.thumbnail.isNullOrBlank() || loadFailed
    Box(
        Modifier
            .offset {
                IntOffset(
                    ((motion.x.value - WEB_NODE_SIZE / 2f) * pxPerDesign).roundToInt(),
                    ((motion.y.value - WEB_NODE_SIZE / 2f) * pxPerDesign).roundToInt(),
                )
            }.size(nodeSize)
            .graphicsLayer {
                scaleX = motion.scale.value
                scaleY = motion.scale.value
                alpha = motion.alpha.value
            }.clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = { onTap(artist) },
            ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = press
                    scaleY = press
                },
        ) {
            if (noPicture) {
                HomeBMissingCover(
                    name = artist.title,
                    look = look,
                    shape = NodeShape,
                    boxSize = nodeSize,
                    modifier = Modifier.size(nodeSize).semantics { contentDescription = openLabel },
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .shadow(NodeShadow, NodeShape, clip = false, ambientColor = shadow, spotColor = shadow),
                ) {
                    HomeBCoverImage(
                        url = artist.thumbnail.orEmpty(),
                        modifier = Modifier.size(nodeSize),
                        contentDescription = openLabel,
                        shape = NodeShape,
                        onError = { loadFailed = true },
                    )
                }
            }
        }
    }
}

/** The name under an outer cover: centred on the cover, [WEB_LABEL_WIDTH] wide, following it while it moves. */
@Composable
private fun WebName(
    motion: WebNodeMotion,
    look: HomeLook,
    pxPerDesign: Float,
) {
    val artist = motion.artist ?: return
    if (!motion.around) return
    Text(
        text = artist.title,
        modifier =
            Modifier
                .offset {
                    val rect = webLabelRect(motion.x.value, motion.y.value, motion.scale.value)
                    IntOffset((rect.left * pxPerDesign).roundToInt(), (rect.top * pxPerDesign).roundToInt())
                }.width(with(LocalDensity.current) { (WEB_LABEL_WIDTH * pxPerDesign).toDp() })
                .graphicsLayer {
                    // A cover that is still growing in shows its name only as it nears its size.
                    val grown = ((motion.scale.value - ENTER_SCALE) / (WEB_AROUND_SCALE - ENTER_SCALE)).coerceIn(0f, 1f)
                    alpha = motion.alpha.value * grown
                }
                // The cover already says "Open <artist>"; the name under it must not be read twice.
                .clearAndSetSemantics { },
        color = look.ink,
        fontFamily = homeFontFamily(),
        fontWeight = FontWeight.Medium,
        fontSize = LABEL_SP.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * The covers of the web and what they are doing. The first set is simply there; after that a cover moves to its new
 * place and size, a new one grows from the middle, and one that is gone fades where it is and is then dropped.
 */
@Composable
private fun rememberWebMotions(
    targets: List<WebNode>,
    artists: Map<String, ArtistItem>,
    animationsOn: Boolean,
): List<WebNodeMotion> {
    val motions =
        remember {
            targets.mapTo(mutableStateListOf()) { node ->
                WebNodeMotion(node.artistId, artists[node.artistId], node.x, node.y, node.scale, 1f)
                    .also { it.around = !node.centre }
            }
        }
    LaunchedEffect(targets, animationsOn) {
        val wanted = targets.associateBy { it.artistId }
        for (motion in motions.toList()) {
            if (motion.artistId in wanted) continue
            launch {
                if (animationsOn) motion.alpha.animateTo(0f, tween(FADE_MS, easing = FadeEasing)) else motion.alpha.snapTo(0f)
                motions.remove(motion)
            }
        }
        for (target in targets) {
            val known = motions.firstOrNull { it.artistId == target.artistId }
            val motion =
                known ?: WebNodeMotion(target.artistId, artists[target.artistId], WEB_CENTRE_X, WEB_CENTRE_Y, ENTER_SCALE, 0f)
                    .also { motions += it }
            motion.around = !target.centre
            launch { motion.moveTo(target, animationsOn) }
        }
    }
    return motions
}

/** Moves and fades [this] to [target]; with animations off it is simply there. */
private suspend fun WebNodeMotion.moveTo(
    target: WebNode,
    animate: Boolean,
) {
    if (!animate) {
        x.snapTo(target.x)
        y.snapTo(target.y)
        scale.snapTo(target.scale)
        alpha.snapTo(1f)
        return
    }
    coroutineScope {
        launch { alpha.animateTo(1f, tween(FADE_MS)) }
        launch { scale.animateTo(target.scale, tween(MOVE_MS, easing = MoveEasing)) }
        launch { x.animateTo(target.x, tween(MOVE_MS, easing = MoveEasing)) }
        launch { y.animateTo(target.y, tween(MOVE_MS, easing = MoveEasing)) }
    }
}
