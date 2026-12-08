// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): song-change transition.
package com.metrolist.shared.ui.obsidian.transition

import com.metrolist.shared.settings.SongTransitionStyle
import com.metrolist.shared.ui.obsidian.ObsidianCaps
import com.metrolist.shared.ui.obsidian.ObsidianPrefs
import com.metrolist.shared.ui.obsidian.SongTransitionKind
import com.metrolist.shared.ui.obsidian.resolveObsidianStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArtworkSwipePolicyTest {
    private fun mode(
        transition: SongTransitionKind,
        swipeEnabled: Boolean = true,
        hosted: Boolean = true,
    ) = swipeArtworkMode(swipeEnabled, transition, hosted)

    @Test
    fun classicAndSketchWaveReplaceTheSlideWithTheTransition() {
        assertEquals(SwipeArtworkMode.TRANSITION, mode(SongTransitionKind.CLASSIC))
        assertEquals(SwipeArtworkMode.TRANSITION, mode(SongTransitionKind.SKETCH_WAVE))
    }

    @Test
    fun metrolistStyleAndMotionOffKeepTheSlide() {
        assertEquals(SwipeArtworkMode.SLIDE, mode(SongTransitionKind.METROLIST))
        assertEquals(SwipeArtworkMode.SLIDE, mode(SongTransitionKind.NONE))
    }

    @Test
    fun swipeThumbnailOffMeansNoSwipeInEveryStyle() {
        for (kind in SongTransitionKind.entries) {
            assertEquals(SwipeArtworkMode.OFF, mode(kind, swipeEnabled = false), "$kind")
            assertEquals(SwipeArtworkMode.OFF, mode(kind, swipeEnabled = false, hosted = false), "$kind")
        }
    }

    @Test
    fun theSlideStaysWhereTheTransitionDoesNotDrawTheArtwork() {
        // Fullscreen, canvas, video, beside-title artwork and the lyrics view are not drawn by the transition.
        for (kind in SongTransitionKind.entries) {
            assertEquals(SwipeArtworkMode.SLIDE, mode(kind, hosted = false), "$kind")
        }
    }

    @Test
    fun playsOnSwipeOnlyForTheTwoObsidianTransitions() {
        assertEquals(
            setOf(SongTransitionKind.CLASSIC, SongTransitionKind.SKETCH_WAVE),
            SongTransitionKind.entries.filter { it.playsOnSwipe() }.toSet(),
        )
    }

    private fun resolved(
        master: Boolean,
        transition: SongTransitionStyle = SongTransitionStyle.AUTO,
        motion: Boolean = true,
        swipeEnabled: Boolean = true,
    ) = swipeArtworkMode(
        swipeEnabled = swipeEnabled,
        transition =
            resolveObsidianStyle(
                ObsidianPrefs(master = master, transition = transition),
                motionEnabled = motion,
                caps = ObsidianCaps(),
            ).transition,
        transitionHostsArtwork = true,
    )

    @Test
    fun settingsCombinationsResolveToTheExpectedMode() {
        // Master off, nothing chosen: Metrolist, slide as today.
        assertEquals(SwipeArtworkMode.SLIDE, resolved(master = false))
        // Master on: AUTO resolves to Sketch Wave.
        assertEquals(SwipeArtworkMode.TRANSITION, resolved(master = true))
        // Explicit choices win over the master.
        assertEquals(SwipeArtworkMode.TRANSITION, resolved(master = false, transition = SongTransitionStyle.CLASSIC))
        assertEquals(SwipeArtworkMode.SLIDE, resolved(master = true, transition = SongTransitionStyle.METROLIST))
        // Motion off: instant swap, slide as today, even with Sketch Wave chosen.
        assertEquals(SwipeArtworkMode.SLIDE, resolved(master = true, motion = false))
        assertEquals(SwipeArtworkMode.SLIDE, resolved(master = false, transition = SongTransitionStyle.SKETCH_WAVE, motion = false))
        // Swipe thumbnail off.
        assertEquals(SwipeArtworkMode.OFF, resolved(master = true, swipeEnabled = false))
    }
}

/** Direction of a swipe change: from the gesture, never from the queue index. */
class ArtworkSwipeDirectionTest {
    /** The visual direction a swipe change ends up with, as `ArtworkChangeEffects` resolves it. */
    private fun swipeChange(
        settleDirection: Int,
        previousIndex: Int,
        newIndex: Int,
        queueSize: Int,
    ): Int {
        val tracker = ArtworkChangeTracker()
        ManualSkipSignal.clear()
        tracker.markSwipe(swipeVisualDirection(settleDirection))
        val change = tracker.consumeChange()
        assertEquals(ArtworkChangeSource.SWIPE, change.source)
        return resolveArtworkDirection(change.swipeDirection, artworkChangeDirection(previousIndex, newIndex, queueSize))
    }

    @Test
    fun theVisualDirectionIsTheOppositeOfTheDragSide() {
        // Dragging right (settle from the left) brings the new art in from the left: direction -1.
        assertEquals(-1, swipeVisualDirection(1))
        // Dragging left brings it in from the right: +1.
        assertEquals(1, swipeVisualDirection(-1))
    }

