/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Fluid lyrics style (T25): the pure rules, so they are tested on the JVM. Which rows are lit, where the list scrolls, how a
 * scroll chases its target, the gap dots, the backing-vocal window, the blur choice and the browse timer.
 * Style design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded parameters, no source
 * copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics

import com.metrolist.shared.ui.metroloop.lyrics.core.FluidFalloff
import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import kotlin.math.abs

/** How far back an earlier line can still be lit by an overlap. A held line more than this many rows back is not considered. */
internal const val FLUID_ACTIVE_LOOKBACK = 8

/** Rows farther than this from the lit line are not blurred: they are rarely on screen, and each blur costs a render pass. */
internal const val FLUID_BLUR_MAX_DISTANCE = 6

/** The index of the row that started last at [positionMs], or -1 before the first row. Rows are in time order. */
internal fun fluidLatestStarted(
    rows: List<StyledRow>,
    positionMs: Long,
): Int {
    var low = 0
    var high = rows.size - 1
    var found = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (rows[mid].startMs <= positionMs) {
            found = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return found
}

/**
 * The rows that are lit at [positionMs]. The row that started last is always lit (a line stays lit through a short pause until
 * the next one starts); an earlier row is lit only while the position is inside its own [startMs, endMs), which is how overlapping
 * lines and backing vocals stay lit together. A gap row is lit only inside its own span. Before the first row nothing is lit.
 */
internal fun fluidActiveRows(
    rows: List<StyledRow>,
    positionMs: Long,
): List<Int> {
    val latest = fluidLatestStarted(rows, positionMs)
    if (latest < 0) return emptyList()
    val active = ArrayList<Int>(2)
    for (i in maxOf(0, latest - FLUID_ACTIVE_LOOKBACK) until latest) {
        if (positionMs < rows[i].endMs && rows[i].startMs <= positionMs) active.add(i)
    }
    active.add(latest)
    return active
}

/**
 * The same lit rows as [fluidActiveRows], packed in a Long so the per-frame check allocates nothing: the row that started last
 * (plus one) above bit 8, and bit k set when row `latest - 1 - k` is also lit. Equal masks mean equal lit rows.
 */
internal fun fluidActiveMask(
    rows: List<StyledRow>,
    positionMs: Long,
): Long {
    val latest = fluidLatestStarted(rows, positionMs)
    if (latest < 0) return 0L
    var bits = 0L
    for (k in 0 until FLUID_ACTIVE_LOOKBACK) {
        val i = latest - 1 - k
        if (i < 0) break
        if (positionMs < rows[i].endMs) bits = bits or (1L shl k)
    }
    return ((latest + 1).toLong() shl 8) or bits
}

/** Whether row [index] is lit under [mask] from [fluidActiveMask]. */
internal fun fluidIsActive(
    mask: Long,
    index: Int,
): Boolean {
    val latest = (mask shr 8).toInt() - 1
    if (latest < 0 || index > latest) return false
    if (index == latest) return true
    val k = latest - 1 - index
    return k < FLUID_ACTIVE_LOOKBACK && (mask and (1L shl k)) != 0L
}

/** The row the lit line is: the one that started last, or 0 before the first row (the first line waits at the focus position). */
internal fun fluidPrimaryIndex(
    rows: List<StyledRow>,
    positionMs: Long,
): Int = fluidLatestStarted(rows, positionMs).coerceAtLeast(0)

/**
 * How long the scroll to the row after [index] runs: the silence between this row's end and the next one's start, kept in
 * 350..500 ms. The last row, and a row that overlaps the next, use the 350 ms default.
 */
internal fun fluidScrollLeadMs(
    rows: List<StyledRow>,
    index: Int,
): Int {
    val current = rows.getOrNull(index) ?: return LyricsMotionTokens.FLUID_SCROLL_LEAD_MIN_MS
    val next = rows.getOrNull(index + 1) ?: return LyricsMotionTokens.FLUID_SCROLL_LEAD_MIN_MS
    return LyricsMotionTokens.fluidScrollLeadMs(next.startMs - current.endMs)
}

/**
 * The row the list scrolls to at [positionMs]: the lit row as it will be one scroll-lead from now, so the scroll finishes when the
 * next line starts. The lead is the one for the row that is lit now.
 */
internal fun fluidFocusIndex(
    rows: List<StyledRow>,
    positionMs: Long,
): Int {
    if (rows.isEmpty()) return 0
    val lead = fluidScrollLeadMs(rows, fluidLatestStarted(rows, positionMs))
    return fluidPrimaryIndex(rows, positionMs + lead)
}

/** The distance used for a row's alpha, blur and scale: 0 for a lit row, else how many rows it is from the lit line. */
internal fun fluidVisualDistance(
    index: Int,
    primaryIndex: Int,
    active: Boolean,
): Int = if (active) 0 else abs(index - primaryIndex)

/**
 * The blur radius of a row in dp. Zero when blur is off, the platform cannot blur, the user is browsing, the row is lit or the row
 * is beyond [FLUID_BLUR_MAX_DISTANCE]. The steps come from the recorded falloff.
 */
internal fun fluidBlurDp(
    distance: Int,
    active: Boolean,
    blurEnabled: Boolean,
    browsing: Boolean,
    platformBlur: Boolean,
): Float {
    if (!platformBlur || distance > FLUID_BLUR_MAX_DISTANCE) return 0f
    return FluidFalloff.blurDp(distance = distance, synced = true, blurEnabled = blurEnabled, browsing = browsing, active = active)
}

/** One frame of a scroll that chases a target that can move (a gap row collapsing shifts the rows under it). */
internal fun fluidChaseStep(
    remainingPx: Float,
    previousEased: Float,
    eased: Float,
): Float {
    if (previousEased >= 1f) return remainingPx
    if (eased >= 1f) return remainingPx
    val fraction = ((eased - previousEased) / (1f - previousEased)).coerceIn(0f, 1f)
    return remainingPx * fraction
}

/** How many steps behind the focus a row trails during a cascading scroll (0..3). Rows already past the focus do not trail. */
internal fun fluidCascadeSteps(
    index: Int,
    focusIndex: Int,
    forward: Boolean,
): Int {
    val ahead = if (forward) index - focusIndex else focusIndex - index
    return ahead.coerceIn(0, LyricsMotionTokens.FLUID_STAGGER_STEPS)
}

/** True when the scroll must jump instead of animating: reduced motion, the target is not on screen, or the list has not scrolled yet. */
internal fun fluidShouldSnap(
    reducedMotion: Boolean,
    targetVisible: Boolean,
): Boolean = reducedMotion || !targetVisible

/**
 * Browse mode ends after 600 ms with the lit row on screen, or after 5000 ms whatever is on screen, counted from the last touch.
 */
internal fun fluidBrowseShouldEnd(
    sinceInteractionMs: Long,
    litRowVisible: Boolean,
): Boolean =
    if (litRowVisible) {
        sinceInteractionMs >= LyricsMotionTokens.FLUID_BROWSE_RETURN_MS
    } else {
        sinceInteractionMs >= FLUID_BROWSE_FALLBACK_MS
    }

internal const val FLUID_BROWSE_FALLBACK_MS = 5000L

/** How much of an instrumental gap has passed, 0..1, from the first dot to the last. */
internal fun fluidGapFill(
    startMs: Long,
    endMs: Long,
    positionMs: Long,
): Float {
    val span = endMs - startMs
    if (span <= 0L) return 1f
    return ((positionMs - startMs).toFloat() / span).coerceIn(0f, 1f)
}

/** Dot [dotIndex] (0..2) fills in turn: `clamp(3 * fill - i, 0, 1) * 0.75 + 0.25`. */
internal fun fluidGapDotAlpha(
    fill: Float,
    dotIndex: Int,
): Float = (3f * fill - dotIndex).coerceIn(0f, 1f) * 0.75f + 0.25f

/** Whether a backing-vocal line is shown at [positionMs]: from [FluidSpec.BACKING_LEAD_MS] before it starts until it ends. */
internal fun fluidBackingOpen(
    backing: StyledLine,
    positionMs: Long,
): Boolean = positionMs >= backing.startMs - FluidSpec.BACKING_LEAD_MS && positionMs < backing.endMs

/** The extra padding in dp of a duet lane: with an end lane in the song, start lines leave room on the end side and the reverse. */
internal data class FluidLanePadding(
    val startDp: Int,
    val endDp: Int,
)

internal fun fluidLanePadding(
    align: LineAlign,
    songHasEndLane: Boolean,
): FluidLanePadding =
    if (!songHasEndLane) {
        FluidLanePadding(0, 0)
    } else {
        when (align) {
            LineAlign.END -> FluidLanePadding(FluidSpec.LANE_PADDING_DP, 0)
            LineAlign.START -> FluidLanePadding(0, FluidSpec.LANE_PADDING_DP)
            LineAlign.CENTER -> FluidLanePadding(0, 0)
        }
    }

/** True when any line sits on the end lane, which is what turns the duet padding on. */
internal fun fluidSongHasEndLane(rows: List<StyledRow>): Boolean = rows.any { it is StyledRow.Line && it.line.align == LineAlign.END }

/**
 * Whether a row is on screen. [offset] is the row's offset from the list's content start (as in `LazyListItemInfo.offset`), so on
 * screen it sits [beforeContentPadding] lower. A row that only sits in the empty space below the last line, or above the first,
 * is not counted.
 */
internal fun fluidRowOnScreen(
    offset: Int,
    size: Int,
    beforeContentPadding: Int,
    viewportHeight: Int,
): Boolean {
    val top = offset + beforeContentPadding
    return top + size > 0 && top < viewportHeight
}

/**
 * Room in dp that a line keeps for its glow and blur on each side: on the side it is aligned to (start for START, end for END, both
 * for CENTER), where the text sits near the edge and a 6 dp glow or a blur would otherwise be cut.
 */
internal fun fluidEdgeRoom(align: LineAlign): FluidLanePadding =
    when (align) {
        LineAlign.START -> FluidLanePadding(FluidSpec.GLOW_ROOM_DP, 0)
        LineAlign.END -> FluidLanePadding(0, FluidSpec.GLOW_ROOM_DP)
        LineAlign.CENTER -> FluidLanePadding(FluidSpec.GLOW_ROOM_DP, FluidSpec.GLOW_ROOM_DP)
    }
