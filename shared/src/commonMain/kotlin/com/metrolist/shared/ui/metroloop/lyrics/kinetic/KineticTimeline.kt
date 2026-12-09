/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): which block is active and where the stage scrolls.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import kotlin.math.abs

/** What the falloff tables need to know about one block at one moment. [upcoming] is never true for an [active] block. */
data class KineticBlockState(
    /** Blocks between this one and the focus block (always 0 or more). */
    val distance: Int,
    val active: Boolean,
    /** Not sung yet: it comes after the focus block and is not lit. */
    val upcoming: Boolean,
)

/**
 * The answer of one position lookup, to be shared by every block of a frame ([KineticTimeline.focusAt]).
 * [active] is the last non-background block that has started, or [KineticTimeline.NONE] before the first.
 * [focus] is what the stage centres on: [active], or the first lyric block before the song starts.
 */
data class KineticFocus(
    val active: Int,
    val focus: Int,
)

/** Where to scroll and how long the move takes: block [index] over [leadMs] (460..600 ms). */
data class KineticScrollTarget(
    val index: Int,
    val leadMs: Int,
)

/**
 * Looks things up in a plan by playback position. Every function is stateless, so a seek backwards, a skip or a
 * pause needs no special case: the answer depends only on the position given.
 *
 * **Per-frame contract.** Build the plan and this object once (`remember(blocks) { KineticTimeline(blocks) }`),
 * then per frame call [focusAt] **once** and pass the result to [stateOf] for each visible block. Every lookup is a
 * binary search, with no allocation except the small result objects.
 *
 * Focus rule: the focus block is the last block (a lyric line or an instrumental break, never a backing vocal) that
 * has started. It stays the focus until the next one starts, so a short silence does not blank the stage. Before the
 * first block there is no active block ([NONE]) and the stage shows the first lyric block as the focus.
 */
class KineticTimeline(
    val blocks: List<KineticBlock>,
) {
    private val focusIndexes: IntArray = blocks.indices.filter { !blocks[it].isBackground }.toIntArray()
    private val focusStarts: LongArray = LongArray(focusIndexes.size) { blocks[focusIndexes[it]].startMs }

    /** The block index of the last non-background block that started at or before [positionMs], or [NONE]. */
    fun activeBlockIndex(positionMs: Long): Int {
        var lo = 0
        var hi = focusStarts.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (focusStarts[mid] <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (found < 0) NONE else focusIndexes[found]
    }

    /** The focus for drawing: [activeBlockIndex], or the first lyric block before the song starts. [NONE] when there is none. */
    fun focusIndex(positionMs: Long): Int = focusAt(positionMs).focus

    /** One lookup for the whole frame. */
    fun focusAt(positionMs: Long): KineticFocus {
        val active = activeBlockIndex(positionMs)
        val focus = if (active != NONE) active else focusIndexes.firstOrNull() ?: NONE
        return KineticFocus(active, focus)
    }

    /** Whether block [index] is lit at [positionMs]. A backing vocal is lit only while it is sung; the others while focus. */
    fun isActive(
        index: Int,
        positionMs: Long,
    ): Boolean = isActive(index, activeBlockIndex(positionMs), positionMs)

    private fun isActive(
        index: Int,
        active: Int,
        positionMs: Long,
    ): Boolean {
        val block = blocks.getOrNull(index) ?: return false
        return if (block.isBackground) positionMs >= block.startMs && positionMs < block.endMs else active == index
    }

    /** The state of one block for a frame: use the [focus] from one [focusAt] call. */
    fun stateOf(
        index: Int,
        focus: KineticFocus,
        positionMs: Long,
    ): KineticBlockState {
        val active = isActive(index, focus.active, positionMs)
        return KineticBlockState(
            distance = if (focus.focus == NONE) 0 else abs(index - focus.focus),
            active = active,
            upcoming = !active && focus.focus != NONE && index > focus.focus,
        )
    }

    fun stateOf(
        index: Int,
        positionMs: Long,
    ): KineticBlockState = stateOf(index, focusAt(positionMs), positionMs)

    /**
     * How long the scroll to the next block takes: the silence between the end of block [activeIndex] and the start of the
     * next non-background block, kept within 460..600 ms. The last block, an overlap and the lead-in use the shortest.
     */
    fun scrollLeadMs(activeIndex: Int): Int {
        val block = blocks.getOrNull(activeIndex) ?: return LyricsMotionTokens.KINETIC_SCROLL_LEAD_MIN_MS
        var lo = 0
        var hi = focusIndexes.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (focusIndexes[mid] > activeIndex) hi = mid else lo = mid + 1
        }
        val gap = if (lo >= focusIndexes.size) 0L else focusStarts[lo] - block.endMs
        return LyricsMotionTokens.kineticScrollLeadMs(gap)
    }

    /**
     * The block to scroll to at [positionMs]: the focus looked up one lead ahead, so the scroll lands as the line starts,
     * and the lead, which is also the duration of the move. Turn it into pixels with [planKineticScroll].
     */
    fun scrollTarget(positionMs: Long): KineticScrollTarget {
        val lead = scrollLeadMs(activeBlockIndex(positionMs))
        return KineticScrollTarget(focusIndex(positionMs + lead), lead)
    }

    /** The index of [scrollTarget]. */
    fun scrollTargetIndex(positionMs: Long): Int = scrollTarget(positionMs).index

    companion object {
        const val NONE = -1
    }
}
