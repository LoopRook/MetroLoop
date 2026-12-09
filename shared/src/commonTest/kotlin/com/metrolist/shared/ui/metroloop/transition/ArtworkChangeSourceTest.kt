// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): song-change driver selection.
package com.metrolist.shared.ui.metroloop.transition

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArtworkChangeSourceTest {
    @Test
    fun directionFollowsTheIndexDelta() {
        assertEquals(1, artworkChangeDirection(previousIndex = 3, newIndex = 4, queueSize = 10))
        assertEquals(-1, artworkChangeDirection(previousIndex = 4, newIndex = 3, queueSize = 10))
        assertEquals(1, artworkChangeDirection(previousIndex = 2, newIndex = 7, queueSize = 10))
        assertEquals(-1, artworkChangeDirection(previousIndex = 7, newIndex = 2, queueSize = 10))
    }

    @Test
    fun queueWrapKeepsTheDirectionOfTravel() {
        // Next from the last entry wraps to the first.
        assertEquals(1, artworkChangeDirection(previousIndex = 9, newIndex = 0, queueSize = 10))
        // Previous from the first entry wraps to the last.
        assertEquals(-1, artworkChangeDirection(previousIndex = 0, newIndex = 9, queueSize = 10))
        assertEquals(1, artworkChangeDirection(previousIndex = 2, newIndex = 0, queueSize = 3))
        assertEquals(-1, artworkChangeDirection(previousIndex = 0, newIndex = 2, queueSize = 3))
    }

    @Test
    fun twoEntryQueueUsesTheDeltaBecauseWrapIsAmbiguous() {
        assertEquals(1, artworkChangeDirection(previousIndex = 0, newIndex = 1, queueSize = 2))
        assertEquals(-1, artworkChangeDirection(previousIndex = 1, newIndex = 0, queueSize = 2))
    }

    @Test
    fun unchangedIndexCountsAsNext() {
        assertEquals(1, artworkChangeDirection(previousIndex = 4, newIndex = 4, queueSize = 10))
        assertEquals(1, artworkChangeDirection(previousIndex = -1, newIndex = 0, queueSize = 1))
    }

    @Test
    fun aSwipePlaysTheManualSkipDriverLikeAButtonSkip() {
        assertEquals(ArtworkDriver.MANUAL_SKIP, selectArtworkDriver(ArtworkChangeSource.SWIPE, mixActive = false))
        assertEquals(
            selectArtworkDriver(ArtworkChangeSource.MANUAL, mixActive = false),
            selectArtworkDriver(ArtworkChangeSource.SWIPE, mixActive = false),
        )
        assertEquals(
            planDriverSteps(ArtworkDriver.MANUAL_SKIP, 0),
            planDriverSteps(selectArtworkDriver(ArtworkChangeSource.SWIPE, mixActive = false), 0),
        )
    }

    @Test
    fun aSwipeInsideACrossfadeGetsExactlyTheDriverOfAButtonSkip() {
        // A button skip during a crossfade follows the mix, so a swipe does too.
        assertEquals(ArtworkDriver.MIX, selectArtworkDriver(ArtworkChangeSource.MANUAL, mixActive = true))
        assertEquals(ArtworkDriver.MIX, selectArtworkDriver(ArtworkChangeSource.SWIPE, mixActive = true))
        for (mix in listOf(false, true)) {
            assertEquals(
                selectArtworkDriver(ArtworkChangeSource.MANUAL, mix),
                selectArtworkDriver(ArtworkChangeSource.SWIPE, mix),
            )
        }
    }

    @Test
    fun noSourceSelectsTheNoTransitionDriver() {
        for (source in ArtworkChangeSource.entries) {
            for (mix in listOf(false, true)) {
                assertTrue(selectArtworkDriver(source, mix) != ArtworkDriver.NONE, "$source mix=$mix")
            }
        }
        assertTrue(planDriverSteps(ArtworkDriver.NONE, 0).isEmpty())
    }

    @Test
    fun swipeMarkWinsOverNearEnd() {
        assertEquals(ArtworkChangeSource.SWIPE, classifyArtworkChange(swipeMarked = true, manualMarked = true, nearTrackEnd = true))
        assertEquals(ArtworkChangeSource.AUTO, classifyArtworkChange(swipeMarked = false, manualMarked = false, nearTrackEnd = true))
        assertEquals(ArtworkChangeSource.MANUAL, classifyArtworkChange(swipeMarked = false, manualMarked = false, nearTrackEnd = false))
    }

    @Test
    fun aMarkedSkipIsManualEvenAtTheEndOfATrack() {
        assertEquals(ArtworkChangeSource.MANUAL, classifyArtworkChange(swipeMarked = false, manualMarked = true, nearTrackEnd = true))
    }

    @Test
    fun trackerClassifiesAndClearsItsMarks() {
        ManualSkipSignal.clear()
        val tracker = ArtworkChangeTracker()
        assertEquals(ArtworkChangeSource.MANUAL, tracker.consume())
        tracker.markSwipe()
        assertEquals(ArtworkChangeSource.SWIPE, tracker.consume())
        // The mark is spent: the next change is manual again.
        assertEquals(ArtworkChangeSource.MANUAL, tracker.consume())
        tracker.onPosition(positionMs = 200_000, durationMs = 201_000)
        assertEquals(ArtworkChangeSource.AUTO, tracker.consume())
        assertEquals(ArtworkChangeSource.MANUAL, tracker.consume())
        // Far from the end, or an unknown duration, is not an automatic advance.
        tracker.onPosition(positionMs = 30_000, durationMs = 201_000)
        tracker.onPosition(positionMs = 5_000, durationMs = 0)
        assertEquals(ArtworkChangeSource.MANUAL, tracker.consume())
    }

    @Test
    fun twoTransitionsWatchingOneChangeGetTheSameAnswer() {
        // Immersive mode composes the card's transition and the expanded art's transition together.
        ManualSkipSignal.clear()
        val tracker = ArtworkChangeTracker()
        tracker.markSwipe(direction = -1)
        val first = tracker.consumeChangeFor("a#1")
        val second = tracker.consumeChangeFor("a#1")
        assertEquals(ArtworkChangeSource.SWIPE, first.source)
        assertEquals(-1, first.swipeDirection)
        assertEquals(first, second)
        // The next track change is its own change: the swipe mark was spent by the first one.
        val next = tracker.consumeChangeFor("b#2")
        assertEquals(ArtworkChangeSource.MANUAL, next.source)
        assertEquals(null, next.swipeDirection)
        assertEquals(next, tracker.consumeChangeFor("b#2"))
    }

    @Test
    fun aChangeWithoutAKeyIsNeverShared() {
        ManualSkipSignal.clear()
        val tracker = ArtworkChangeTracker()
        tracker.markSwipe()
        assertEquals(ArtworkChangeSource.SWIPE, tracker.consumeChangeFor(null).source)
        assertEquals(ArtworkChangeSource.MANUAL, tracker.consumeChangeFor(null).source)
    }
}

