/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the pure rules of the Kinetic view (T27): the anchor, the edge fade, text fitting,
 * the word look (progress, box, outline, pop), the cursor, the cascade, browse, the instrumental row and the disc.
 * Re-implemented from recorded parameters; no Obsidian source copied. Everything here is plain maths, tested on the JVM.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.ui.components.lyrics.words.isSameLyricsText
import com.metrolist.shared.ui.components.lyrics.words.romanizedSyllableText
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import com.metrolist.shared.ui.metroloop.lyrics.core.ScriptProfile
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The numbers of the Kinetic view. The recorded ones carry their place in the recording in `KineticViewSpecTest`; the few the
 * recording does not give are marked "chosen" and listed in the T27 report.
 */
internal object KineticViewSpec {
    // Layout.

    /** The disc centre (and the focus line) sits in the middle of the free height, which is never taken as less than this. */
    const val ANCHOR_MIN_FREE_DP = 180f

    /** Padding of every lyric block: 8 dp at the sides, 12 dp above and below. */
    const val BLOCK_PAD_X_DP = 8f
    const val BLOCK_PAD_Y_DP = 12f

    /** Chosen: the space between two blocks (the recorded value sits in a method that was not recovered). */
    const val BLOCK_SPACING_DP = 0f

    /** The last row of a block is never fitted narrower than this, whatever the cursor reserve. */
    const val LAST_ROW_MIN_DP = 110f

    // Type.

    /** Letter spacing of Latin display words. */
    const val DISPLAY_LETTER_SPACING_SP = -1.1f

    /** Non-Latin display words: line height as a multiple of the size. */
    const val SYSTEM_LINE_HEIGHT = 1.38f

    /** Connector words: line height as a multiple of the size, letter spacing, top padding and ink alpha. */
    const val CONNECTOR_LINE_HEIGHT = 1.15f
    const val CONNECTOR_LETTER_SPACING_SP = 0.2f
    const val CONNECTOR_TOP_PAD_DP = 2f
    const val CONNECTOR_ALPHA = 0.92f

    /** An outlined word before it lights. */
    const val OUTLINE_REST_ALPHA = 0.72f

    // Word look.

    /** Word progress of every word outside the active and focus blocks. */
    const val PROGRESS_AT_REST = 0.85f

    /** Boxed words: padding for Latin words and words with combining marks, padding for the others, and the corner. */
    const val BOX_PAD_X_LATIN_DP = 10f
    const val BOX_PAD_Y_LATIN_DP = 4f
    const val BOX_PAD_X_DP = 8f
    const val BOX_PAD_Y_DP = 3f
    const val BOX_CORNER_DP = 6f

    /** The box is drawn once the eased fill passes this. */
    const val BOX_MIN_FILL = 0.01f

    /** Per-word pop: the scale goes 0.95 -> 1.02 while the progress goes 0.01 -> 0.35, then is 1. */
    const val POP_SCALE_FROM = 0.95f
    const val POP_SCALE_GAIN = 0.07f
    const val POP_SCALE_START = 0.01f
    const val POP_SCALE_END = 0.35f

    /** Per-word pop: alpha dip and rise (10 dp, 6 dp for connectors), both times the pre-beat dip factor. */
    const val POP_ALPHA_DIP = 0.48f
    const val POP_RISE_DP = 10f
    const val POP_RISE_CONNECTOR_DP = 6f

    /** The pre-beat dip factor for a synced lyric: the recording sets its target to 0, so only the scale part of the pop shows. */
    const val PRE_BEAT_DIP_SYNCED = 0f

    // Cursor.

    const val CURSOR_CORNER_DP = 3f
    const val CURSOR_BLOCK_SHARE = 0.18f
    const val CURSOR_TAIL_SHARE = 0.82f
    const val CURSOR_TAIL_MS = 420f
    const val CURSOR_MIN_BLOCK_MS = 300L

    // Edge fade (dp beyond the status bar, the top clearance, the bottom clearance and the navigation bar).

