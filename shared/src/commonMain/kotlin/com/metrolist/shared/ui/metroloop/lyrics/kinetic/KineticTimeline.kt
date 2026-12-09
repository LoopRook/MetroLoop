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

/** What the falloff tables need to know about one block at one moment. */
data class KineticBlockState(
    /** Blocks between this one and the focus block (always 0 or more). */
    val distance: Int,
    val active: Boolean,
    /** Not sung yet: it comes after the focus block. */
    val upcoming: Boolean,
)

/**
 * Looks things up in a plan by playback position. Every function is stateless, so a seek backwards, a skip or a
 * pause needs no special case: the answer depends only on the position given.
 *
 * Focus rule: the focus block is the last block (a lyric line or an instrumental break, never a backing vocal) that
 * has started. It stays the focus until the next one starts, so a short silence does not blank the stage. Before the
 * first block there is no active block ([NONE]) and the stage shows the first block as the focus.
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

    /** The focus for drawing: [activeBlockIndex], or the first block before the song starts. [NONE] only for an empty plan. */
    fun focusIndex(positionMs: Long): Int {
        val active = activeBlockIndex(positionMs)
        return if (active != NONE) {
            active
        } else if (blocks.isEmpty()) {
            NONE
        } else {
            focusIndexes.firstOrNull() ?: 0
        }
    }

    /** Whether block [index] is lit at [positionMs]. A backing vocal is lit only while it is sung; the others while focus. */
    fun isActive(
        index: Int,
        positionMs: Long,
    ): Boolean {
        val block = blocks.getOrNull(index) ?: return false
        return if (block.isBackground) positionMs >= block.startMs && positionMs < block.endMs else activeBlockIndex(positionMs) == index
    }

    fun stateOf(
        index: Int,
        positionMs: Long,
    ): KineticBlockState {
        val focus = focusIndex(positionMs)
        return KineticBlockState(
            distance = if (focus == NONE) 0 else abs(index - focus),
            active = isActive(index, positionMs),
            upcoming = focus != NONE && index > focus,
        )
    }

    /**
     * How long the scroll to the next block takes: the silence between the end of block [activeIndex] and the start of the
     * next non-background block, kept within 460..600 ms. The last block, an overlap and the lead-in use the shortest.
     */
    fun scrollLeadMs(activeIndex: Int): Int {
        val block = blocks.getOrNull(activeIndex) ?: return LyricsMotionTokens.KINETIC_SCROLL_LEAD_MIN_MS
        val nextSlot = focusIndexes.indexOfFirst { it > activeIndex }
        val gap = if (nextSlot < 0) 0L else focusStarts[nextSlot] - block.endMs
        return LyricsMotionTokens.kineticScrollLeadMs(gap)
    }

    /** The block to scroll to at [positionMs]: the focus looked up [scrollLeadMs] ahead, so the scroll lands as the line starts. */
    fun scrollTargetIndex(positionMs: Long): Int = focusIndex(positionMs + scrollLeadMs(activeBlockIndex(positionMs)))

    companion object {
        const val NONE = -1
    }
}
