/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): turning the scroll target into pixels.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where a composed list item sits, in the same pixel space as the anchor (the list's viewport). */
data class KineticItemBounds(
    val index: Int,
    val topPx: Float,
    val heightPx: Float,
) {
    val centerPx: Float get() = topPx + heightPx / 2f
}

/** What the view does next to bring the target block to the anchor. */
sealed interface KineticScrollMove {
    /** Already there (within [KineticScroll.MIN_DELTA_PX]). Do nothing. */
    data object None : KineticScrollMove

    /**
     * `animateScrollBy(deltaPx, tween(durationMs, KineticScrollEasing))`. [spanMs] is how long the stagger needs to finish
     * (the move plus the longest delay), for [com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens.cascadeOffset].
     */
    data class Animate(
        val deltaPx: Float,
        val durationMs: Int,
        val spanMs: Int,
    ) : KineticScrollMove

    /**
     * The target is not composed, so its position is unknown. `animateScrollToItem(index)` (or `scrollToItem` for the very
     * first placement), then plan again next frame and correct with a [KineticScroll.CORRECTION_MS] tween.
     */
    data class JumpThenCorrect(
        val index: Int,
        val correctionMs: Int,
    ) : KineticScrollMove
}

object KineticScroll {
    /** A move shorter than this is not worth animating. */
    const val MIN_DELTA_PX = 1.5f

    /** Tween of the correction after jumping to an item that was not composed. */
    const val CORRECTION_MS = 260
}

/**
 * Pixels for a scroll. [visible] are the items the list has composed, [anchorCenterPx] is where the focus block's centre
 * should sit (the disc centre). The delta is `item centre - anchor`, the duration is the target's lead, as recorded.
 */
fun planKineticScroll(
    target: KineticScrollTarget,
    visible: List<KineticItemBounds>,
    anchorCenterPx: Float,
): KineticScrollMove {
    if (target.index < 0) return KineticScrollMove.None
    val item =
        visible.firstOrNull { it.index == target.index }
            ?: return KineticScrollMove.JumpThenCorrect(target.index, KineticScroll.CORRECTION_MS)
    val delta = item.centerPx - anchorCenterPx
    if (abs(delta) <= KineticScroll.MIN_DELTA_PX) return KineticScrollMove.None
    val span =
        LyricsMotionTokens
            .cascadeSpanMs(target.leadMs.toFloat(), LyricsMotionTokens.KINETIC_STAGGER_STEPS, LyricsMotionTokens.KINETIC_STAGGER_STEP)
            .roundToInt()
    return KineticScrollMove.Animate(delta, target.leadMs, span)
}
