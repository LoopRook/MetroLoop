/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Kinetic stage, a list of blocks that keeps the focus block on the disc (T27).
 * Re-implemented from recorded parameters; no Obsidian source copied. The stage list's internals were not recovered,
 * so its structure here is new design built on the recorded motion numbers.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.ui.metroloop.lyrics.LyricsBackdrop
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import com.metrolist.shared.ui.metroloop.lyrics.kineticDiscOpenAlpha
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.time.TimeSource

/** The extra shift of each item while a cascading scroll runs, read in the layer, so it never recomposes. */
@Stable
internal class KineticCascade {
    private var running by mutableStateOf(false)
    private var elapsedMs by mutableFloatStateOf(0f)
    private var deltaPx = 0f
    private var focusIndex = 0
    private var forward = true
    private var durationMs = 1f

    fun begin(
        delta: Float,
        focus: Int,
        duration: Int,
    ) {
        deltaPx = delta
        focusIndex = focus
        forward = delta > 0f
        durationMs = duration.toFloat().coerceAtLeast(1f)
        elapsedMs = 0f
        running = true
    }

    fun update(elapsed: Float) {
        elapsedMs = elapsed
    }

    fun end() {
        running = false
    }

    /**
     * `delta * (E(t / dur) - E((t - delay) / dur))`: each item trails by (its distance ahead of the focus the move started from + 1)
     * steps of 0.085 x the duration, at most 4.
     */
    fun offsetFor(index: Int): Float {
        if (!running) return 0f
        val steps = kineticCascadeSteps(index, focusIndex, forward)
        if (steps == 0) return 0f
        val delay =
            LyricsMotionTokens.staggerDelayFraction(
                steps,
                LyricsMotionTokens.KINETIC_STAGGER_STEPS,
                LyricsMotionTokens.KINETIC_STAGGER_STEP,
            )
        return LyricsMotionTokens.cascadeOffset(deltaPx, elapsedMs, durationMs, delay, LyricsMotionTokens.KineticScrollEasing)
    }
}

/** Where each composed item is, in the list viewport's pixels (content padding included). Built once per move, not per frame. */
private fun LazyListState.itemBounds(): List<KineticItemBounds> {
    val info = layoutInfo
    val shift = info.beforeContentPadding.toFloat()
    return info.visibleItemsInfo.map { KineticItemBounds(it.index, it.offset + shift, it.size.toFloat()) }
}

/** Scrolls by [px]; false when a drag or another scroll took the list over, and rethrows if this job itself was cancelled. */
private suspend fun LazyListState.followBy(px: Float): Boolean =
    try {
        scrollBy(px)
        true
    } catch (e: CancellationException) {
        if (!coroutineContext.isActive) throw e
        false
    }

private suspend fun LazyListState.jumpTo(index: Int): Boolean =
    try {
        scrollToItem(index)
        true
    } catch (e: CancellationException) {
        if (!coroutineContext.isActive) throw e
        false
    }

/**
 * Brings [target] to the anchor with [planKineticScroll]: a tween of the target's lead with the Kinetic curve and the cascade, or,
 * when the target is not composed (a far seek), a jump to it and a 260 ms correction. Then, as recorded, the target is measured once
 * more and, if it is still more than 16 px off, corrected with a 180 ms tween. [snap] (reduced motion, or the first placement when
 * the stage opens) moves at once with no cascade. [anchorPx] is read when each step is planned, so a moving area does not restart
 * the move.
 */
internal suspend fun runKineticScroll(
    state: LazyListState,
    target: KineticScrollTarget,
    fromIndex: Int,
    anchorPx: () -> Float,
    snap: Boolean,
    cascade: KineticCascade,
) {
    var move = planKineticScroll(target, state.itemBounds(), anchorPx())
    if (move is KineticScrollMove.JumpThenCorrect) {
        cascade.end()
        if (!state.jumpTo(move.index)) return
        withFrameNanos { }
        move = planKineticScroll(KineticScrollTarget(target.index, move.correctionMs), state.itemBounds(), anchorPx())
    }
    val animate = move as? KineticScrollMove.Animate ?: return
    if (snap) {
        cascade.end()
        state.followBy(animate.deltaPx)
        return
    }
    if (!state.tweenBy(animate, cascade, fromIndex)) return
    settleKineticScroll(state, target.index, anchorPx(), snap = false)
}