class ArtworkDriverSelectionTest {
    @Test
    fun manualSkipUsesTheCompressedDriver() {
        assertEquals(ArtworkDriver.MANUAL_SKIP, selectArtworkDriver(ArtworkChangeSource.MANUAL, mixActive = false))
    }

    @Test
    fun automaticAdvanceUsesTheNaturalDriver() {
        assertEquals(ArtworkDriver.NATURAL, selectArtworkDriver(ArtworkChangeSource.AUTO, mixActive = false))
    }

    @Test
    fun crossfadeFollowsTheMixForManualAndAutomaticChanges() {
        assertEquals(ArtworkDriver.MIX, selectArtworkDriver(ArtworkChangeSource.MANUAL, mixActive = true))
        assertEquals(ArtworkDriver.MIX, selectArtworkDriver(ArtworkChangeSource.AUTO, mixActive = true))
        assertTrue(planDriverSteps(ArtworkDriver.MIX, 0).isEmpty())
    }

    @Test
    fun manualDriverPlaysTheRecoveredProfile() {
        assertEquals(
            listOf(
                DriverStep.Tween(680, 280),
                DriverStep.Tween(1220, 240),
                DriverStep.WaitForArt(800),
                DriverStep.Tween(2900, 1210),
            ),
            planDriverSteps(ArtworkDriver.MANUAL_SKIP, 0),
        )
    }

    @Test
    fun naturalDriverPlaysTheFullTimelineInRealTime() {
        assertEquals(
            listOf(
                DriverStep.Tween(1220, 1220),
                DriverStep.WaitForArt(800),
                DriverStep.Tween(2900, 1680),
            ),
            planDriverSteps(ArtworkDriver.NATURAL, 0),
        )
    }

