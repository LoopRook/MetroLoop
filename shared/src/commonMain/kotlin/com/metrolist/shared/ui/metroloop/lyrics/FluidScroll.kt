/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Fluid lyrics style (T25): the scroll. The list follows the focus row with a tween of the scroll lead, and the rows below trail
 * behind by a few steps (a cascade) that catch up at the end. Style design after Obsidian Music v3.5.1 by Varun
 * (github.com/Varun7009); re-implemented from recorded parameters, no source copied.
 *
 * Metrolist's own scroll helpers (`LyricsScrollShifter`, `LyricsSyncEngine`) work on its own list items, so Fluid keeps this small
 * rule itself instead of editing `components/lyrics`.
 */

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import kotlinx.coroutines.isActive
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/** The extra vertical shift of each row while a cascading scroll runs. Rows read it in the draw phase, so it never recomposes. */
@Stable
internal class FluidCascade {
    private var running by mutableStateOf(false)
    private var elapsedMs by mutableFloatStateOf(0f)
    private var deltaPx = 0f
    private var focusIndex = 0
    private var forward = true
    private var durationMs = 1f

    fun begin(
        delta: Float,
        focus: Int,
        isForward: Boolean,
        duration: Int,
    ) {
        deltaPx = delta
        focusIndex = focus
        forward = isForward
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

    /** The shift of row [index] in px: `delta * (E(t / dur) - E((t - delay) / dur))`, with the delay set by how far behind the focus it is. */
    fun offsetFor(index: Int): Float {
        if (!running) return 0f
        val steps = fluidCascadeSteps(index, focusIndex, forward)
        if (steps == 0) return 0f
        val delay =
            LyricsMotionTokens.staggerDelayFraction(
                steps,
                LyricsMotionTokens.FLUID_STAGGER_STEPS,
                LyricsMotionTokens.FLUID_STAGGER_STEP,
            )
        return LyricsMotionTokens.cascadeOffset(deltaPx, elapsedMs, durationMs, delay, LyricsMotionTokens.FluidEasing)
    }
}

private fun LazyListState.offsetOf(index: Int): Int? = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset

/** True when row [index] is at least partly on screen (not just inside the empty padding below the last line). */
internal fun LazyListState.isRowVisible(index: Int): Boolean {
    val info = layoutInfo
    return info.visibleItemsInfo.any {
        it.index == index && fluidRowOnScreen(it.offset, it.size, info.beforeContentPadding, info.viewportSize.height)
    }
}

/** How long the scroll keeps the focus row in place after it arrives: long enough for a gap row to swell open or collapse. */
internal const val FLUID_HOLD_MS = 1500f

/** Scrolls by [px]; false when a drag or another scroll took the list over (stop following), and rethrows if this job was cancelled. */
private suspend fun LazyListState.followBy(px: Float): Boolean =
    try {
        scrollBy(px)
        true
    } catch (e: CancellationException) {
        if (!coroutineContext.isActive) throw e
        false
    }

/**
 * Brings row [index] to the focus position, then keeps it there for [FLUID_HOLD_MS]. It snaps when motion is reduced or the row is
 * not on screen (a seek far away). Otherwise it eases over [durationMs] with the Fluid curve, re-measuring the target on every
 * frame so a row that collapses above it (an instrumental gap) cannot make the scroll overshoot, and runs the cascade until the
 * last row has caught up. The hold that follows corrects any later shift, such as a gap row finishing its swell or collapse.
 */
internal suspend fun runFluidScroll(
    state: LazyListState,
    index: Int,
    durationMs: Int,
    reducedMotion: Boolean,
    cascade: FluidCascade,
) {
    val first = state.offsetOf(index)
    if (fluidShouldSnap(reducedMotion, first != null) || first == null) {
        cascade.end()
        state.scrollToItem(index)
        holdFocus(state, index)
        return
    }
    val delta = first.toFloat()
    if (abs(delta) >= 1f && !chaseFocus(state, index, delta, durationMs, cascade)) return
    holdFocus(state, index)
}

/** The eased chase. False when something took the list over. */
private suspend fun chaseFocus(
    state: LazyListState,
    index: Int,
    delta: Float,
    durationMs: Int,
    cascade: FluidCascade,
): Boolean {
    cascade.begin(delta, index, delta > 0f, durationMs)
    val spanMs =
        LyricsMotionTokens.cascadeSpanMs(
            durationMs.toFloat(),
            LyricsMotionTokens.FLUID_STAGGER_STEPS,
            LyricsMotionTokens.FLUID_STAGGER_STEP,
        )
    try {
        val startNs = withFrameNanos { it }
        var previous = 0f
        while (true) {
            val nowNs = withFrameNanos { it }
            val elapsed = (nowNs - startNs) / 1_000_000f
            val eased = LyricsMotionTokens.FluidEasing.transform((elapsed / durationMs).coerceIn(0f, 1f))
            cascade.update(elapsed)
            val remaining = state.offsetOf(index)?.toFloat() ?: return true
            val step = fluidChaseStep(remaining, previous, eased)
            if (step != 0f && !state.followBy(step)) return false
            previous = eased
            if (elapsed >= spanMs) return true
        }
    } finally {
        cascade.end()
    }
}

/** Keeps row [index] at the focus position for [FLUID_HOLD_MS], one small correction per frame, and nothing when it is in place. */
private suspend fun holdFocus(
    state: LazyListState,
    index: Int,
) {
    val startNs = withFrameNanos { it }
    while (true) {
        val nowNs = withFrameNanos { it }
        if ((nowNs - startNs) / 1_000_000f >= FLUID_HOLD_MS) return
        val remaining = state.offsetOf(index)?.toFloat() ?: return
        if (abs(remaining) >= 1f && !state.followBy(remaining)) return
    }
}
