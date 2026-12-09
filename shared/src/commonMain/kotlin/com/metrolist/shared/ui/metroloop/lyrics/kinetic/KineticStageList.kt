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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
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

    /** `delta * (E(t / dur) - E((t - delay) / dur))`: items ahead of the move trail by 1..4 steps of 0.085 x the duration. */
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
 * Brings [target] to [anchorPx] with [planKineticScroll]: a tween of the target's lead with the Kinetic curve and the cascade, or,
 * when the target is not composed (a far seek), a jump to it and a 260 ms correction. [snap] (reduced motion, or the first placement
 * when the stage opens) moves at once with no cascade.
 */
internal suspend fun runKineticScroll(
    state: LazyListState,
    target: KineticScrollTarget,
    anchorPx: Float,
    snap: Boolean,
    cascade: KineticCascade,
) {
    var move = planKineticScroll(target, state.itemBounds(), anchorPx)
    if (move is KineticScrollMove.JumpThenCorrect) {
        cascade.end()
        if (!state.jumpTo(move.index)) return
        withFrameNanos { }
        move = planKineticScroll(KineticScrollTarget(target.index, move.correctionMs), state.itemBounds(), anchorPx)
    }
    val animate = move as? KineticScrollMove.Animate ?: return
    if (snap) {
        cascade.end()
        state.followBy(animate.deltaPx)
        return
    }
    cascade.begin(animate.deltaPx, target.index, animate.durationMs)
    try {
        val startNs = withFrameNanos { it }
        var previous = 0f
        while (true) {
            val nowNs = withFrameNanos { it }
            val elapsed = (nowNs - startNs) / 1_000_000f
            val eased = LyricsMotionTokens.KineticScrollEasing.transform((elapsed / animate.durationMs).coerceIn(0f, 1f))
            cascade.update(elapsed)
            val step = animate.deltaPx * (eased - previous)
            if (step != 0f && !state.followBy(step)) return
            previous = eased
            if (elapsed >= animate.spanMs) return
        }
    } finally {
        cascade.end()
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
    val playing: Boolean,
    val visible: Boolean,
    val reducedMotion: Boolean,
    val blurOn: Boolean,
    val edgeFade: Boolean,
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
 * pill while browsing. A drag starts browsing (blur off, every block readable, following paused); it ends 4.5 s after the last
 * touch, or at once with the pill.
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

    val initialFocus = remember(blocks, inputs.songKey) { timeline.focusAt(inputs.initialPositionMs).focus.coerceAtLeast(0) }
    val listState = key(inputs.songKey, blocks) { rememberLazyListState(initialFirstVisibleItemIndex = initialFocus) }
    val cascade = remember(inputs.songKey, blocks) { KineticCascade() }

    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var browsing by remember(inputs.songKey, blocks) { mutableStateOf(false) }
    LaunchedEffect(dragged, inputs.songKey, blocks) {
        if (dragged) {
            browsing = true
            return@LaunchedEffect
        }
        if (!browsing) return@LaunchedEffect
        var mark = TimeSource.Monotonic.markNow()
        while (browsing) {
            delay(100)
            if (listState.isScrollInProgress) mark = TimeSource.Monotonic.markNow()
            if (kineticBrowseShouldEnd(mark.elapsedNow().inWholeMilliseconds)) browsing = false
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val areaWidthDp = maxWidth.value
        val areaHeightDp = maxHeight.value
        val anchorDp = areaHeightDp * KineticViewSpec.ANCHOR_FRACTION
        val anchorPx = with(density) { anchorDp.dp.toPx() }
        val stageWidthDp = min(inputs.metrics.stageWidthDp(inputs.windowWidthDp), areaWidthDp - 8f).coerceAtLeast(120f)
        val sidePadDp = ((areaWidthDp - stageWidthDp) / 2f).coerceAtLeast(0f)

        // Follow the playback position: one scroll per change of target, the move planned from the measured items.
        val follow = !browsing && inputs.visible
        val placed = remember(inputs.songKey, blocks) { booleanArrayOf(false) }
        val reduced by rememberUpdatedState(inputs.reducedMotion)
        LaunchedEffect(timeline, inputs.songKey, follow, anchorPx) {
            if (!follow) return@LaunchedEffect
            snapshotFlow { timeline.scrollTargetIndex(inputs.positionMs()) }
                .distinctUntilChanged()
                .collectLatest {
                    val target = timeline.scrollTarget(inputs.positionMs())
                    runKineticScroll(listState, target, anchorPx, snap = reduced || !placed[0], cascade = cascade)
                    placed[0] = true
                }
        }

        // The disc grows with the focus block's measured height (clamped to the recorded range and to this area).
        val focusHeightPx by remember(listState) {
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
        val maxDiscDp = kineticDiscFitDp(disc.maxDiameterDp, areaWidthDp, areaHeightDp, anchorDp)
        val discDp = min(kineticDiscFitDp(disc.diameterDp, areaWidthDp, areaHeightDp, anchorDp), maxDiscDp)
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
        val fadeFraction = (FADE_DP / areaHeightDp.coerceAtLeast(1f)).coerceIn(0.02f, 0.2f)
        val fadeBrush =
            remember(fadeFraction) {
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    fadeFraction to Color.Black,
                    1f - fadeFraction to Color.Black,
                    1f to Color.Transparent,
                )
            }
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy((KineticViewSpec.BLOCK_SPACING_DP * inputs.sizeScale).dp),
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
                    .then(
                        if (inputs.edgeFade) {
                            Modifier
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
                                }
                        } else {
                            Modifier
                        },
                    ),
        ) {
            items(count = blocks.size, key = { blocks[it].index }) { index ->
                val block = blocks[index]
                val f = focus
                val state =
                    if (block.isBackground) {
                        // A backing vocal is lit only while it is sung: the one state here that depends on the position itself.
                        val lit by remember(block) {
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
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(inputs.onProviderClick?.let { Modifier.clickable(onClick = it) } ?: Modifier)
                                .padding(top = 24.dp),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = browsing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.accent)
                    .clickable { browsing = false }
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            ) {
                Text(
                    text = inputs.resumeLabel,
                    color = palette.onAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private const val FADE_DP = 56f
private const val DEFAULT_BLOCK_HEIGHT_DP = 120f