    @Test
    fun manualDriverIsMuchShorterThanTheNaturalOne() {
        fun total(steps: List<DriverStep>) = steps.filterIsInstance<DriverStep.Tween>().sumOf { it.durationMs }
        assertEquals(1730, total(planDriverSteps(ArtworkDriver.MANUAL_SKIP, 0)))
        assertEquals(2900, total(planDriverSteps(ArtworkDriver.NATURAL, 0)))
    }

    @Test
    fun plansResumeFromAMidSessionPosition() {
        // Halfway through the retract: only the rest of that stage, the wait and the remainder are left.
        assertEquals(
            listOf(
                DriverStep.Tween(1220, 120),
                DriverStep.WaitForArt(800),
                DriverStep.Tween(2900, 1210),
            ),
            planDriverSteps(ArtworkDriver.MANUAL_SKIP, 950),
        )
        // Once the incoming art is visible there is nothing to wait for.
        assertEquals(
            listOf(DriverStep.Tween(2900, 1210)),
            planDriverSteps(ArtworkDriver.MANUAL_SKIP, 1220),
        )
    }

    @Test
    fun skipDuringTheSweepFastForwardsThenContinuesWithTheNewDriver() {
        val steps = planRetargetSteps(ArtworkDriver.MANUAL_SKIP, 300)
        assertEquals(DriverStep.Tween(680, retarget(300).durationMs), steps.first())
        assertEquals(
            listOf(DriverStep.Tween(1220, 240), DriverStep.WaitForArt(800), DriverStep.Tween(2900, 1210)),
            steps.drop(1),
        )
        // A natural session that is skipped by hand keeps its own driver for the rest.
        val natural = planRetargetSteps(ArtworkDriver.NATURAL, 300)
        assertEquals(DriverStep.Tween(680, retarget(300).durationMs), natural.first())
        assertEquals(DriverStep.Tween(1220, 540), natural[1])
    }

    @Test
    fun skipDuringTheRetractStillWaitsForTheNewArt() {
        // Next at t = 0, then Next at 900 ms: the fast-forward ends at 1220 ms, where the incoming pane
        // still holds the first skip's art. The reveal must wait for the new art before it starts.
        val steps = planRetargetSteps(ArtworkDriver.MANUAL_SKIP, 900)
        assertEquals(
            listOf(
                DriverStep.Tween(1220, retarget(900).durationMs),
                DriverStep.WaitForArt(800),
                DriverStep.Tween(2900, 1210),
            ),
            steps,
        )
        assertEquals(
            listOf(
                DriverStep.Tween(1220, retarget(900).durationMs),
                DriverStep.WaitForArt(800),
                DriverStep.Tween(2900, 1680),
            ),
            planRetargetSteps(ArtworkDriver.NATURAL, 900),
        )
    }

    @Test
    fun everyRetargetBelowTheRetractEndWaitsForArt() {
        for (driver in listOf(ArtworkDriver.MANUAL_SKIP, ArtworkDriver.NATURAL)) {
            for (elapsed in 0 until SKETCH_RETRACT_END_MS step 20) {
                val steps = planRetargetSteps(driver, elapsed)
                val wait = steps.indexOfFirst { it is DriverStep.WaitForArt }
                val reveal = steps.indexOfLast { it is DriverStep.Tween }
                assertTrue(wait in 0 until reveal, "no wait before the reveal at $elapsed ms for $driver")
            }
        }
    }

    @Test
    fun aFreshPlanStillSkipsTheWaitOnceTheIncomingArtIsVisible() {
        assertTrue(planDriverSteps(ArtworkDriver.MANUAL_SKIP, 1500).none { it is DriverStep.WaitForArt })
        assertTrue(planDriverSteps(ArtworkDriver.MANUAL_SKIP, 1100).any { it is DriverStep.WaitForArt })
    }

    @Test
    fun skipAfterTheIncomingArtShowsRestartsFromZero() {
        assertEquals(planDriverSteps(ArtworkDriver.MANUAL_SKIP, 0), planRetargetSteps(ArtworkDriver.MANUAL_SKIP, 1500))
    }
}

class ManualSkipSignalTest {
    @Test
    fun theMarkIsSpentByTheChangeItBelongsTo() {
        ManualSkipSignal.clear()
        assertFalse(ManualSkipSignal.consume())
        ManualSkipSignal.mark()
        assertTrue(ManualSkipSignal.consume())
        assertFalse(ManualSkipSignal.consume())
    }

