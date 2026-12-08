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