/** The recorded final correction ([planKineticSettle]): one frame for the last step to be measured, then 180 ms if still off. */
internal suspend fun settleKineticScroll(
    state: LazyListState,
    index: Int,
    anchorPx: Float,
    snap: Boolean,
) {
    withFrameNanos { }
    val settle = planKineticSettle(index, state.itemBounds(), anchorPx) as? KineticScrollMove.Animate ?: return
    if (snap) state.followBy(settle.deltaPx) else state.tweenBy(settle, cascade = null, fromIndex = index)
}

/** Scrolls by [move] with the Kinetic curve, driving [cascade] when given. False when a drag or another scroll took over. */
private suspend fun LazyListState.tweenBy(
    move: KineticScrollMove.Animate,
    cascade: KineticCascade?,
    fromIndex: Int,
): Boolean {
    cascade?.begin(move.deltaPx, fromIndex, move.durationMs)
    try {
        val startNs = withFrameNanos { it }
        var previous = 0f
        while (true) {
            val nowNs = withFrameNanos { it }
            val elapsed = (nowNs - startNs) / 1_000_000f
            val eased = LyricsMotionTokens.KineticScrollEasing.transform((elapsed / move.durationMs).coerceIn(0f, 1f))
            cascade?.update(elapsed)
            val step = move.deltaPx * (eased - previous)
            if (step != 0f && !followBy(step)) return false
            previous = eased
            if (elapsed >= move.spanMs) return true
        }
    } finally {
        cascade?.end()
    }
}

/** What the stage draws. Built by the view; every field is stable for a song. */
internal class KineticStageInputs(
    val blocks: List<KineticBlock>,
    val timeline: KineticTimeline,
    val focus: State<KineticFocus>,
    val positionMs: () -> Long,
    /** The position when the stage opens, read without subscribing (the first placement). */
    val initialPositionMs: Long,
    val songKey: Any?,
    val artworkUrl: String?,
    val metrics: KineticMetrics,
    val sizeScale: Float,
    val windowWidthDp: Float,
    val windowHeightDp: Float,
    val statusTopDp: Float,
    val navBottomDp: Float,
    val playing: Boolean,
    val visible: Boolean,
    val reducedMotion: Boolean,
    val blurOn: Boolean,
    val seekEnabled: Boolean,
    val instrumentalLabel: String,
    val resumeLabel: String,
    val providerLabel: String?,
    val onProviderClick: (() -> Unit)?,
    val onSeekBlock: (KineticBlock) -> Unit,
    val onShareBlock: ((KineticBlock) -> Unit)?,
)

private const val TEXT_MEASURER_CACHE = 256

/**
 * The stage: the artwork disc at the anchor, the list of blocks over it with the focus block centred on the disc, and the resume
 * pill while browsing. A drag starts browsing (blur off, every block readable, following paused); while the song plays it ends
 * 4.5 s after the last touch, or at once with the pill.
 *
 * The recorded layout is for a list that covers the whole window. This stage sits in the player's lyrics area, so the anchor (the
 * disc centre), the edge fade and the pill are worked out in window coordinates, as recorded, and then moved into the area.
 */
