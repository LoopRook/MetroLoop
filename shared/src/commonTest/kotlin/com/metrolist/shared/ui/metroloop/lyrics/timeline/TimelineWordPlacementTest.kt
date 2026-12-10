package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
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

    private fun worldOf(plan: TimelinePlan): TimelineWorld {
        val normal = plan.phrases.map { p -> p.words.indices.map { normalWidth(p.index, it) } }
        return TimelineWorldLayout.build(plan, normal, PhoneMetrics, stageW)
    }

    /** A stage bound to [plan] with every phrase's ExtraBold widths in, as the view gives them (before the fit scale). */
    private fun stageOf(
        plan: TimelinePlan,
        world: TimelineWorld,
        withBold: Boolean = true,
    ): TimelineStage {
        val stage = TimelineStage()
        stage.bind(plan, world, stageW, stageH, anchor, 0L)
        if (withBold) {
            for (i in 0 until plan.size) stage.setBoldWidths(i) { k -> normalWidth(i, k) * boldShare(i, k) }
        }
        return stage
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
        val stage = stageOf(plan, world)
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
        val stage = stageOf(plan, world)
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

    /** The most any word moves against its slot in one frame, over the whole song (the camera's own motion left out). */
    private fun mostSlidePerFrame(motion: Boolean): Double {
        val plan = hardPlan()
        val world = worldOf(plan)
        val stage = stageOf(plan, world)
        stage.setMotion(motion)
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
                    val shift = placer.centerX[k] - world.nodes[i].slots[k].centerX
                    val key = i * 1000L + k
                    last[key]?.let { most = maxOf(most, abs(shift - it)) }
                    last[key] = shift
                }
            }
        }
        return most
    }

    @Test
    fun theWordsSlideSmoothlyAndTheBoldSwitchMovesNothing() {
        // The push follows the glow, which rises 23% of the way per frame (WORD_GLOW_RISE): the widest word here (312 dp after
        // fitting, 22% wider in ExtraBold, growing 13%) can push about 6 dp in one frame. A bold width snapping in would move its
        // neighbours by half the bold difference at once, up to 30 dp here.
        val most = mostSlidePerFrame(motion = true)
        assertTrue(most < 8.0, "a word slid $most dp in one frame")
    }

    @Test
    fun underReducedMotionTheLineDoesNotHopAtEachWord() {
        // Review L1: the word glows still ease with motion off, so the room changes as smoothly as with motion on. Snapping
        // them moved the rest of the line by the sung word's whole growth in one frame (about 20 dp for the widest word here).
        val most = mostSlidePerFrame(motion = false)
        assertTrue(most < 8.0, "a word slid $most dp in one frame with reduced motion")
    }

    @Test
    fun aGrownWordPushesItsNeighboursAsideAndKeepsItsOwnPlace() {
        val slots = slotsOf(listOf(40.0, 150.0, 40.0))
        val placer = placerWithBold(listOf(44.0, 168.0, 44.0))
        for (k in 0 until 3) grow(placer, k, 0f)
        grow(placer, 1, 1f)
        placer.placeRow(slots, 3, direction = 1, spacingDp = spacing, bold = 1)
        assertEquals(slots[1].centerX, placer.centerX[1], 1e-9, "the sung word stays on its dot")
        assertTrue(placer.centerX[0] < slots[0].centerX, "the word before moves back")
        assertTrue(placer.centerX[2] > slots[2].centerX, "the word after moves on")
        assertNoOverlap(placer, 1, "grown")
        // Right to left: the same, mirrored.
        val rtl = slotsOf(listOf(40.0, 150.0, 40.0), direction = -1)
        placer.placeRow(rtl, 3, direction = -1, spacingDp = spacing, bold = 1)
        assertTrue(placer.centerX[0] > rtl[0].centerX && placer.centerX[2] < rtl[2].centerX)
        assertNoOverlap(placer, -1, "grown, right to left")
    }

    @Test
    fun whichWordIsBoldNeverMovesAnything() {
        val slots = slotsOf(listOf(120.0, 90.0, 60.0, 15.0))
        val placer = placerWithBold(listOf(140.0, 101.0, 66.0, 17.0))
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
        val slots = slotsOf(listOf(9.0, 160.0, 40.0, 90.0))
        val placer = placerWithBold(listOf(9.8, 167.0, 43.0, 97.0))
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
        val slots = slotsOf(listOf(40.0, 180.0, 40.0))
        val placer = placerWithBold(listOf(40.0, 200.0, 40.0))
        for (k in 0 until 3) grow(placer, k, 0f)
        placer.placeRow(slots, 3, direction = 1, spacingDp = spacing, bold = -1)
        val slack = (spacing - minGap) / 2.0
        assertEquals(slots[0].centerX - (10.0 - slack), placer.centerX[0], 1e-9)
        assertEquals(slots[2].centerX + (10.0 - slack), placer.centerX[2], 1e-9)
    }

    @Test
    fun theRingAndTheCameraNeverMoveForTheWordsRoom() {
        val plan = hardPlan()
        val world = worldOf(plan)
        val a = stageOf(plan, world, withBold = true)
        val b = stageOf(plan, world, withBold = false)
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
    fun theBoldWidthTakesTheFitScale() {
        val plan = planOf(lyric(0, 0, 1_000, wordCount = 2))
        val world = TimelineWorldLayout.build(plan, listOf(listOf(400f, 50f)), PhoneMetrics, stageW)
        val stage = TimelineStage()
        stage.bind(plan, world, stageW, stageH, anchor, 0L)
        stage.setBoldWidths(0) { k -> if (k == 0) 440f else 55f }
        val slot = world.nodes[0].slots[0]
        assertTrue(slot.scale < 1.0)
        val placer = TimelineWordPlacer()
        assertTrue(placer.place(stage, 0))
        assertEquals(440.0 * slot.scale, placer.boldWidth[0], 1e-4)
        assertEquals(55.0, placer.boldWidth[1], 1e-4)
    }

    @Test
    fun aPhraseIsNotPlacedUntilItsBoldWidthsAreIn() {
        // Review M1: the ExtraBold widths arrive after the ribbon is built; a phrase is drawn only once they are in, so its
        // words never move when they arrive.
        val plan = planOf(lyric(0, 0, 1_000, wordCount = 3), lyric(1, 1_000, 2_000, wordCount = 3))
        val world = worldOf(plan)
        val stage = TimelineStage()
        stage.bind(plan, world, stageW, stageH, anchor, 0L)
        val placer = TimelineWordPlacer()
        assertTrue(!stage.boldWidthsReady(0) && !placer.place(stage, 0))
        stage.setBoldWidths(0) { 30f }
        assertTrue(stage.boldWidthsReady(0) && placer.place(stage, 0))
        assertTrue(!placer.place(stage, 1), "phrase 1 still waits")
        // A new layout (an offset change) starts again from nothing.
        stage.bind(plan, worldOf(plan), stageW, stageH, anchor, 0L)
        assertTrue(!stage.boldWidthsReady(0))
    }

    @Test
    fun aPushedWordIsTappedWhereItIsDrawn() {
        // Review L3: the touch boxes follow the drawn words, not the slots, while the sung word pushes its neighbours aside.
        val plan = hardPlan()
        val world = worldOf(plan)
        val stage = stageOf(plan, world)
        val placer = TimelineWordPlacer()
        val slack = spacing / 2.0
        val textHeight = PhoneMetrics.primaryLineHeightSp.toDouble()
        var nanos = 1_000_000_000L
        var t = 0.0
        var tapped = 0
        while (t < 17_000.0) {
            nanos += 16_666_667L
            t += 16.666667
            stage.step(nanos, t.toLong(), playing = true, speed = 1f)
            for (i in stage.visibleFirst..stage.visibleLast) {
                if (!placer.place(stage, i)) continue
                val node = world.nodes[i]
                for (k in 0 until placer.count) {
                    val slot = node.slots[k]
                    // The drawn word's outer edge, just inside it, where the slot's own touch box no longer reaches.
                    val outward = if (placer.centerX[k] > slot.centerX) 1.0 else -1.0
                    val x = placer.centerX[k] + outward * (placer.halfWidth[k] - 0.5)
                    val slotEdge = if (outward > 0) slot.leftX + slot.widthDp + slack else slot.leftX - slack
                    if (outward * (x - slotEdge) <= 0.0) continue
                    val y = node.y + PhoneMetrics.railOffsetDp + textHeight / 2.0
                    val hit = stage.hitTest(x - stage.cameraX + stageW / 2.0, y - stage.cameraY + anchor, textHeight)
                    assertEquals(i, timelineHitPhrase(hit), "phrase at $t ms")
                    assertEquals(k, timelineHitWord(hit), "phrase $i word $k at $t ms")
                    tapped++
                }
            }
        }
        assertTrue(tapped > 20, "tapped $tapped pushed words outside their slots")
    }

    /** A word-synced phrase with the given (start, end) word times. */
    private fun timedPhrase(
        index: Int,
        start: Long,
        end: Long,
        times: List<Pair<Long, Long>>,
    ): TimelinePhrase {
        val words = times.mapIndexed { k, (s, e) -> tword("r$index$k", s, e, k) }
        return TimelinePhrase(
            index,
            start,
            end,
            words.joinToString(" ") {
                it.text
            },
            words,
            TimelinePhraseKind.LYRIC,
            LineTiming.WORD,
            false,
            false,
            index,
        )
    }

    /**
     * Times as T34 leaves them when a provider's word times ran backwards: kept in reading order, a word starting with the one
     * before it, and words lasting zero. Phrase 1 starts with three words at once; the lead-in waits before phrase 0.
     */
    private fun repairedPlan(): TimelinePlan =
        planOf(
            timedPhrase(
                0,
                1_000,
                4_000,
                listOf(
                    1_000L to 1_600L,
                    1_600L to 1_600L,
                    1_600L to 2_200L,
                    2_200L to 2_200L,
                    2_200L to 2_200L,
                    2_200L to 3_000L,
                    3_000L to 4_000L,
                ),
            ),
            timedPhrase(1, 4_000, 6_000, listOf(4_000L to 4_000L, 4_000L to 4_000L, 4_000L to 6_000L)),
            timedPhrase(2, 6_050, 8_000, listOf(6_050L to 6_600L, 6_600L to 6_600L, 6_600L to 8_000L)),
        )

    @Test
    fun wordsThatStartTogetherOrLastZeroKeepTheRoomAndTheHandover() {
        val plan = repairedPlan()
        val world = worldOf(plan)
        val stage = stageOf(plan, world)
        val placer = TimelineWordPlacer()
        // The words the ring passes over: each starts with a later word, so it is never the one sung.
        val passedOver = setOf(0 to 1, 0 to 3, 0 to 4, 1 to 0, 1 to 1, 2 to 1)
        var nanos = 1_000_000_000L
        var t = 0.0
        var lastPhrase = -1
        var lastWord = -1
        var lastRing = 0.0
        val handovers = HashSet<Pair<Int, Int>>()
        while (t < 8_500.0) {
            nanos += 16_666_667L
            t += 16.666667
            stage.step(nanos, t.toLong(), playing = true, speed = 1f)
            val s = stage.sample
            val active = s.activePhraseIndex
            val word = s.activeWordIndex
            if (!s.isLeadInBeforeStart && (active to word) !in passedOver) handovers += active to word
            assertTrue((active to word) !in passedOver || s.isLeadInBeforeStart, "word $word of phrase $active is sung at $t ms")
            // At every handover the ring is already on the word that takes over: it never jumps over a passed-over word.
            if (lastPhrase >= 0 && (active != lastPhrase || word != lastWord) && !s.isLeadInBeforeStart) {
                val slot = world.nodes[active].slots[word].centerX
                assertTrue(
                    abs(lastRing - slot) < 12.0,
                    "the ring was ${abs(lastRing - slot)} dp from word $word of phrase $active at $t ms",
                )
            }
            lastPhrase = active
            lastWord = word
            lastRing = stage.ringX
            for ((i, k) in passedOver) assertEquals(0f, stage.wordGlow[stage.wordOffset[i] + k], "word $k of phrase $i glows at $t ms")
            for (i in stage.visibleFirst..stage.visibleLast) {
                if (!placer.place(stage, i)) continue
                assertNoOverlap(placer, world.nodes[i].direction, "phrase $i, $t ms")
                if (placer.current >= 0) assertEquals(word, placer.current, "the bold word of phrase $i at $t ms")
            }
        }
        // Every word that is sung took its turn.
        assertEquals(setOf(0 to 0, 0 to 2, 0 to 5, 0 to 6, 1 to 2, 2 to 0, 2 to 2), handovers)
    }

    @Test
    fun thePlannerKeepsRepairedWordsInReadingOrder() {
        // T34's repaired rows reach the planner as they are: every word kept, in order, starts never going back.
        val words =
            listOf(
                sw("one", 1_000, 1_600),
                sw("two", 1_600, 1_600),
                sw("three", 1_600, 2_200),
                sw("four", 2_200, 2_200),
                sw("five", 2_200, 3_000),
            )
        val phrase = planTimeline(listOf(lineRow(1_000, 3_000, "one two three four five", words))).phrases.single()
        assertEquals(listOf("one", "two", "three", "four", "five"), phrase.words.map { it.text })
        assertTrue(phrase.words.zipWithNext().all { (a, b) -> b.startMs >= a.startMs })
        assertTrue(phrase.hasGenuineWordSync)
    }

    @Test
    fun theLeadInWaitsOnTheWordThePhraseStartsOn() {
        val plan = planOf(timedPhrase(0, 1_000, 3_000, listOf(1_000L to 1_000L, 1_000L to 2_000L, 2_000L to 3_000L)))
        val stage = stageOf(plan, worldOf(plan))
        stage.step(1_000_000_000L, 500L, playing = true, speed = 1f)
        assertTrue(stage.sample.isLeadInBeforeStart)
        assertEquals(
            stage.world!!
                .nodes[0]
                .slots[1]
                .centerX,
            stage.ringX,
            1e-9,
        )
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
        direction: Int = 1,
    ): List<TimelineWordSlot> {
        var cursor = 0.0
        return widths.map { w ->
            val c = direction * (cursor + w / 2.0)
            cursor += w + spacing
            TimelineWordSlot(c, c - w / 2.0, w, 1.0)
        }
    }

    /** A placer with room for [bold].size words and those ExtraBold widths (dp, at the fit scale). */
    private fun placerWithBold(bold: List<Double>): TimelineWordPlacer {
        val placer = TimelineWordPlacer()
        placer.reserve(bold.size)
        for (k in bold.indices) placer.boldWidth[k] = bold[k]
        return placer
    }
}
