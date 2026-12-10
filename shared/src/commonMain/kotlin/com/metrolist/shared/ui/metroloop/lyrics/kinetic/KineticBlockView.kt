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

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
 * The falloff and cascade of one lyric block, as a layer: alpha, scale and blur ease to the [KineticFalloff] values for [state]
 * (they change once per line, not per frame) and scale about the block's centre; the cascade shift is read in the layer, so nothing
 * here recomposes during a scroll.
 */
@Composable
private fun Modifier.kineticBlockLayer(
    state: KineticBlockState,
    isBackground: Boolean,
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
                easing = LyricsMotionTokens.KineticScrollEasing,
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
        if (reduced) snap() else tween(LyricsMotionTokens.KINETIC_BLUR_MS, easing = LyricsMotionTokens.KineticScrollEasing),
        label = "kineticBlur",
    )
    val blurCache = remember { FluidBlurCache() }
    return graphicsLayer {
        this.alpha = alpha
        scaleX = scale
        scaleY = scale
        translationY = cascadeShift()
        transformOrigin = TransformOrigin.Center
        renderEffect = blurCache.effectFor(blurDp.dp.toPx())
    }
}

/** Tap and long press, with the button role only when one of them does something. */
private fun Modifier.kineticClicks(
    interaction: MutableInteractionSource,
    description: String,
    onTap: (() -> Unit)?,
    onLongPress: (() -> Unit)?,
): Modifier {
    if (onTap == null && onLongPress == null) return semantics { contentDescription = description }
    return semantics { contentDescription = description }
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClick = { onTap?.invoke() },
            onLongClick = onLongPress,
        )
}

/**
 * One lyric block. It is measured once per width and drawn by hand every frame. Only the live blocks (the active block and the focus
 * block) read the playback position while drawing; the others are drawn settled (done above the focus, waiting below it), so they are
 * not redrawn every frame.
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
    val live = isFocus || state.active
    val active = state.active
    val done = !(state.upcoming || live)
    val positionMs = env.positionMs
    val palette = env.palette
    val interaction = remember { MutableInteractionSource() }
    Layout(
        modifier =
            Modifier
                .fillMaxWidth()
                .kineticBlockLayer(state, block.isBackground, env, cascadeShift)
                .kineticClicks(interaction, block.rawText, onTap.takeIf { env.seekEnabled }, onLongPress)
                .drawBehind {
                    val measured = cache.peek() ?: return@drawBehind
                    // Settled blocks do not depend on the position; pass their start so nothing here reads the clock.
                    val position = if (live) positionMs() else block.startMs
                    drawKineticBlock(measured, block, position, live, active, done, palette)
                },
        content = {},
    ) { _, constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val measured = cache.get(width) { measureKineticBlock(block, env.measurer, env.kit, env.metrics, this, width) }
        layout(measured.width, measured.height.coerceIn(constraints.minHeight, constraints.maxHeight)) {}
    }
}

/**
 * An instrumental break. As recorded: the row opens (52 dp, 380 ms) while the break is active or the focus, or while browsing, and
 * closes to nothing (320 ms) otherwise. Open, it shows five accent bars in an 88 x 34 dp box that scales from 0.78 and fades in with
 * the row (to 0.55 unless the break is active). Each bar swings on a 1600 ms sine, a little behind the one before, and grows and
 * brightens as its fifth of the break passes. Tap seeks to the break. Reduced motion holds the sine still (chosen).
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
    val active = state.active
    val open = kineticInstrumentalOpen(active, isFocus, env.browsing)
    val swell by animateFloatAsState(
        if (open) 1f else 0f,
        if (env.reducedMotion) {
            snap()
        } else {
            tween(
                if (active || isFocus) KineticViewSpec.INSTRUMENTAL_SWELL_ACTIVE_MS else KineticViewSpec.INSTRUMENTAL_SWELL_IDLE_MS,
                easing = LyricsMotionTokens.KineticScrollEasing,
            )
        },
        label = "kineticGapSwell",
    )
    val rowModifier =
        Modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = cascadeShift() }
    if (swell <= KineticViewSpec.INSTRUMENTAL_COLLAPSED) {
        Box(rowModifier.height(0.dp))
        return
    }
    Box(
        rowModifier
            .height((KineticViewSpec.INSTRUMENTAL_ROW_DP * swell).dp)
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(KineticViewSpec.INSTRUMENTAL_BOX_CORNER_DP.dp))
                .kineticClicks(interaction, description, onTap.takeIf { env.seekEnabled }, null)
                .padding(KineticViewSpec.INSTRUMENTAL_BOX_PAD_X_DP.dp, KineticViewSpec.INSTRUMENTAL_BOX_PAD_Y_DP.dp)
                .size(KineticViewSpec.INSTRUMENTAL_BOX_W_DP.dp, KineticViewSpec.INSTRUMENTAL_BOX_H_DP.dp)
                .graphicsLayer {
                    val s = KineticViewSpec.INSTRUMENTAL_SCALE_FROM + (1f - KineticViewSpec.INSTRUMENTAL_SCALE_FROM) * swell
                    scaleX = s
                    scaleY = s
                    alpha = if (active) swell else KineticViewSpec.INSTRUMENTAL_IDLE_ALPHA * swell
                }.drawBehind {
                    val clock = positionMs()
                    val duration = block.durationMs.coerceAtLeast(1L)
                    val progress = ((clock - block.startMs).toFloat() / duration).coerceIn(0f, 1f)
                    val gap = KineticViewSpec.INSTRUMENTAL_BAR_GAP_DP.dp.toPx()
                    val barWidth = kineticInstrumentalBarWidthDp(size.width / density).dp.toPx()
                    val corner = CornerRadius(KineticViewSpec.INSTRUMENTAL_BAR_CORNER_DP.dp.toPx())
                    for (bar in 0 until KineticViewSpec.INSTRUMENTAL_BARS) {
                        val fill = kineticInstrumentalBarFill(bar, progress)
                        val h = size.height * kineticInstrumentalBarHeight(bar, clock, fill, moving)
                        drawRoundRect(
                            color = palette.accent,
                            topLeft = Offset(bar * (barWidth + gap), (size.height - h) / 2f),
                            size = Size(barWidth, h),
                            cornerRadius = corner,
                            alpha = kineticInstrumentalBarAlpha(fill),
                        )
                    }
                },
        )
    }
}