    const val FADE_TOP_START_DP = 34f
    const val FADE_TOP_FULL_DP = 64f
    const val FADE_BOTTOM_FULL_DP = 68f
    const val FADE_BOTTOM_END_DP = 36f

    // Text size setting (MetroLoop's own addition: the recording has no text size setting).

    /** Chosen: Metrolist's text-size setting divided by its default, kept in this range. */
    const val TEXT_SIZE_REFERENCE_SP = 36f
    const val MIN_SIZE_SCALE = 0.6f
    const val MAX_SIZE_SCALE = 1.6f

    // Instrumental row.

    const val INSTRUMENTAL_ROW_DP = 52f
    const val INSTRUMENTAL_SWELL_ACTIVE_MS = 380
    const val INSTRUMENTAL_SWELL_IDLE_MS = 320
    const val INSTRUMENTAL_COLLAPSED = 0.01f
    const val INSTRUMENTAL_BOX_W_DP = 88f
    const val INSTRUMENTAL_BOX_H_DP = 34f
    const val INSTRUMENTAL_BOX_PAD_X_DP = 18f
    const val INSTRUMENTAL_BOX_PAD_Y_DP = 8f
    const val INSTRUMENTAL_BOX_CORNER_DP = 14f
    const val INSTRUMENTAL_SCALE_FROM = 0.78f
    const val INSTRUMENTAL_IDLE_ALPHA = 0.55f
    const val INSTRUMENTAL_BARS = 5
    const val INSTRUMENTAL_BAR_GAP_DP = 8f
    const val INSTRUMENTAL_BAR_MIN_WIDTH_DP = 4f
    const val INSTRUMENTAL_BAR_CORNER_DP = 3f
    const val INSTRUMENTAL_PERIOD_MS = 1600L
    const val INSTRUMENTAL_PHASE_STEP = 0.72f
    const val INSTRUMENTAL_BASE = 0.32f
    const val INSTRUMENTAL_WAVE = 0.42f
    const val INSTRUMENTAL_FILL = 0.26f
    const val INSTRUMENTAL_MIN = 0.26f
    const val INSTRUMENTAL_ALPHA_BASE = 0.28f
    const val INSTRUMENTAL_ALPHA_FILL = 0.72f

    // Disc and backdrop.

    const val DISC_DEGREES_PER_SECOND = 12f
    const val DISC_MAX_STEP_S = 0.1f
    const val DISC_ART_SCALE = 1.04f
    const val DISC_BLUR_DP = 8f
    const val DISC_TINT_INNER = 0.4f
    const val DISC_TINT_MIDDLE = 0.28f
    const val DISC_SHADE_OUTER = 0.14f
    const val HALO_SIZE_FACTOR = 1.24f
    const val HALO_ACCENT_ALPHA = 0.28f
    const val HALO_GLOW_ALPHA = 0.16f
    const val WASH_TINT_ALPHA = 0.5f
    const val WASH_ACCENT_ALPHA = 0.14f
    const val WASH_RADIUS = 0.52f

    /** Track change: the old disc shrinks and fades over the first 48%, the new one grows from 34%. */
    const val MORPH_MS = 720
    const val MORPH_OUT_END = 0.48f
    const val MORPH_OUT_FADE_FROM = 0.35f
    const val MORPH_IN_FROM = 0.34f
    const val MORPH_IN_FADE = 0.28f

    /** Chosen: frames the lyrics area must stay still before the list is corrected to the moved anchor. */
    const val ANCHOR_SETTLE_FRAMES = 2

    /**
     * The dark edges behind the system bars: a top box 64 dp + the top clearance tall, a bottom box 76 dp + the bottom clearance
     * tall; black, then black at 0.86, then nothing.
     */
    const val EDGE_SHADOW_TOP_DP = 64f
    const val EDGE_SHADOW_BOTTOM_DP = 76f
    const val EDGE_SHADOW_SOFT_ALPHA = 0.86f
}