    @Test
    fun skipInTheLastSecondsOfATrackStaysManual() {
        ManualSkipSignal.clear()
        val tracker = ArtworkChangeTracker()
        tracker.onPosition(positionMs = 200_500, durationMs = 201_000)
        ManualSkipSignal.mark()
        assertEquals(ArtworkChangeSource.MANUAL, tracker.consume())
    }

    @Test
    fun anUnmarkedChangeAfterTheTrackEndIsAutomatic() {
        ManualSkipSignal.clear()
        val tracker = ArtworkChangeTracker()
        tracker.onPosition(positionMs = 200_500, durationMs = 201_000)
        assertEquals(ArtworkChangeSource.AUTO, tracker.consume())
    }

    @Test
    fun aSwipeStillWinsWhenThePlayerAlsoMarkedASkip() {
        ManualSkipSignal.clear()
        val tracker = ArtworkChangeTracker()
        tracker.markSwipe()
        ManualSkipSignal.mark()
        assertEquals(ArtworkChangeSource.SWIPE, tracker.consume())
        // Both marks were spent.
        assertEquals(ArtworkChangeSource.MANUAL, tracker.consume())
    }
}

class MixChangeGateTest {
    @Test
    fun aChangeDuringTheCrossfadeBelongsToTheMix() {
        val gate = MixChangeGate()
        gate.onMixStart()
        assertTrue(gate.routesToMix(mixInProgress = true, nowMs = 100))
    }

    @Test
    fun noMixMeansNoMixRouting() {
        assertFalse(MixChangeGate().routesToMix(mixInProgress = false, nowMs = 100))
    }

    @Test
    fun aSkipSoonAfterACrossfadeGetsItsOwnTransition() {
        val gate = MixChangeGate()
        gate.onMixStart()
        // The crossfade's own track change arrived while it ran.
        assertTrue(gate.routesToMix(mixInProgress = true, nowMs = 500))
        gate.onMixEnd(nowMs = 4_000)
        // The user taps Next one second later: normal transition, not MIX.
        assertFalse(gate.routesToMix(mixInProgress = false, nowMs = 5_000))
        assertFalse(gate.routesToMix(mixInProgress = false, nowMs = 5_100))
    }

    @Test
    fun aLateTrackChangeOfTheMixIsClaimedOnceAndOnlyInsideTheWindow() {
        val gate = MixChangeGate()
        gate.onMixStart()
        gate.onMixEnd(nowMs = 4_000)
        assertTrue(gate.routesToMix(mixInProgress = false, nowMs = 4_800))
        // Claimed: the next change is normal.
        assertFalse(gate.routesToMix(mixInProgress = false, nowMs = 4_900))

        val late = MixChangeGate()
        late.onMixStart()
        late.onMixEnd(nowMs = 4_000)
        assertFalse(late.routesToMix(mixInProgress = false, nowMs = 6_000))
    }

    @Test
    fun aNewCrossfadeArmsTheGateAgain() {
        val gate = MixChangeGate()
        gate.onMixStart()
        assertTrue(gate.routesToMix(mixInProgress = true, nowMs = 100))
        gate.onMixEnd(nowMs = 200)
        gate.onMixStart()
        gate.onMixEnd(nowMs = 9_000)
        assertTrue(gate.routesToMix(mixInProgress = false, nowMs = 9_500))
    }
}

class MixWallClockTest {
    @Test
    fun wallTimeNeverRunsBackwardsWithinOneCrossfade() {
        var wall = 0
        var progress = 0f
        // A dipping progress sample (below the restart drop) must not move the wall back.
        for (next in listOf(0.1f, 0.3f, 0.29f, 0.5f, 0.49f, 0.76f, 0.75f, 0.95f, 1f)) {
            val updated = nextMixWallMs(wall, progress, next)
            assertTrue(updated >= wall, "wall went back at progress $next: $wall -> $updated")
            wall = updated
            progress = next
        }
        assertEquals(SKETCH_WAVE_DURATION_MS, wall)
    }

    @Test
    fun aReversedProgressReadingCannotPlayTheTimelineBackwards() {
        // The engine's own progress is used, so a flip never turns 0.6 into 0.4. If it did, the wall holds.
        assertEquals(mixToWallMs(0.6f), nextMixWallMs(mixToWallMs(0.6f), 0.6f, 0.4f))
    }

    @Test
    fun aNewCrossfadeStartsOver() {
        assertEquals(0, nextMixWallMs(SKETCH_WAVE_DURATION_MS, 0.99f, 0f))
    }
}
