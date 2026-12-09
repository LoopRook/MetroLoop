// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): the Timeline ribbon layout.
package com.metrolist.shared.ui.metroloop.lyrics.timeline

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimelineWorldLayoutTest {
    private val m = PhoneMetrics

    private fun world(
        plan: TimelinePlan,
        width: Float = 60f,
    ) = TimelineWorldLayout.build(plan, widthsOf(plan, width), m)

    @Test
    fun aPhraseIsAsWideAsItsWordsPlusSpacingPlusPadding() {
        val plan = planOf(lyric(0, 0, 3000, wordCount = 3))
        val node = world(plan, 60f).nodes[0]
        assertEquals(3 * 60.0 + 2 * m.wordSpacingDp + 24.0, node.widthDp, 1e-4)
        assertEquals(0.0, node.entryX)
        assertEquals(node.widthDp, node.exitX, 1e-9)
    }

    @Test
    fun aShortPhraseIsAtLeast96DpWideAndItsWordsAreCentred() {
        val plan = planOf(lyric(0, 0, 1000, wordCount = 1))
        val node = world(plan, 20f).nodes[0]
        assertEquals(96.0, node.widthDp, 1e-9)
        assertEquals(48.0, node.slots[0].centerX, 1e-9)
    }

    @Test
    fun theWordsSitLeftToRightWithTheSpacingBetweenThem() {
        val plan = planOf(lyric(0, 0, 3000, wordCount = 3))
        val slots = world(plan, 60f).nodes[0].slots
        assertEquals(slots[0].centerX + 60 + m.wordSpacingDp, slots[1].centerX, 1e-6)
        assertEquals(slots[1].centerX + 60 + m.wordSpacingDp, slots[2].centerX, 1e-6)
        assertEquals(slots[0].centerX - 30, slots[0].leftX, 1e-9)
        assertEquals(12.0, slots[0].leftX, 1e-9)
    }

    @Test
    fun eachPhraseStartsOneConnectorSpanAfterTheLastAndOneStepHigher() {
        val plan = planOf(lyric(0, 0, 2000), lyric(1, 2000, 4000), lyric(2, 4000, 6000))
        val w = world(plan)
        for (i in 1..2) {
            assertEquals(w.nodes[i - 1].exitX + m.connectorSpanDp, w.nodes[i].entryX, 1e-9)
            assertEquals(-i.toDouble() * m.stepDropDp, w.nodes[i].y, 1e-9)
        }
        assertEquals(0.0, w.nodes[0].y)
    }

    @Test
    fun aMissingWidthCountsAsZeroInsteadOfCrashing() {
        val plan = planOf(lyric(0, 0, 3000, 3), lyric(1, 3000, 6000, 3))
        val w = TimelineWorldLayout.build(plan, listOf(listOf(50f)), m)
        assertEquals(2, w.size)
        assertTrue(w.nodes[1].widthDp >= 96.0)
        assertEquals(3, w.nodes[0].slots.size)
        assertEquals(TimelineWorld(emptyList(), m).size, TimelineWorldLayout.build(TimelinePlan(emptyList()), emptyList(), m).size)
    }

    @Test
    fun anInstrumentalNodeIsAtLeast118DpWideWithCentredDots() {
        val plan = planOf(lyric(0, 0, 2000), instrumental(1, 2000, 9000))
        val node = world(plan).nodes[1]
        assertTrue(node.isInstrumental)
        assertTrue(node.widthDp >= 118.0)
        val mid = (node.entryX + node.exitX) / 2
        assertEquals(mid, node.slots[1].centerX, 1e-9)
        assertEquals(mid - m.dotSpacingDp, node.slots[0].centerX, 1e-6)
        assertEquals(mid + m.dotSpacingDp, node.slots[2].centerX, 1e-6)
    }

    @Test
    fun aRightToLeftSongIsTheExactMirrorOfTheSameSongLeftToRight() {
        val ltr = planOf(lyric(0, 0, 2000), instrumental(1, 2000, 8000), lyric(2, 8000, 10_000), lyric(3, 10_000, 12_000))
        val rtl = TimelinePlan(ltr.phrases.map { it.copy(isRtl = true) })
        val a = world(ltr)
        val b = world(rtl)
        for (i in a.nodes.indices) {
            assertEquals(-a.nodes[i].entryX, b.nodes[i].entryX, 1e-9)
            assertEquals(-a.nodes[i].exitX, b.nodes[i].exitX, 1e-9)
            assertEquals(a.nodes[i].y, b.nodes[i].y, 1e-9)
            assertEquals(-1, b.nodes[i].direction)
            a.nodes[i]
                .slots.indices
                .forEach { s -> assertEquals(-a.nodes[i].slots[s].centerX, b.nodes[i].slots[s].centerX, 1e-9) }
        }
        assertTrue(b.nodes[0].slots[0].centerX > b.nodes[0].slots[1].centerX)
    }

    @Test
    fun aMixedSongZigzagsButKeepsEveryPhraseReadable() {
        val plan = planOf(lyric(0, 0, 2000), lyric(1, 2000, 4000, rtl = true), lyric(2, 4000, 6000))
        val w = world(plan)
        assertEquals(listOf(1, -1, 1), w.nodes.map { it.direction })
        assertTrue(w.nodes[1].exitX < w.nodes[1].entryX)
        assertTrue(w.nodes[1].slots[0].centerX > w.nodes[1].slots[2].centerX)
        assertEquals(w.nodes[1].exitX + m.connectorSpanDp, w.nodes[2].entryX, 1e-9)
    }

    // --- staircase Y ---

    @Test
    fun theStaircaseIsFlatInsideAPhraseAndSmoothstepsBetweenTwo() {
        val plan = planOf(lyric(0, 0, 2000), lyric(1, 2000, 4000))
        val w = world(plan)
        val a = w.nodes[0]
        val b = w.nodes[1]
        assertEquals(a.y, w.staircaseY(a.entryX + 10), 1e-9)
        assertEquals(a.y, w.staircaseY(a.exitX), 1e-9)
        assertEquals(b.y, w.staircaseY(b.entryX), 1e-9)
        val mid = (a.exitX + b.entryX) / 2
        assertEquals((a.y + b.y) / 2, w.staircaseY(mid), 1e-9)
        val quarter = a.exitX + (b.entryX - a.exitX) / 4
        val s = 0.25 * 0.25 * (3 - 2 * 0.25)
        assertEquals(a.y + (b.y - a.y) * s, w.staircaseY(quarter), 1e-9)
        assertEquals(a.y, w.staircaseY(-1000.0))
        assertEquals(b.y, w.staircaseY(1e9))
    }

    @Test
    fun theStaircaseWorksRightToLeftToo() {
        val plan = TimelinePlan(planOf(lyric(0, 0, 2000), lyric(1, 2000, 4000)).phrases.map { it.copy(isRtl = true) })
        val w = world(plan)
        val mid = (w.nodes[0].exitX + w.nodes[1].entryX) / 2
        assertEquals((w.nodes[0].y + w.nodes[1].y) / 2, w.staircaseY(mid), 1e-9)
        assertEquals(w.nodes[0].y, w.staircaseY(50.0), 1e-9)
    }

    @Test
    fun theStaircaseOfAMixedSongIsAlwaysOneOfTheRibbonHeights() {
        val plan = planOf(lyric(0, 0, 2000), lyric(1, 2000, 4000, rtl = true), lyric(2, 4000, 6000))
        val w = world(plan)
        val heights = w.nodes.map { it.y }.toSet()
        for (x in listOf(-500.0, -80.0, 0.0, 26.0, 100.0, 228.0, 1000.0)) assertTrue(w.staircaseY(x) in heights)
    }

    // --- visibility ---

    @Test
    fun onlyPhrasesNearTheCameraAreVisible() {
        val plan = TimelinePlan((0 until 400).map { lyric(it, it * 2000L, it * 2000L + 1800) })
        val w = world(plan)
        val node = w.nodes[200]
        val range = w.visibleRange(node.midX, node.y, 390.0, 844.0, anchorYDp = 500.0)
        assertTrue(200 in range)
        assertTrue(range.count() < 40, "range $range")
        assertTrue(range.first > 150 && range.last < 260)
    }

    @Test
    fun theVisibleRangeIsClampedAtBothEndsAndHasAFallback() {
        val plan = TimelinePlan((0 until 10).map { lyric(it, it * 2000L, it * 2000L + 1800) })
        val w = world(plan)
        val start = w.visibleRange(0.0, 0.0, 390.0, 844.0, 500.0)
        assertEquals(0, start.first)
        val far = w.visibleRange(1e7, 1e7, 390.0, 844.0, 500.0)
        assertTrue(far.first >= 0 && far.last <= 9 && !far.isEmpty())
        assertTrue(TimelineWorld(emptyList(), m).visibleRange(0.0, 0.0, 390.0, 844.0, 0.0).isEmpty())
    }

    @Test
    fun aVeryLongSongKeepsFullPrecisionAndCheapCulling() {
        val n = 20_000
        val plan = TimelinePlan((0 until n).map { lyric(it, it * 2000L, it * 2000L + 1800, wordCount = 2) })
        val w = world(plan, 50f)
        val width = 2 * 50.0 + m.wordSpacingDp + 24.0
        val last = w.nodes[n - 1]
        // x grows linearly; doubles keep it exact enough for sub-pixel placement even 1.7 million dp away
        assertEquals((n - 1) * (width + m.connectorSpanDp), last.entryX, 1e-4)
        val slot = last.slots[1]
        assertEquals(last.entryX + 12 + 50 + m.wordSpacingDp + 25, slot.centerX, 1e-4)
        assertTrue(abs(slot.centerX - last.midX) < 100.0)
        val range = w.visibleRange(last.midX, last.y, 390.0, 844.0, 500.0)
        assertTrue(range.count() < 40)
    }
}