/** Text size scale from Metrolist's lyrics text size (default 36 sp gives 1). */
internal fun kineticSizeScale(lyricsTextSizeSp: Float): Float =
    (lyricsTextSizeSp / KineticViewSpec.TEXT_SIZE_REFERENCE_SP).coerceIn(KineticViewSpec.MIN_SIZE_SCALE, KineticViewSpec.MAX_SIZE_SCALE)

/**
 * Cells per row for the planner at a text size: bigger text breaks rows sooner, so rows still fit without shrinking. The planner
 * clamps the result to 10..28.
 */
internal fun kineticMaxCharsPerRow(
    presetMaxChars: Int,
    sizeScale: Float,
): Int = (presetMaxChars / sizeScale.coerceAtLeast(0.1f)).roundToInt()

/**
 * Where the disc centre and the focus line sit, in dp from the top of the window: the middle of the height left between the top
 * and bottom clearances (taken as at least [KineticViewSpec.ANCHOR_MIN_FREE_DP]).
 */
internal fun kineticAnchorYDp(
    metrics: KineticMetrics,
    windowHeightDp: Float,
): Float {
    val free = max(windowHeightDp - metrics.topClearanceDp - metrics.bottomClearanceDp, KineticViewSpec.ANCHOR_MIN_FREE_DP)
    return metrics.topClearanceDp + free / 2f
}

/**
 * The four stops of the edge fade over a list [heightPx] tall that starts at the top of the window, as fractions of that height:
 * clear above [topStartPx], opaque from [topFullPx] to [bottomFullPx] from the bottom, clear below [bottomEndPx] from the bottom.
 * Clamped as recorded, so the stops always rise and leave room for the text.
 */
internal fun kineticEdgeFadeStops(
    heightPx: Float,
    topStartPx: Float,
    topFullPx: Float,
    bottomFullPx: Float,
    bottomEndPx: Float,
): FloatArray {
    val h = heightPx.coerceAtLeast(1f)
    val a = (topStartPx / h).coerceIn(0f, 0.3f)
    val b = (topFullPx / h).coerceIn(a + 0.02f, 0.42f)
    val c = (1f - bottomFullPx / h).coerceIn(0.12f + b, 0.9f)
    val d = (1f - bottomEndPx / h).coerceIn(0.02f + c, 0.99f)
    return floatArrayOf(a, b, c, d)
}

/**
 * The same two-step fit as [KineticRowFit.of], on measured pixels: shrink to fit, never below [KineticRowFit.MIN_SCALE]; a row that
 * is still too wide at that size wraps over [KineticRowFit.lines] lines. For whole-number inputs it equals [KineticRowFit.of].
 */
internal fun kineticRowFitPx(
    rowWidthPx: Float,
    availablePx: Float,
): KineticRowFit {
    if (availablePx <= 0f || rowWidthPx <= availablePx) return KineticRowFit(1f, 1)
    val scale = (availablePx / rowWidthPx).coerceAtLeast(KineticRowFit.MIN_SCALE)
    val lines = ceil(rowWidthPx * scale / availablePx - 1e-4f).toInt().coerceAtLeast(1)
    return KineticRowFit(scale, lines)
}

/** The width the last row of a block is fitted in: the row width less the cursor reserve, but never under 110 dp. */
internal fun kineticLastRowWidthDp(
    rowWidthDp: Float,
    cursorReserveDp: Float,
): Float = max(rowWidthDp - cursorReserveDp, KineticViewSpec.LAST_ROW_MIN_DP)

/** True for the words that get the wider box padding and the stroked outline: Latin words and words with combining marks. */
internal fun kineticIsLatinLook(token: KineticToken): Boolean = token.script == ScriptProfile.LATIN || token.hasCombiningMarks

private fun easeOutCubic(t: Float): Float = KineticProgress.easeOutCubic(t)

/*
 * The word look. "live" = the block is the active block or the focus block; "done" = neither of those and not upcoming (a block
 * above the focus). Outside the live blocks the progress is a fixed 0.85, so every word there is settled: done blocks show their
 * boxes full and their outlines lit, upcoming blocks show no box and white outlines.
 *
 * A block of guessed words (a line-only song) never claims a word was reached: every word follows the one line light, so the whole
 * line lights together (plan §9 Q4). Its boxes appear whole and fade in rather than wiping from one edge.
 */