@Composable
internal fun KineticStage(
    inputs: KineticStageInputs,
    palette: KineticPaletteState,
    modifier: Modifier = Modifier,
) {
    val blocks = inputs.blocks
    val timeline = inputs.timeline
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = TEXT_MEASURER_CACHE)
    val kit = rememberKineticTypeKit(inputs.metrics, inputs.sizeScale)
    val focus by inputs.focus

    // Keyed on the song only: a new plan for the same song (text size, provider) keeps the list where it is.
    val initialFocus = remember(inputs.songKey) { timeline.focusAt(inputs.initialPositionMs).focus.coerceAtLeast(0) }
    val listState = key(inputs.songKey) { rememberLazyListState(initialFirstVisibleItemIndex = initialFocus) }
    val cascade = remember(inputs.songKey) { KineticCascade() }

    val dragged by listState.interactionSource.collectIsDraggedAsState()
    val playing by rememberUpdatedState(inputs.playing)
    var browsing by remember(inputs.songKey) { mutableStateOf(false) }
    LaunchedEffect(dragged, inputs.songKey) {
        if (dragged) {
            browsing = true
            return@LaunchedEffect
        }
        if (!browsing) return@LaunchedEffect
        // The idle time counts from the end of the drag, or from the resume if playback starts again while browsing; a fling does
        // not restart it. Paused, the list stays where it was left.
        val mark = TimeSource.Monotonic.markNow()
        val idle = KineticBrowseIdle(playing)
        while (browsing) {
            delay(100)
            if (idle.shouldEnd(mark.elapsedNow().inWholeMilliseconds, playing)) browsing = false
        }
    }

    // Where this area starts in the window; the anchor and the fades are recorded in window coordinates.
    var areaTopPx by remember { mutableStateOf<Float?>(null) }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { areaTopPx = it.positionInWindow().y },
    ) {
        // Nothing is drawn until the area's place in the window is known: the anchor, the disc and the fades all depend on it.
        val areaTop = areaTopPx ?: return@BoxWithConstraints
        val areaWidthDp = maxWidth.value
        val areaHeightDp = maxHeight.value
        val areaTopDp = areaTop / density.density
        val textWidthDp = min(inputs.metrics.stageWidthDp(inputs.windowWidthDp), areaWidthDp - 2f * KineticViewSpec.BLOCK_PAD_X_DP)
        val blockWidthDp = (textWidthDp + 2f * KineticViewSpec.BLOCK_PAD_X_DP).coerceAtMost(areaWidthDp)
        val sidePadDp = ((areaWidthDp - blockWidthDp) / 2f).coerceAtLeast(0f)

        // The disc grows with the focus block's measured height (its padding included), clamped to the recorded range and the area.
        val focusHeightPx by remember(listState, inputs.focus) {
            derivedStateOf {
                val index = focus.focus
                listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == index }
                    ?.size ?: 0
            }
        }
        val disc =
            resolveKineticDisc(
                inputs.metrics,
                inputs.windowWidthDp,
                inputs.windowHeightDp,
                activeBlockHeightDp = if (focusHeightPx > 0) focusHeightPx / density.density else DEFAULT_BLOCK_HEIGHT_DP,
            )
        // The recorded anchor in window coordinates, moved into this area and kept where the smallest recorded disc fits.
        val windowAnchorDp = kineticAnchorYDp(inputs.metrics, inputs.windowHeightDp)
        val anchorDp = kineticAnchorInAreaDp(windowAnchorDp, areaTopDp, areaHeightDp, disc.minDiameterDp)
        val anchorPx = with(density) { anchorDp.dp.toPx() }
        val maxDiscDp = kineticDiscFitDp(disc.maxDiameterDp, disc.minDiameterDp, areaWidthDp, areaHeightDp, anchorDp)
        val discDp = min(kineticDiscFitDp(disc.diameterDp, disc.minDiameterDp, areaWidthDp, areaHeightDp, anchorDp), maxDiscDp)

        // Follow the playback position: one scroll per change of target, the move planned from the measured items. The anchor is read
        // when a move is planned, not a key, so a moving area does not restart the move every frame; once the area has settled the
        // list is corrected to the new anchor.
        val follow = !browsing && inputs.visible
        val placed = remember(inputs.songKey) { booleanArrayOf(false) }
        val reduced by rememberUpdatedState(inputs.reducedMotion)
        val anchorState = rememberUpdatedState(anchorPx)
        LaunchedEffect(timeline, inputs.songKey, follow) {
            if (!follow) return@LaunchedEffect
            snapshotFlow { timeline.scrollTargetIndex(inputs.positionMs()) }
                .distinctUntilChanged()
                .collectLatest {
                    val target = timeline.scrollTarget(inputs.positionMs())
                    val from = inputs.focus.value.focus
                    runKineticScroll(listState, target, from, { anchorState.value }, snap = reduced || !placed[0], cascade = cascade)
                    placed[0] = true
                }
        }
        LaunchedEffect(inputs.songKey, follow) {
            if (!follow) return@LaunchedEffect
            snapshotFlow { anchorState.value }
                .drop(1)
                .collectLatest {
                    val settled = awaitKineticAnchorSettled({ anchorState.value }, { withFrameNanos { } })
                    if (!placed[0]) return@collectLatest
                    settleKineticScroll(listState, timeline.scrollTarget(inputs.positionMs()).index, settled, snap = reduced)
                }
        }
        // The player's full-window wash centres on this disc (T31), so it gets the disc centre in window coordinates.
        val discCentreWindowDp = areaTopDp + anchorDp
        // Kept when the stage leaves (a song gap holds the backdrop), so the wash never jumps to the unclamped window anchor.
        SideEffect { LyricsBackdrop.kineticDiscCenterYDp = discCentreWindowDp }
        with(density) {
            KineticArtworkDisc(
                artworkUrl = inputs.artworkUrl,
                palette = palette,
                centerXPx = (areaWidthDp / 2f).dp.toPx(),
                centerYPx = anchorPx,
                diameterPx = discDp.dp.toPx(),
                maxDiameterPx = maxDiscDp.dp.toPx(),
                rotating = inputs.playing && inputs.visible,
                reducedMotion = inputs.reducedMotion,
                blurOn = inputs.blurOn,
                // As recorded, the disc and its halo come in after the backdrop: between 52% and 78% of the open progress. Only while
                // the player's layer shows Kinetic's backdrop; anywhere else (desktop, any other host) the disc simply shows.
                modifier =
                    Modifier.graphicsLayer {
                        val shown = LyricsBackdrop.layerShows(MetroLoopLyricsStyle.KINETIC)
                        alpha = if (shown) kineticDiscOpenAlpha(LyricsBackdrop.open) else 1f
                    },
            )
        }

        val env =
            KineticItemEnv(
                metrics = inputs.metrics,
                kit = kit,
                measurer = measurer,
                palette = palette,
                positionMs = inputs.positionMs,
                browsing = browsing,
                blurOn = inputs.blurOn,
                reducedMotion = inputs.reducedMotion,
                seekEnabled = inputs.seekEnabled,
            )
        // The edge fade: the recorded stops over the window, moved into this area. Always drawn: it is part of the layout, not motion.
        val metrics = inputs.metrics
        val fadeBrush =
            remember(areaTopDp, areaHeightDp, inputs.windowHeightDp, inputs.statusTopDp, inputs.navBottomDp, metrics) {
                val windowH = inputs.windowHeightDp
                val stops =
                    kineticEdgeFadeStops(
                        windowH,
                        inputs.statusTopDp + KineticViewSpec.FADE_TOP_START_DP,
                        metrics.topClearanceDp + KineticViewSpec.FADE_TOP_FULL_DP,
                        metrics.bottomClearanceDp + KineticViewSpec.FADE_BOTTOM_FULL_DP,
                        inputs.navBottomDp + KineticViewSpec.FADE_BOTTOM_END_DP,
                    )
                val h = areaHeightDp.coerceAtLeast(1f)
                var previous = 0f
                val local =
                    FloatArray(4) { i ->
                        ((stops[i] * windowH - areaTopDp) / h).coerceIn(previous, 1f).also { previous = it }
                    }
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    local[0] to Color.Transparent,
                    local[1] to Color.Black,
                    local[2] to Color.Black,
                    local[3] to Color.Transparent,
                    1f to Color.Transparent,
                )
            }
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(KineticViewSpec.BLOCK_SPACING_DP.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding =
                PaddingValues(
                    start = sidePadDp.dp,
                    end = sidePadDp.dp,
                    top = anchorDp.dp,
                    bottom = (areaHeightDp - anchorDp).dp,
                ),
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
                    },
        ) {
            items(count = blocks.size, key = { blocks[it].index }) { index ->
                val block = blocks[index]
                val f = focus
                val state =
                    if (block.isBackground) {
                        // A backing vocal is lit only while it is sung: the one state here that depends on the position itself.
                        val lit by remember(block, inputs.positionMs) {
                            derivedStateOf { inputs.positionMs().let { it >= block.startMs && it < block.endMs } }
                        }
                        timeline.stateOf(index, f, if (lit) block.startMs else block.startMs - 1)
                    } else {
                        // For a lyric line or a break the state follows the focus alone; the position is not read here.
                        timeline.stateOf(index, f, block.startMs)
                    }
                val shift = remember(cascade, index) { { cascade.offsetFor(index) } }
                if (block.isInstrumental) {
                    KineticInstrumentalItem(
                        block = block,
                        state = state,
                        isFocus = f.focus == index,
                        env = env,
                        cascadeShift = shift,
                        description = inputs.instrumentalLabel,
                        onTap = {
                            browsing = false
                            inputs.onSeekBlock(block)
                        },
                    )
                } else {
                    KineticBlockItem(
                        block = block,
                        state = state,
                        isFocus = f.focus == index,
                        env = env,
                        cascadeShift = shift,
                        onTap = {
                            browsing = false
                            inputs.onSeekBlock(block)
                        },
                        onLongPress = inputs.onShareBlock?.let { share -> { share(block) } },
                    )
                }
            }
            val provider = inputs.providerLabel
            if (provider != null) {
                item(key = "provider") {
                    Text(
                        text = provider,
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(inputs.onProviderClick?.let { Modifier.clickable(onClick = it) } ?: Modifier)
                                .padding(top = 24.dp),
                    )
                }
            }
        }

        // The resume pill sits nav + 84 dp above the bottom of the window, as recorded, moved into this area.
        val areaBottomGapDp = inputs.windowHeightDp - areaTopDp - areaHeightDp
        val pillBottomDp = max(inputs.navBottomDp + PILL_ABOVE_NAV_DP - areaBottomGapDp, PILL_MIN_BOTTOM_DP)
        AnimatedVisibility(
            visible = browsing,
            enter = fadeIn(tween(PILL_IN_MS)),
            exit = fadeOut(tween(PILL_OUT_MS)) + slideOutVertically(tween(PILL_OUT_MS)) { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = pillBottomDp.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.accent)
                        .clickable { browsing = false }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Icon(
                    imageVector = KineticResumeIcon,
                    contentDescription = null,
                    tint = palette.onAccent,
                    modifier = Modifier.size(PILL_ICON_DP.dp),
                )
                Text(
                    text = inputs.resumeLabel,
                    color = palette.onAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

private const val DEFAULT_BLOCK_HEIGHT_DP = 120f
private const val PILL_ABOVE_NAV_DP = 84f
private const val PILL_MIN_BOTTOM_DP = 8f
private const val PILL_IN_MS = 200
private const val PILL_OUT_MS = 180

/** Chosen: the pill's icon size (the recording names the icon but its size was not read). */
private const val PILL_ICON_DP = 18f

/**
 * The pill's icon: five rounded bars, short-tall-tallest-tall-short, the graphic-equaliser glyph the recording uses. Drawn here
 * (bar heights 4/12/20/12/4 on a 24 grid, 2 wide, round ends) so the extended icon library is not needed for one glyph.
 */
private val KineticResumeIcon: ImageVector by lazy {
    ImageVector
        .Builder(name = "KineticResume", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                listOf(4f to 4f, 8f to 12f, 12f to 20f, 16f to 12f, 20f to 4f).forEach { (x, height) ->
                    // Round caps add 1 at each end, so the line runs 1 short of the bar's ends.
                    moveTo(x, 12f - height / 2f + 1f)
                    lineTo(x, 12f + height / 2f - 1f)
                }
            }
        }.build()
}
