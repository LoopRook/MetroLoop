package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.settings.MetroLoopToggle
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsFace
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The review's second pass: no stale ribbon after a change, and a per-frame word pass limited to what can move or be seen. */
class TimelineStagePassTest {
    private val stageW = 390.0
    private val stageH = 560.0
    private val anchor = timelineAnchorYDp(560f, 0f, 0f).toDouble()

    private fun worldOf(plan: TimelinePlan): TimelineWorld = TimelineWorldLayout.build(plan, widthsOf(plan), PhoneMetrics, stageW)

    /** 40 phrases: timed lyrics, line-only lyrics, instrumentals, some joined by a tight connector, some RTL. */
    private fun longPlan(count: Int = 40): TimelinePlan {
        val phrases = ArrayList<TimelinePhrase>(count)
        var start = 1_000L
        for (i in 0 until count) {
            val end = start + 2_000L + (i % 3) * 400L
            val phrase =
                when {
                    i % 9 == 4 -> {
                        instrumental(i, start, end)
                    }

                    i % 7 == 3 -> {
                        val base = lyric(i, start, end, wordCount = 4)
                        base.copy(timing = LineTiming.ESTIMATED, words = base.words.map { it.copy(estimated = true) })
                    }

                    else -> {
                        lyric(i, start, end, wordCount = 3 + i % 4, rtl = i % 11 == 6)
                    }
                }
            phrases.add(phrase)
            start = if (i % 4 == 1) end else end + 350L
        }
        return TimelinePlan(phrases)
    }

    /** A stage that steps only what can move or be seen, and the reference that steps every word, fed the same frames. */
    private class StagePair(
        plan: TimelinePlan,
        world: TimelineWorld,
        w: Double,
        h: Double,
        a: Double,
    ) {
        val limited = TimelineStage()
        val full = TimelineStage().also { it.animateEveryPhrase = true }
        var nanos = 1_000_000_000L

        init {
            bind(plan, world, w, h, a, 0L)
        }

        fun bind(
            plan: TimelinePlan,
            world: TimelineWorld,
            w: Double,
            h: Double,
            a: Double,
            positionMs: Long,
        ) {
            limited.bind(plan, world, w, h, a, positionMs)
            full.bind(plan, world, w, h, a, positionMs)
            same("bind")
        }

        fun step(
            positionMs: Long,
            playing: Boolean = true,
        ) {
            nanos += 16_666_667L
            val a = limited.step(nanos, positionMs, playing, 1f)
            val b = full.step(nanos, positionMs, playing, 1f)
            assertEquals(b, a, "settling at $positionMs ms")
            same("$positionMs ms")
        }

        fun both(action: (TimelineStage) -> Unit) {
            action(limited)
            action(full)
        }

        fun same(at: String) {
            assertContentEquals(full.dotGlow, limited.dotGlow, "dot glow at $at")
            assertContentEquals(full.dotSung, limited.dotSung, "sung fill at $at")
            assertContentEquals(full.wordGlow, limited.wordGlow, "word glow at $at")
            assertContentEquals(full.revealEased, limited.revealEased, "reveals at $at")
            assertEquals(full.cameraX, limited.cameraX, "camera at $at")
        }
    }

    @Test
    fun theLimitedWordPassDrawsExactlyWhatAFullPassDraws() {
        val plan = longPlan()
        val pair = StagePair(plan, worldOf(plan), stageW, stageH, anchor)
        // Paused in the lead-in: the first dot breathes.
        repeat(90) { pair.step(0L, playing = false) }
        // Play through most of the song.
        var t = 0.0
        while (t < 60_000.0) {
            t += 16.666667
            pair.step(t.toLong())
        }
        // A far seek forward and one back (camera cuts), then a short one (the camera glides).
        pair.step(95_000L)
        repeat(60) { pair.step(95_000L + it * 17L) }
        pair.step(6_000L)
        repeat(60) { pair.step(6_000L + it * 17L) }
        pair.step(9_500L)
        repeat(120) { pair.step(9_500L + it * 17L) }
        // Browse far ahead while playing, take a seek from elsewhere mid-browse, then return.
        pair.both { it.beginBrowse() }
        repeat(80) {
            pair.both { s -> s.browseBy(-60.0, 25.0) }
            pair.step(11_500L + it * 17L)
        }
        pair.step(40_000L)
        repeat(90) { pair.step(40_000L + it * 17L) }
        pair.both { it.endBrowse() }
        repeat(120) { pair.step(41_600L + it * 17L) }
        // Reduced motion snaps everything; then motion again.
        pair.both { it.setMotion(false) }
        pair.step(70_000L)
        repeat(20) { pair.step(70_000L + it * 17L) }
        pair.both { it.setMotion(true) }
        repeat(60) { pair.step(70_400L + it * 17L) }
        // Paused mid-song until everything settles.
        repeat(200) { pair.step(71_500L, playing = false) }
        // A rebuilt, shorter plan (an offset change) and a new song.
        val short = longPlan(12)
        pair.bind(short, worldOf(short), stageW, stageH, anchor, 20_000L)
        repeat(120) { pair.step(20_000L + it * 17L) }
        val other = longPlan(30)
        pair.bind(other, worldOf(other), stageW, stageH, anchor, 0L)
        repeat(240) { pair.step(it * 17L) }
    }