/** Word progress, 0..1.35: the recorded per-word rule in a live block, [KineticViewSpec.PROGRESS_AT_REST] elsewhere. */
internal fun kineticWordProgress(
    block: KineticBlock,
    token: KineticToken,
    positionMs: Long,
    live: Boolean,
): Float = if (live) KineticProgress.wordProgress(block, token, positionMs) else KineticViewSpec.PROGRESS_AT_REST

/** Box fill, 0..1: the recorded per-word fill in the active block; 1 in a done block and 0 in any other. */
internal fun kineticWordFill(
    block: KineticBlock,
    token: KineticToken,
    positionMs: Long,
    active: Boolean,
    done: Boolean,
): Float =
    when {
        active -> KineticProgress.fillProgress(block, token, positionMs)
        done -> 1f
        else -> 0f
    }

/** The share of a boxed word's width the box covers, from its start edge: eased in a timed block, whole in a guessed one. */
internal fun kineticBoxWidth(
    estimated: Boolean,
    fill: Float,
): Float {
    val eased = easeOutCubic(fill)
    return if (estimated) (if (eased > KineticViewSpec.BOX_MIN_FILL) 1f else 0f) else eased
}

/**
 * The alpha of a boxed word's box: 1 in a timed block (the recorded highlight exit is 1 for synced lyrics), the eased fill in a
 * guessed one.
 */
internal fun kineticBoxAlpha(
    estimated: Boolean,
    fill: Float,
): Float {
    val eased = easeOutCubic(fill)
    if (eased <= KineticViewSpec.BOX_MIN_FILL) return 0f
    return if (estimated) eased else 1f
}

/** Horizontal box padding of a word, in dp. */
internal fun kineticBoxPadXDp(token: KineticToken): Float =
    if (kineticIsLatinLook(token)) KineticViewSpec.BOX_PAD_X_LATIN_DP else KineticViewSpec.BOX_PAD_X_DP

/** Vertical box padding of a word, in dp. */
internal fun kineticBoxPadYDp(token: KineticToken): Float =
    if (kineticIsLatinLook(token)) KineticViewSpec.BOX_PAD_Y_LATIN_DP else KineticViewSpec.BOX_PAD_Y_DP

/** Pop scale of a word: 0.95 -> 1.02 while the progress goes 0.01 -> 0.35 in a live block, 1 otherwise. */
internal fun kineticPopScale(
    progress: Float,
    live: Boolean,
): Float {
    if (!live || progress < KineticViewSpec.POP_SCALE_START || progress > KineticViewSpec.POP_SCALE_END) return 1f
    return KineticViewSpec.POP_SCALE_FROM + KineticViewSpec.POP_SCALE_GAIN * (progress / KineticViewSpec.POP_SCALE_END)
}

/** How far a word still is from its settled look, 0..1, times the pre-beat dip factor [dip]. 0 outside live blocks. */
internal fun kineticPopAmount(
    progress: Float,
    live: Boolean,
    dip: Float,
): Float = if (live) (1f - easeOutCubic(progress.coerceIn(0f, 1f))) * dip else 0f

/** The alpha of a word from its pop amount. */
internal fun kineticPopAlpha(amount: Float): Float = 1f - KineticViewSpec.POP_ALPHA_DIP * amount

/** How far below its place a word sits, in dp, from its pop amount. */
internal fun kineticPopRiseDp(
    amount: Float,
    connector: Boolean,
): Float = amount * if (connector) KineticViewSpec.POP_RISE_CONNECTOR_DP else KineticViewSpec.POP_RISE_DP

/**
 * Growth of the trailing cursor, 0..1. Active timed block: ease-out of (0.18 x the block's time progress + 0.82 x the time since its
 * last word ended over 420 ms), so it creeps while the line is sung and opens out after the last word. Active guessed block: the
 * steady time progress through the line. Done block: 1. Any other block: 0.
 */
