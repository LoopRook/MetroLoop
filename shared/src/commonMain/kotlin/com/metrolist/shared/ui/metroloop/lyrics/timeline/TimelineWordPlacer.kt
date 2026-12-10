/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Timeline lyrics style (T33): where each word of a phrase is drawn this frame, so the
 * sung word can grow (ExtraBold, up to 13% larger) without touching its neighbours. Ours: the original reserves no room and
 * lets the sung word overlap.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import kotlin.math.max

/**
 * Places the words of one phrase for the current frame. The layout keeps even gaps between resting words and the ring
 * follows the slot centres, which never move. Each word may grow into its share of the gap on each side (all of it but
 * the least gap, [minGap]). Beyond that, it pushes the words after it onward and the words before it back by the excess. A word's
 * excess is taken from its ExtraBold width (or its Normal width when wider) at full phrase size, grown by its glow,
 * whichever weight and scale it is drawn at. So the push follows the glow alone, smoothly: nothing jumps when the current
 * word turns bold or a phrase changes focus, and no two drawn words are ever closer than the least gap.
 *
 * Reuse one placer per canvas: it keeps its arrays between frames and only grows them for a longer phrase.
 */
internal class TimelineWordPlacer {
    /** The words of the last placed phrase. */
    var count = 0
        private set

    /** The drawn centre of each word, in world dp. */
    var centerX = DoubleArray(INITIAL)
        private set

    /** Half the drawn width of each word, in dp, at its drawn weight and scale. */
    var halfWidth = DoubleArray(INITIAL)
        private set

    /** The scale each word is drawn at, apart from its slot's fit scale: phrase scale x growth x entry scale. */
    var scale = FloatArray(INITIAL)
        private set

    /** How far each word has come in with its phrase's reveal (0..1), for its alpha and entry drop. */
    var appear = FloatArray(INITIAL)
        private set

    /** Each word's ExtraBold width in dp, at its fit scale (its Normal width if the bold one is unknown). */
    var boldWidth = DoubleArray(INITIAL)
        private set

    /** Each word's glow (0..1): its growth and its glow pass. */
    var glow = FloatArray(INITIAL)
        private set

    /** The word drawn ExtraBold white, or -1. */
    var current = -1
        private set

    private var excess = DoubleArray(INITIAL)

    /**
     * Places the words of phrase [i] as [stage] stands. Returns false (and places nothing) for an instrumental, an unrevealed
     * phrase, one with no words, or one whose ExtraBold widths are not in yet ([TimelineStage.boldWidthsReady]).
     */
    fun place(
        stage: TimelineStage,
        i: Int,
    ): Boolean {
        count = 0
        current = -1
        val world = stage.world ?: return false
        val phrase = stage.plan.phrases.getOrNull(i) ?: return false
        val node = world.nodes.getOrNull(i) ?: return false
        if (phrase.isInstrumental || !stage.boldWidthsReady(i)) return false
        val r = stage.revealEased.getOrElse(i) { 0f }
        if (r <= 0.004f) return false
        val n = minOf(phrase.words.size, node.slots.size)
        if (n == 0) return false
        reserve(n)
        val s = stage.sample
        val bold =
            if (phrase.hasGenuineWordSync && i == s.activePhraseIndex && !s.isLeadInBeforeStart && !stage.onConnector) {
                s.activeWordIndex.coerceIn(0, n - 1)
            } else {
                -1
            }
        val phraseScale = stage.phraseScale(i)
        val offset = stage.wordOffset.getOrElse(i) { 0 }
        val glows = stage.wordGlow
        val bolds = stage.boldWidthDp
        for (k in 0 until n) {
            val slot = node.slots[k]
            val b = if (offset + k < bolds.size) bolds[offset + k].toDouble() * slot.scale else Double.NaN
            boldWidth[k] = if (b.isFinite() && b > 0.0) b else slot.widthDp
            val a = timelineWordReveal(r, k, n)
            val g = if (offset + k < glows.size) glows[offset + k].coerceIn(0f, 1f) else 0f
            val entry = if (a < 0.998f) TimelineViewSpec.ENTRY_SCALE + (1f - TimelineViewSpec.ENTRY_SCALE) * a else 1f
            appear[k] = a
            glow[k] = g
            scale[k] = phraseScale * (1f + TimelineViewSpec.ACTIVE_GROWTH * g) * entry
        }
        placeRow(node.slots, n, node.direction, world.metrics.wordSpacingDp.toDouble(), bold)
        return true
    }

    /**
     * The placement itself, from the scales already in [scale], the glows in [glow] and the ExtraBold widths in [boldWidth],
     * with word [bold] drawn ExtraBold (-1 for none). Split out so tests can drive it directly.
     */
    fun placeRow(
        slots: List<TimelineWordSlot>,
        n: Int,
        direction: Int,
        spacingDp: Double,
        bold: Int,
    ) {
        reserve(n)
        count = n
        current = bold
        val gap = minGap(spacingDp)
        val slack = max(spacingDp - gap, 0.0) / 2.0
        var total = 0.0
        for (k in 0 until n) {
            val slot = slots[k]
            val sc = scale[k].toDouble()
            val wide = max(boldWidth[k], slot.widthDp)
            halfWidth[k] = (if (k == current) boldWidth[k] else slot.widthDp) * sc / 2.0
            // The room is worked out at full phrase size and full entry, from the growth alone: the phrase's focus scale steps
            // (0.8, 0.88, 1) when the active phrase changes, and a push that followed it would jump. Never less than drawn.
            val reach = wide * (1.0 + TimelineViewSpec.ACTIVE_GROWTH * glow[k]) / 2.0
            excess[k] = max(0.0, reach - (slot.widthDp / 2.0 + slack))
            total += excess[k]
        }
        // Word k moves back by what the words after it need and on by what the words before it need.
        var before = 0.0
        for (k in 0 until n) {
            val after = total - before - excess[k]
            centerX[k] = slots[k].centerX + direction * (before - after)
            before += excess[k]
        }
    }

    /** Makes room for [n] words (keeps the arrays when they are already big enough). */
    fun reserve(n: Int) {
        if (n <= centerX.size) return
        val size = max(n, centerX.size * 2)
        centerX = DoubleArray(size)
        halfWidth = DoubleArray(size)
        boldWidth = DoubleArray(size)
        scale = FloatArray(size)
        appear = FloatArray(size)
        glow = FloatArray(size)
        excess = DoubleArray(size)
    }

    companion object {
        private const val INITIAL = 16

        /** The least air kept between two drawn words: a third of the word spacing (chosen; 4 dp on a phone). */
        const val MIN_GAP_SHARE = 1.0 / 3.0

        fun minGap(spacingDp: Double): Double = spacingDp * MIN_GAP_SHARE
    }
}
