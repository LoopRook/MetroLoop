/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): one item of the Kinetic stage, a lyric block or an instrumental row (T27).
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.metroloop.lyrics.FluidBlurCache
import com.metrolist.shared.ui.metroloop.lyrics.core.KineticFalloff
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens

/** What every item of the stage shares for one frame. */
internal class KineticItemEnv(
    val metrics: KineticMetrics,
    val kit: KineticTypeKit,
    val measurer: TextMeasurer,
    val palette: KineticPaletteState,
    val positionMs: () -> Long,
    val browsing: Boolean,
    val blurOn: Boolean,
    val reducedMotion: Boolean,
    val seekEnabled: Boolean,
)

/**
 * The falloff, pop-in and cascade of one item, as a layer: alpha, scale and blur ease to the [KineticFalloff] values for [state]
 * (they change once per line, not per frame), the pop-in runs when the item becomes active, and the cascade shift is read in the
 * layer, so nothing here recomposes during a scroll.
 */
@Composable
private fun Modifier.kineticItemLayer(
    state: KineticBlockState,
    isBackground: Boolean,
    rtl: Boolean,
    env: KineticItemEnv,
    cascadeShift: () -> Float,
): Modifier {
    val reduced = env.reducedMotion
    val alpha by animateFloatAsState(
        KineticFalloff.alpha(state.distance, state.active, state.upcoming, synced = true, browsing = env.browsing),
        if (reduced) {
            snap()
        } else {
            tween(
                if (state.active) LyricsMotionTokens.KINETIC_ACTIVE_ALPHA_MS else LyricsMotionTokens.KINETIC_ALPHA_MS,
            )
        },
        label = "kineticAlpha",
    )
    val scale by animateFloatAsState(
        KineticFalloff.scale(state.distance, state.active, isBackground, synced = true, browsing = env.browsing),
        if (reduced) snap() else tween(LyricsMotionTokens.KINETIC_SETTLE_MS, easing = LyricsMotionTokens.KineticScrollEasing),
        label = "kineticScale",
    )
    val blurDp by animateFloatAsState(
        KineticFalloff.blurDp(state.distance, synced = true, blurEnabled = env.blurOn, browsing = env.browsing, active = state.active),
        if (reduced) snap() else tween(LyricsMotionTokens.KINETIC_BLUR_MS),
        label = "kineticBlur",
    )
    // Pop-in when the item becomes active, but not when the stage opens on it.
    val pop = remember { Animatable(1f) }
    val opened = remember { booleanArrayOf(false) }
    LaunchedEffect(state.active, reduced) {
        val first = !opened[0]
        opened[0] = true
        if (!state.active || reduced || first) {
            pop.snapTo(1f)
        } else {
            pop.snapTo(0f)
            pop.animateTo(1f, tween(LyricsMotionTokens.KINETIC_SETTLE_MS, easing = LinearEasing))
        }
    }
    val blurCache = remember { FluidBlurCache() }
    return graphicsLayer {
        val p = pop.value
        val s = scale * kineticPopScale(p)
        this.alpha = alpha
        scaleX = s
        scaleY = s
        translationY = cascadeShift() + kineticPopRise(p) * KineticViewSpec.POP_RISE_DP.dp.toPx()
        transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
        renderEffect = blurCache.effectFor(blurDp.dp.toPx())
    }
}

/**
 * One lyric block. It is measured once per width and drawn by hand every frame. Only the focus block and a backing vocal being sung
 * read the playback position while drawing; the others are drawn as fully sung (above the focus) or not yet sung (below it), so
 * they are not redrawn every frame.
 */
@Composable
internal fun KineticBlockItem(
    block: KineticBlock,
    state: KineticBlockState,
    isFocus: Boolean,
    env: KineticItemEnv,
    cascadeShift: () -> Float,
    onTap: () -> Unit,
    onLongPress: (() -> Unit)?,
) {
    val cache = remember(block, env.kit, env.metrics) { KineticBlockLayoutCache() }
    // 0: live (reads the position while drawing), 1: not sung yet, 2: sung.
    val drawMode =
        when {
            isFocus || state.active -> 0
            state.upcoming -> 1
            else -> 2
        }
    val positionMs = env.positionMs
    val lit = state.active
    val palette = env.palette
    val cursorMax = env.metrics.cursorMaxWidthDp
    val interaction = remember { MutableInteractionSource() }
    val description = block.rawText
    Layout(
        modifier =
            Modifier
                .fillMaxWidth()
                .kineticItemLayer(state, block.isBackground, block.isRtl, env, cascadeShift)
                .semantics { contentDescription = description }
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    enabled = env.seekEnabled || onLongPress != null,
                    onClick = { if (env.seekEnabled) onTap() },
                    onLongClick = onLongPress,
                ).drawBehind {
                    val measured = cache.peek() ?: return@drawBehind
                    val position =
                        when (drawMode) {
                            0 -> positionMs()
                            1 -> block.startMs - FAR_MS
                            else -> block.endMs + FAR_MS
                        }
                    drawKineticBlock(measured, block, position, lit, palette, cursorMax)
                },
        content = {},
    ) { _, constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val measured = cache.get(width) { measureKineticBlock(block, env.measurer, env.kit, env.metrics, this, width) }
        layout(measured.width, measured.height.coerceIn(constraints.minHeight, constraints.maxHeight)) {}
    }
}

/** Far enough from a block for every word to read as sung (or not yet). */
private const val FAR_MS = 60_000L

/**
 * An instrumental break: five bars that swing on a 1600 ms beat while the break is the focus, coloured with the accent. With motion
 * reduced they stand still and fill in turn. Tap seeks to the break.
 */
@Composable
internal fun KineticInstrumentalItem(
    block: KineticBlock,
    state: KineticBlockState,
    isFocus: Boolean,
    env: KineticItemEnv,
    cascadeShift: () -> Float,
    description: String,
    onTap: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val palette = env.palette
    val moving = !env.reducedMotion
    val positionMs = env.positionMs
    val heightDp = KineticViewSpec.INSTRUMENTAL_ROW_DP * env.kit.sizeScale
    Layout(
        modifier =
            Modifier
                .fillMaxWidth()
                .kineticItemLayer(state, isBackground = false, rtl = false, env = env, cascadeShift = cascadeShift)
                .semantics { contentDescription = description }
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    enabled = env.seekEnabled,
                    onClick = onTap,
                ).drawBehind {
                    val elapsed =
                        when {
                            isFocus -> positionMs() - block.startMs
                            state.upcoming -> 0L
                            else -> block.durationMs
                        }
                    val barWidth = KineticViewSpec.INSTRUMENTAL_BAR_WIDTH_DP.dp.toPx() * env.kit.sizeScale
                    val barGap = KineticViewSpec.INSTRUMENTAL_BAR_GAP_DP.dp.toPx() * env.kit.sizeScale
                    val maxHeight = KineticViewSpec.INSTRUMENTAL_BAR_MAX_DP.dp.toPx() * env.kit.sizeScale
                    val centerY = size.height / 2f
                    for (bar in 0 until KineticViewSpec.INSTRUMENTAL_BARS) {
                        val h = maxHeight * kineticInstrumentalBar(bar, elapsed, block.durationMs, moving && isFocus)
                        drawRoundRect(
                            color = palette.accent,
                            topLeft = Offset(bar * (barWidth + barGap), centerY - h / 2f),
                            size = Size(barWidth, h),
                            cornerRadius = CornerRadius(barWidth / 2f),
                        )
                    }
                },
        content = {},
    ) { _, constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        layout(width, heightDp.dp.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)) {}
    }
}