internal fun kineticCursorProgress(
    block: KineticBlock,
    positionMs: Long,
    active: Boolean,
    done: Boolean,
): Float {
    if (!active) return if (done) 1f else 0f
    val span = maxOf(block.durationMs, KineticViewSpec.CURSOR_MIN_BLOCK_MS)
    val overall = ((positionMs - block.startMs).toFloat() / span).coerceIn(0f, 1f)
    if (block.isEstimated) return overall
    val lastEnd =
        block.rows
            .lastOrNull()
            ?.tokens
            ?.lastOrNull()
            ?.endMs ?: block.startMs
    val tail = ((positionMs - lastEnd) / KineticViewSpec.CURSOR_TAIL_MS).coerceIn(0f, 1f)
    return easeOutCubic(
        (KineticViewSpec.CURSOR_BLOCK_SHARE * overall + KineticViewSpec.CURSOR_TAIL_SHARE * tail).coerceIn(0f, 1f),
    )
}

/** Width of the trailing cursor in dp, from 7 dp to [maxDp] as [progress] goes 0..1. */
internal fun kineticCursorWidthDp(
    progress: Float,
    maxDp: Float,
): Float = KineticMetrics.CURSOR_MIN_WIDTH_DP + (maxDp - KineticMetrics.CURSOR_MIN_WIDTH_DP) * progress.coerceIn(0f, 1f)

/**
 * How many stagger steps block [index] trails a scroll that starts on [focusIndex]: one more than its distance ahead of the move,
 * 0..4. Blocks behind the move (and the one just behind the focus) do not trail.
 */
internal fun kineticCascadeSteps(
    index: Int,
    focusIndex: Int,
    forward: Boolean,
): Int {
    val ahead = if (forward) index - focusIndex else focusIndex - index
    return (ahead + 1).coerceIn(0, LyricsMotionTokens.KINETIC_STAGGER_STEPS)
}

/** Browse ends 4.5 s after the last touch or scroll, but only while the song plays. */
internal fun kineticBrowseShouldEnd(
    sinceInteractionMs: Long,
    playing: Boolean,
): Boolean = playing && sinceInteractionMs >= LyricsMotionTokens.KINETIC_RESUME_MS

/**
 * The browse idle clock. It starts at the end of the drag; when playback resumes while browsing it starts again, so the list
 * returns 4.5 s after the resume, not at once. Fed with the time since browsing began and whether the song plays.
 */
internal class KineticBrowseIdle(
    playing: Boolean,
) {
    private var sinceMs = 0L
    private var wasPlaying = playing

    fun shouldEnd(
        nowMs: Long,
        playing: Boolean,
    ): Boolean {
        if (playing && !wasPlaying) sinceMs = nowMs
        wasPlaying = playing
        return kineticBrowseShouldEnd(nowMs - sinceMs, playing)
    }
}

/** The instrumental row opens while the break is active, the focus, or the list is being browsed. */
internal fun kineticInstrumentalOpen(
    active: Boolean,
    focus: Boolean,
    browsing: Boolean,
): Boolean = active || focus || browsing

/** How far bar [bar] (0..4) is filled at [progress] (0..1 through the break): the bars fill one after the other. */
internal fun kineticInstrumentalBarFill(
    bar: Int,
    progress: Float,
): Float = (progress.coerceIn(0f, 1f) * KineticViewSpec.INSTRUMENTAL_BARS - bar).coerceIn(0f, 1f)

/**
 * Height of instrumental bar [bar] as a share of the box height: a 1600 ms sine on the playback clock [clockMs], each bar 0.72 rad
 * behind the one before, raised by the bar's fill. [moving] false (reduced motion, chosen) holds the sine at its start.
 */
