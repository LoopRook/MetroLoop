package com.metrolist.shared.ui.metroloop.lyrics.timeline

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T33: the enlarged sung word never overlaps its neighbours, resting gaps stay even, and the ring and camera never move for it. */
class TimelineWordPlacementTest {
    private val stageW = 390.0
    private val stageH = 560.0
    private val anchor = timelineAnchorYDp(560f, 0f, 0f).toDouble()
    private val spacing = PhoneMetrics.wordSpacingDp.toDouble()
    private val minGap = TimelineWordPlacer.minGap(spacing)

    /**
     * A song with the hard cases: long words, very short words, a fast line, a right-to-left phrase, a word too wide for the
     * stage (scaled down to fit) and an ExtraBold that is much wider than the Normal.
     */
    private fun hardPlan(): TimelinePlan =
        planOf(
            lyric(0, 1_000, 4_000, wordCount = 4),
            lyric(1, 4_100, 4_700, wordCount = 8), // fast: 75 ms a word
            lyric(2, 5_000, 8_000, wordCount = 3, rtl = true),
            lyric(3, 8_000, 11_000, wordCount = 5),
            lyric(4, 11_200, 13_000, wordCount = 2),
            lyric(5, 13_000, 13_400, wordCount = 6), // fast and joined to the next
            lyric(6, 13_400, 16_000, wordCount = 3, rtl = true),
        )

    /** Normal widths: long, very short and one too wide for the stage, mixed. */
    private fun normalWidth(
        phrase: Int,
        word: Int,
    ): Float =
        when ((phrase * 7 + word) % 6) {
            0 -> 168f

            // a long word
            1 -> 9f

            // "a"
            2 -> 22f

            3 -> 430f

            // wider than 0.8 of the stage: scaled to fit
            4 -> 61f

            else -> 118f
        }

    /** ExtraBold is 6% to 22% wider, by word. */
    private fun boldShare(
        phrase: Int,
        word: Int,
    ): Float = 1.06f + 0.04f * ((phrase + word) % 5)

    private fun worldOf(
        plan: TimelinePlan,
        withBold: Boolean = true,
    ): TimelineWorld {
        val normal = plan.phrases.map { p -> p.words.indices.map { normalWidth(p.index, it) } }
        val bold = plan.phrases.map { p -> p.words.indices.map { normalWidth(p.index, it) * boldShare(p.index, it) } }
        return TimelineWorldLayout.build(plan, normal, PhoneMetrics, stageW, if (withBold) bold else null)
    }

    /** Checks the placed row: in reading order, each drawn word ends at least [minGap] before the next begins. */
    private fun assertNoOverlap(
        placer: TimelineWordPlacer,
        direction: Int,
        at: String,
    ) {
        for (k in 0 until placer.count - 1) {
            val near = placer.centerX[k] * direction + placer.halfWidth[k]
            val far = placer.centerX[k + 1] * direction - placer.halfWidth[k + 1]
            assertTrue(far - near >= minGap - 1e-6, "words $k and ${k + 1} are ${far - near} dp apart (least $minGap) at $at")
        }
    }

    @Test
    fun noTwoDrawnWordsOfAPhraseEverOverlap() {
        val plan = hardPlan()
        val world = worldOf(plan)
        assertTrue(world.nodes.any { n -> n.slots.any { it.scale < 1.0 } }, "the song has a word scaled down to fit")
        val stage = TimelineStage()
        stage.bind(plan, world, stageW, stageH, anchor, 0L)
        val placer = TimelineWordPlacer()
        var nanos = 1_000_000_000L
        var t = 0.0
        var grownFrames = 0
        while (t < 17_000.0) {
            nanos += 16_666_667L
            t += 16.666667
            stage.step(nanos, t.toLong(), playing = true, speed = 1f)
            for (i in stage.visibleFirst..stage.visibleLast) {
                if (!placer.place(stage, i)) continue
                assertNoOverlap(placer, world.nodes[i].direction, "phrase $i, $t ms")
                if ((0 until placer.count).any { placer.glow[it] > 0.9f && placer.current == it }) grownFrames++
            }
        }
        assertTrue(grownFrames > 100, "the sung word was fully grown on $grownFrames frames")
    }