    @Test
    fun whilePlayingTheWordPassStaysNearTheRingAndTheScreen() {
        val plan = longPlan()
        val stage = TimelineStage()
        stage.bind(plan, worldOf(plan), stageW, stageH, anchor, 0L)
        var nanos = 1_000_000_000L
        var t = 0.0
        var most = 0
        var frames = 0
        while (t < 100_000.0) {
            nanos += 16_666_667L
            t += 16.666667
            stage.step(nanos, t.toLong(), playing = true, speed = 1f)
            if (frames++ == 0) continue
            val visible = stage.visibleLast - stage.visibleFirst + 1
            // The screen, the active phrase with its neighbours, and the phrase or two still fading behind the ring.
            assertTrue(
                stage.animatedPhrases <= visible + 4,
                "${stage.animatedPhrases} phrases stepped with $visible visible at $t ms",
            )
            most = maxOf(most, stage.animatedPhrases)
        }
        assertTrue(most < plan.size / 2, "at most $most of ${plan.size} phrases stepped in one frame")
    }

    @Test
    fun aPausedSettledStageStepsOnlyWhatIsOnScreen() {
        val plan = longPlan()
        val stage = TimelineStage()
        stage.bind(plan, worldOf(plan), stageW, stageH, anchor, 50_000L)
        var nanos = 1_000_000_000L
        repeat(240) {
            nanos += 16_666_667L
            stage.step(nanos, 50_000L, playing = false, speed = 1f)
        }
        val visible = stage.visibleLast - stage.visibleFirst + 1
        assertTrue(stage.animatedPhrases <= visible + 2, "${stage.animatedPhrases} stepped, $visible visible")
    }

    // ---- Which build is drawn ------------------------------------------------------------------------------------------

    private fun builtFor(key: TimelineBuildKey) = TimelineBuilt(key, Array(key.plan.size) { LyricsFace.INTER }, worldOf(key.plan))

    @Test
    fun onlyABuildMadeFromTheCurrentKeyIsDrawn() {
        val plan = longPlan(6)
        val cache = Any()
        val published = builtFor(TimelineBuildKey(plan, PhoneMetrics, cache, 390f))
        // The same inputs, as recomposition passes them again: drawn.
        assertSame(published, timelineBuildFor(published, TimelineBuildKey(plan, PhoneMetrics, cache, 390f)))
        // Nothing published yet: nothing drawn.
        assertNull(timelineBuildFor(null, TimelineBuildKey(plan, PhoneMetrics, cache, 390f)))
    }

    @Test
    fun aNewSongProviderOffsetOrSizeNeverDrawsTheOldRibbon() {
        val plan = longPlan(6)
        val cache = Any()
        val published = builtFor(TimelineBuildKey(plan, PhoneMetrics, cache, 390f))
        // A new song: a new text cache and a new plan.
        assertNull(timelineBuildFor(published, TimelineBuildKey(longPlan(8), PhoneMetrics, Any(), 390f)))
        // A new provider or an offset change: a new plan, even one with the same content.
        assertNull(timelineBuildFor(published, TimelineBuildKey(plan.copy(), PhoneMetrics, cache, 390f)))
        // A new typography: new metrics.
        assertNull(
            timelineBuildFor(
                published,
                TimelineBuildKey(plan, PhoneMetrics.copy(primaryTextSp = PhoneMetrics.primaryTextSp + 4f), cache, 390f),
            ),
        )
        // A new width.
        assertNull(timelineBuildFor(published, TimelineBuildKey(plan, PhoneMetrics, cache, 412f)))
    }

    // ---- Blur setting ----------------------------------------------------------------------------------

    @Test
    fun theBlurSettingDecidesTheArtworkBlurWhereThePlatformCanBlur() {
        val blurred = TimelineArtworkLook(38f, 0.72f, 1.12f)
        val plain = TimelineArtworkLook(0f, 0.44f, 1.08f)
        assertEquals(blurred, timelineArtworkLook(MetroLoopToggle.ON, nativeBlur = true))
        assertEquals(blurred, timelineArtworkLook(MetroLoopToggle.AUTO, nativeBlur = true))
        assertEquals(plain, timelineArtworkLook(MetroLoopToggle.OFF, nativeBlur = true))
        assertEquals(plain, timelineArtworkLook(MetroLoopToggle.ON, nativeBlur = false))
    }
}