internal fun kineticInstrumentalBarHeight(
    bar: Int,
    clockMs: Long,
    fill: Float,
    moving: Boolean,
): Float {
    val period = KineticViewSpec.INSTRUMENTAL_PERIOD_MS
    val phase = if (moving) ((clockMs % period + period) % period).toFloat() / period * (2f * PI.toFloat()) else 0f
    val wave = sin(phase - bar * KineticViewSpec.INSTRUMENTAL_PHASE_STEP) * 0.5f + 0.5f
    return (KineticViewSpec.INSTRUMENTAL_BASE + wave * KineticViewSpec.INSTRUMENTAL_WAVE + fill * KineticViewSpec.INSTRUMENTAL_FILL)
        .coerceIn(KineticViewSpec.INSTRUMENTAL_MIN, 1f)
}

/** The alpha of a bar from its fill. */
internal fun kineticInstrumentalBarAlpha(fill: Float): Float =
    fill * KineticViewSpec.INSTRUMENTAL_ALPHA_FILL + KineticViewSpec.INSTRUMENTAL_ALPHA_BASE

/** The width of one bar in a box [boxWidthDp] wide: five bars with four 8 dp gaps, at least 4 dp. */
internal fun kineticInstrumentalBarWidthDp(boxWidthDp: Float): Float {
    val bars = KineticViewSpec.INSTRUMENTAL_BARS
    return max((boxWidthDp - (bars - 1) * KineticViewSpec.INSTRUMENTAL_BAR_GAP_DP) / bars, KineticViewSpec.INSTRUMENTAL_BAR_MIN_WIDTH_DP)
}

/** The disc rotation step for a frame [dtSeconds] long, clamped to 0.1 s so a stalled frame does not jump the disc. */
internal fun kineticDiscStepDegrees(dtSeconds: Float): Float =
    dtSeconds.coerceIn(0f, KineticViewSpec.DISC_MAX_STEP_S) * KineticViewSpec.DISC_DEGREES_PER_SECOND

/** Track change, outgoing disc at morph [t] (0..1): its phase over the first 48%; the caller shrinks it by ease-in of this. */
internal fun kineticMorphOutPhase(t: Float): Float = (t / KineticViewSpec.MORPH_OUT_END).coerceIn(0f, 1f)

/** The outgoing disc's alpha: it fades over the last 65% of its phase. */
internal fun kineticMorphOutAlpha(t: Float): Float {
    val from = KineticViewSpec.MORPH_OUT_FADE_FROM
    return 1f - ((kineticMorphOutPhase(t) - from) / (1f - from)).coerceIn(0f, 1f)
}

/** Track change, incoming disc at morph [t]: the share of its growth (eased by the caller) and its alpha. */
internal fun kineticMorphInProgress(t: Float): Float =
    ((t - KineticViewSpec.MORPH_IN_FROM) / (1f - KineticViewSpec.MORPH_IN_FROM)).coerceIn(0f, 1f)

internal fun kineticMorphInAlpha(t: Float): Float = (kineticMorphInProgress(t) / KineticViewSpec.MORPH_IN_FADE).coerceIn(0f, 1f)

/**
 * The anchor inside the lyrics area: the recorded window anchor moved into the area, kept at least half the recorded minimum disc
 * from its top and bottom (or in the middle of an area shorter than that disc), so a slot that starts below the window anchor never
 * pins the focus line to its edge.
 */
internal fun kineticAnchorInAreaDp(
    windowAnchorDp: Float,
    areaTopDp: Float,
    areaHeightDp: Float,
    minDiscDp: Float,
): Float {
    val height = areaHeightDp.coerceAtLeast(0f)
    val margin = min(minDiscDp, height) / 2f
    return (windowAnchorDp - areaTopDp).coerceIn(margin, height - margin)
}

/**
 * The disc diameter in dp that fits the lyrics area: never wider than it and kept inside its height where there is room, but never
 * smaller than the recorded minimum [minDiameterDp] (or the width): where the area is too short, the disc overflows it, as the
 * recorded disc, which lives on the window, does.
 */