    @Test
    fun whileBrowsingAndInReducedMotionNoWordsOverlapEither() {
        val plan = hardPlan()
        val world = worldOf(plan)
        val stage = TimelineStage()
        stage.bind(plan, world, stageW, stageH, anchor, 0L)
        val placer = TimelineWordPlacer()
        var nanos = 1_000_000_000L

        fun frame(position: Long) {
            nanos += 16_666_667L
            stage.step(nanos, position, playing = true, speed = 1f)
            for (i in stage.visibleFirst..stage.visibleLast) {
                if (placer.place(stage, i)) assertNoOverlap(placer, world.nodes[i].direction, "phrase $i, $position ms")
            }
        }
        repeat(60) { frame(1_500L + it * 17L) }
        stage.beginBrowse()
        repeat(60) {
            stage.browseBy(-40.0, 10.0)
            frame(2_500L + it * 17L)
        }
        stage.endBrowse()
        stage.setMotion(false)
        repeat(60) { frame(4_200L + it * 9L) }
    }

    @Test
    fun theWordsSlideSmoothlyAndTheBoldSwitchMovesNothing() {
        val plan = hardPlan()
        val world = worldOf(plan)
        val stage = TimelineStage()
        stage.bind(plan, world, stageW, stageH, anchor, 0L)
        val placer = TimelineWordPlacer()
        var nanos = 1_000_000_000L
        var t = 0.0
        val last = HashMap<Long, Double>()
        var most = 0.0
        while (t < 17_000.0) {
            nanos += 16_666_667L
            t += 16.666667
            stage.step(nanos, t.toLong(), playing = true, speed = 1f)
            for (i in stage.visibleFirst..stage.visibleLast) {
                if (!placer.place(stage, i)) continue
                for (k in 0 until placer.count) {
                    // Measured against the slot, so the camera's own motion is left out.
                    val shift = placer.centerX[k] - world.nodes[i].slots[k].centerX
                    val key = i * 1000L + k
                    last[key]?.let { most = maxOf(most, abs(shift - it)) }
                    last[key] = shift
                }
            }
        }
        // The push follows the glow, which rises 23% of the way per frame (WORD_GLOW_RISE): the widest word here (312 dp after
        // fitting, 22% wider in ExtraBold, growing 13%) can push about 6 dp in one frame. A bold width snapping in would move its
        // neighbours by half the bold difference at once, up to 30 dp here.
        assertTrue(most < 8.0, "a word slid $most dp in one frame")
    }

    @Test
    fun aGrownWordPushesItsNeighboursAsideAndKeepsItsOwnPlace() {
        val slots = slotsOf(listOf(40.0, 150.0, 40.0), bold = listOf(44.0, 168.0, 44.0))
        val placer = TimelineWordPlacer()
        placer.reserve(3)
        for (k in 0 until 3) grow(placer, k, 0f)
        grow(placer, 1, 1f)
        placer.placeRow(slots, 3, direction = 1, spacingDp = spacing, bold = 1)
        assertEquals(slots[1].centerX, placer.centerX[1], 1e-9, "the sung word stays on its dot")
        assertTrue(placer.centerX[0] < slots[0].centerX, "the word before moves back")
        assertTrue(placer.centerX[2] > slots[2].centerX, "the word after moves on")
        assertNoOverlap(placer, 1, "grown")
        // Right to left: the same, mirrored.
        val rtl = slotsOf(listOf(40.0, 150.0, 40.0), bold = listOf(44.0, 168.0, 44.0), direction = -1)
        placer.placeRow(rtl, 3, direction = -1, spacingDp = spacing, bold = 1)
        assertTrue(placer.centerX[0] > rtl[0].centerX && placer.centerX[2] < rtl[2].centerX)
        assertNoOverlap(placer, -1, "grown, right to left")
    }

    @Test
    fun whichWordIsBoldNeverMovesAnything() {
        val slots = slotsOf(listOf(120.0, 90.0, 60.0, 15.0), bold = listOf(140.0, 101.0, 66.0, 17.0))
        val placer = TimelineWordPlacer()
        placer.reserve(4)
        val glows = floatArrayOf(0.4f, 1f, 0f, 0.15f)
        val centres =
            (-1..3).map { bold ->
                for (k in 0 until 4) grow(placer, k, glows[k])
                placer.placeRow(slots, 4, direction = 1, spacingDp = spacing, bold = bold)
                assertNoOverlap(placer, 1, "bold $bold")
                (0 until 4).map { placer.centerX[it] }
            }
        for (c in centres) assertEquals(centres[0], c)
    }