    @Test
    fun ltrSwipeFollowsTheGesture() {
        // Drag left = next (3 to 4), drag right = previous (4 to 3).
        assertEquals(1, swipeChange(settleDirection = -1, previousIndex = 3, newIndex = 4, queueSize = 10))
        assertEquals(-1, swipeChange(settleDirection = 1, previousIndex = 4, newIndex = 3, queueSize = 10))
    }

    @Test
    fun rtlSwipeFollowsTheGestureNotTheQueue() {
        // RTL: drag right = next (3 to 4). The art still enters from the left, opposite to the index delta.
        assertEquals(-1, swipeChange(settleDirection = 1, previousIndex = 3, newIndex = 4, queueSize = 10))
        assertEquals(1, artworkChangeDirection(3, 4, 10))
        // RTL: drag left = previous (4 to 3). The art enters from the right.
        assertEquals(1, swipeChange(settleDirection = -1, previousIndex = 4, newIndex = 3, queueSize = 10))
    }

    @Test
    fun twoEntryQueueWrapsInBothDirections() {
        // LTR, track 2 to track 1 by dragging left (next, wraps): the index delta alone says previous.
        assertEquals(-1, artworkChangeDirection(1, 0, 2))
        assertEquals(1, swipeChange(settleDirection = -1, previousIndex = 1, newIndex = 0, queueSize = 2))
        // LTR, track 1 to track 2 by dragging right (previous, wraps): the index delta alone says next.
        assertEquals(1, artworkChangeDirection(0, 1, 2))
        assertEquals(-1, swipeChange(settleDirection = 1, previousIndex = 0, newIndex = 1, queueSize = 2))
        // RTL mirrors the drag side but not the visual rule: dragging right (next, wraps) enters from the left.
        assertEquals(-1, swipeChange(settleDirection = 1, previousIndex = 1, newIndex = 0, queueSize = 2))
        assertEquals(1, swipeChange(settleDirection = -1, previousIndex = 0, newIndex = 1, queueSize = 2))
    }

    @Test
    fun buttonsAndAutoAdvanceKeepTheQueueDelta() {
        ManualSkipSignal.clear()
        val tracker = ArtworkChangeTracker()
        val change = tracker.consumeChange()
        assertEquals(ArtworkChangeSource.MANUAL, change.source)
        assertEquals(null, change.swipeDirection)
        assertEquals(-1, resolveArtworkDirection(change.swipeDirection, artworkChangeDirection(1, 0, 2)))
        assertEquals(1, resolveArtworkDirection(null, artworkChangeDirection(9, 0, 10)))
    }

    @Test
    fun theSwipeDirectionIsSpentWithItsMark() {
        ManualSkipSignal.clear()
        val tracker = ArtworkChangeTracker()
        tracker.markSwipe(-1)
        assertEquals(-1, tracker.consumeChange().swipeDirection)
        assertEquals(null, tracker.consumeChange().swipeDirection)
    }
}

/** The swipe gate and the render branch share one predicate. */
class ArtworkTransitionHostTest {
    @Test
    fun theSlotIsOnlyTheCompactThumbnailWithoutVideo() {
        assertTrue(artworkTransitionSlotAvailable(false, false, false, false, false))
        assertFalse(artworkTransitionSlotAvailable(showVideoSurface = true, false, false, false, false))
        assertFalse(artworkTransitionSlotAvailable(false, usesFullscreenThumbnail = true, false, false, false))
        assertFalse(artworkTransitionSlotAvailable(false, false, usesCanvasThumbnail = true, false, false))
        assertFalse(artworkTransitionSlotAvailable(false, false, false, artworkBesideTitle = true, false))
        assertFalse(artworkTransitionSlotAvailable(false, false, false, false, videoCollapsed = true))
    }

    @Test
    fun theTransitionIsEnabledOnlyForActiveContentWithoutLyrics() {
        assertTrue(artworkTransitionEnabled(contentActive = true, lyricsVisible = false))
        assertFalse(artworkTransitionEnabled(contentActive = false, lyricsVisible = false))
        assertFalse(artworkTransitionEnabled(contentActive = true, lyricsVisible = true))
        assertFalse(artworkTransitionEnabled(contentActive = false, lyricsVisible = true))
    }

    @Test
    fun theSlideIsNeverOffUnlessTheTransitionDrawsTheArtwork() {
        // Every combination of the player's layout flags. The gate PlayerScreen builds is
        // slot && enabled; the slide may only be off (TRANSITION) when both hold.
        for (bits in 0 until 128) {
            fun flag(bit: Int) = bits and (1 shl bit) != 0
            val video = flag(0)
            val full = flag(1)
            val canvas = flag(2)
            val beside = flag(3)
            val collapsed = flag(4)
            val active = flag(5)
            val lyrics = flag(6)
            val slot = artworkTransitionSlotAvailable(video, full, canvas, beside, collapsed)
            val hosted = slot && artworkTransitionEnabled(active, lyrics)
            for (kind in SongTransitionKind.entries) {
                val mode = swipeArtworkMode(swipeEnabled = true, transition = kind, transitionHostsArtwork = hosted)
                if (mode == SwipeArtworkMode.TRANSITION) {
                    assertTrue(active && !lyrics && !video && !full && !canvas && !beside && !collapsed, "bits=$bits $kind")
                    assertTrue(kind.playsOnSwipe())
                }
            }
        }
    }
}
