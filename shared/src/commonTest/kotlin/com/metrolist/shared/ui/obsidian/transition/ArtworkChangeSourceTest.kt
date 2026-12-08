// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): song-change driver selection.
package com.metrolist.shared.ui.obsidian.transition

import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun swipeIsNeverPlayedAsATransition() {
        assertEquals(ArtworkDriver.NONE, selectArtworkDriver(ArtworkChangeSource.SWIPE, mixActive = false))
        // Even inside a crossfade the swipe keeps Metrolist's pane slide.
        assertEquals(ArtworkDriver.NONE, selectArtworkDriver(ArtworkChangeSource.SWIPE, mixActive = true))
        assertTrue(planDriverSteps(ArtworkDriver.NONE, 0).isEmpty())
    }

    @Test
    fun swipeMarkWinsOverNearEnd() {
        assertEquals(ArtworkChangeSource.SWIPE, classifyArtworkChange(swipeMarked = true, nearTrackEnd = true))
        assertEquals(ArtworkChangeSource.AUTO, classifyArtworkChange(swipeMarked = false, nearTrackEnd = true))
        assertEquals(ArtworkChangeSource.MANUAL, classifyArtworkChange(swipeMarked = false, nearTrackEnd = false))
    }

    @Test
    fun trackerClassifiesAndClearsItsMarks() {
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
    fun skipAfterTheIncomingArtShowsRestartsFromZero() {
        assertEquals(planDriverSteps(ArtworkDriver.MANUAL_SKIP, 0), planRetargetSteps(ArtworkDriver.MANUAL_SKIP, 1500))
    }
}