    @Test
    fun restingWordsKeepEvenGapsOnTheirSlots() {
        // Each ExtraBold here is at most 8 dp wider (the gap less the least air), so nothing moves at rest.
        val slots = slotsOf(listOf(9.0, 160.0, 40.0, 90.0), bold = listOf(9.8, 167.0, 43.0, 97.0))
        val placer = TimelineWordPlacer()
        placer.reserve(4)
        for (k in 0 until 4) grow(placer, k, 0f)
        placer.placeRow(slots, 4, direction = 1, spacingDp = spacing, bold = -1)
        for (k in 0 until 4) assertEquals(slots[k].centerX, placer.centerX[k], 1e-9, "word $k rests on its slot")
        for (k in 0 until 3) {
            val gap = (placer.centerX[k + 1] - placer.halfWidth[k + 1]) - (placer.centerX[k] + placer.halfWidth[k])
            assertEquals(spacing, gap, 1e-9, "gap $k")
        }
    }

    @Test
    fun aMuchWiderExtraBoldOnlyAddsItsExcessToTheGap() {
        // 180 dp Normal, 200 dp ExtraBold: 10 dp more each side, of which 4 fit in the gap; 6 dp more air each side at rest.
        val slots = slotsOf(listOf(40.0, 180.0, 40.0), bold = listOf(40.0, 200.0, 40.0))
        val placer = TimelineWordPlacer()
        placer.reserve(3)
        for (k in 0 until 3) grow(placer, k, 0f)
        placer.placeRow(slots, 3, direction = 1, spacingDp = spacing, bold = -1)
        val slack = (spacing - minGap) / 2.0
        assertEquals(slots[0].centerX - (10.0 - slack), placer.centerX[0], 1e-9)
        assertEquals(slots[2].centerX + (10.0 - slack), placer.centerX[2], 1e-9)
    }

    @Test
    fun theRingAndTheCameraNeverMoveForTheWordsRoom() {
        val plan = hardPlan()
        val withBold = worldOf(plan, withBold = true)
        val without = worldOf(plan, withBold = false)
        for (i in 0 until plan.size) {
            assertEquals(without.nodes[i].entryX, withBold.nodes[i].entryX)
            assertEquals(without.nodes[i].exitX, withBold.nodes[i].exitX)
            assertEquals(without.nodes[i].slots.map { it.centerX }, withBold.nodes[i].slots.map { it.centerX })
        }
        val a = TimelineStage()
        val b = TimelineStage()
        a.bind(plan, withBold, stageW, stageH, anchor, 0L)
        b.bind(plan, without, stageW, stageH, anchor, 0L)
        var nanos = 1_000_000_000L
        var t = 0.0
        while (t < 17_000.0) {
            nanos += 16_666_667L
            t += 16.666667
            a.step(nanos, t.toLong(), playing = true, speed = 1f)
            b.step(nanos, t.toLong(), playing = true, speed = 1f)
            assertEquals(b.ringX, a.ringX)
            assertEquals(b.cameraX, a.cameraX)
            assertEquals(b.cameraY, a.cameraY)
        }
    }

    @Test
    fun theLayoutKeepsTheBoldWidthAtTheFitScale() {
        val plan = planOf(lyric(0, 0, 1_000, wordCount = 2))
        val world = TimelineWorldLayout.build(plan, listOf(listOf(400f, 50f)), PhoneMetrics, stageW, listOf(listOf(440f, 55f)))
        val slot = world.nodes[0].slots[0]
        assertTrue(slot.scale < 1.0)
        assertEquals(440.0 * slot.scale, slot.boldWidthDp, 1e-6)
        assertEquals(55.0, world.nodes[0].slots[1].boldWidthDp, 1e-6)
    }

    /** Word [k] at glow [g], drawn in the focused phrase: grown by the glow, as the stage draws it. */
    private fun grow(
        placer: TimelineWordPlacer,
        k: Int,
        g: Float,
    ) {
        placer.glow[k] = g
        placer.scale[k] = 1f + TimelineViewSpec.ACTIVE_GROWTH * g
    }

    /** Slots laid out as the world layout does: [spacing] between Normal widths, from x = 0 in [direction]. */
    private fun slotsOf(
        widths: List<Double>,
        bold: List<Double>,
        direction: Int = 1,
    ): List<TimelineWordSlot> {
        var cursor = 0.0
        return widths.mapIndexed { k, w ->
            val c = direction * (cursor + w / 2.0)
            cursor += w + spacing
            TimelineWordSlot(c, c - w / 2.0, w, 1.0, bold[k])
        }
    }
}