internal fun kineticDiscFitDp(
    diameterDp: Float,
    minDiameterDp: Float,
    areaWidthDp: Float,
    areaHeightDp: Float,
    anchorDp: Float,
): Float {
    val wide = min(diameterDp, areaWidthDp)
    val room = 2f * min(anchorDp, areaHeightDp - anchorDp)
    val floor = min(min(minDiameterDp, diameterDp), areaWidthDp)
    return max(min(wide, room), floor).coerceAtLeast(0f)
}

/**
 * Waits until the anchor has not moved for [frames] frames in a row, and returns where it settled. [nextFrame] waits one frame. Used
 * to correct the list once after the lyrics area moved (the sheet opening, a rotation) instead of on every frame of the move.
 */
internal suspend fun awaitKineticAnchorSettled(
    read: () -> Float,
    nextFrame: suspend () -> Unit,
    frames: Int = KineticViewSpec.ANCHOR_SETTLE_FRAMES,
): Float {
    var last = read()
    var still = 0
    while (still < frames) {
        nextFrame()
        val now = read()
        if (now == last) still++ else still = 0
        last = now
    }
    return last
}

/**
 * The entries Kinetic plans, with Metrolist's "romanize as main" honoured as Fluid does: when romanization is on, the setting is on
 * and an entry has a romanization that differs from its text, the romanization replaces the text, and its timed words (when there
 * are any) replace the words. Otherwise the entry is unchanged. Kinetic draws no second line (plan Q6), so nothing else changes.
 */
internal fun kineticDisplayEntries(
    entries: List<LyricsEntry>,
    romanizationOn: Boolean,
    romanizeAsMain: Boolean,
): List<LyricsEntry> {
    if (!romanizationOn || !romanizeAsMain) return entries
    return entries.map { entry ->
        val romanWords = entry.romanizedWords.orEmpty()
        val roman =
            if (romanWords.isNotEmpty()) {
                romanWords.filter { !it.isBackground }.joinToString("") { romanizedSyllableText(it) }.trim()
            } else {
                entry.romanizedText?.trim()
            }
        if (roman.isNullOrBlank() || isSameLyricsText(roman, entry.text)) {
            entry
        } else {
            entry.copy(text = roman, words = romanWords.takeIf { it.isNotEmpty() })
        }
    }
}

/** The stops of Kinetic's dark system-bar edges (fractions of each box) and the boxes' heights in dp. */
internal data class KineticEdgeShadows(
    val topHeightDp: Float,
    val topSolidEnd: Float,
    val topSoftEnd: Float,
    val bottomHeightDp: Float,
    val bottomSoftStart: Float,
    val bottomSolidStart: Float,
)

/**
 * As recorded: top box `64 + topClearance`, solid black to `clamp(statusTop / h, 0.14, 0.42)`, black 0.86 at
 * `clamp(0.72 topClearance / h, solid + 0.08, 0.78)`, clear at the end; bottom box `76 + bottomClearance`, clear at the top, black 0.86
 * at `clamp(1 - 0.78 bottomClearance / h, 0.24, solid - 0.08)`, solid black from `clamp(1 - navBottom / h, 0.62, 0.9)`.
 */
internal fun kineticEdgeShadows(
    statusTopDp: Float,
    navBottomDp: Float,
    topClearanceDp: Float,
    bottomClearanceDp: Float,
): KineticEdgeShadows {
    val topH = KineticViewSpec.EDGE_SHADOW_TOP_DP + topClearanceDp
    val bottomH = KineticViewSpec.EDGE_SHADOW_BOTTOM_DP + bottomClearanceDp
    val topSolid = (statusTopDp / topH).coerceIn(0.14f, 0.42f)
    val topSoft = (0.72f * topClearanceDp / topH).coerceIn(topSolid + 0.08f, 0.78f)
    val bottomSolid = (1f - navBottomDp / bottomH).coerceIn(0.62f, 0.9f)
    val bottomSoft = (1f - 0.78f * bottomClearanceDp / bottomH).coerceIn(0.24f, bottomSolid - 0.08f)
    return KineticEdgeShadows(topH, topSolid, topSoft, bottomH, bottomSoft, bottomSolid)
}
