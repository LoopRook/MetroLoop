// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Immersive Player Mode rules.
package com.metrolist.shared.ui.metroloop.immersive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MetroLoopImmersiveStateTest {
    @Test
    fun theArtIsShownWheneverImmersiveAppliesAndTheLyricsAreClosed() {
        assertTrue(immersiveArtShown(immersive = true, lyricsOpen = false))
    }

    @Test
    fun theLyricsAreTheOnlyThingThatHidesTheArt() {
        assertFalse(immersiveArtShown(immersive = true, lyricsOpen = true))
        assertFalse(immersiveArtShown(immersive = false, lyricsOpen = false))
        assertFalse(immersiveArtShown(immersive = false, lyricsOpen = true))
    }

    @Test
    fun theStateTakesNoPlaybackInputSoPausingBufferingAndIdlingCannotShrinkTheArt() {
        // The whole decision is two booleans. Playback, buffering, taps and idle time are not inputs, which is the
        // owner's rule: the art stays full bleed. The function below is the complete signature of the rule.
        val rule: (Boolean, Boolean) -> Boolean = ::immersiveArtShown
        for (lyrics in listOf(false, true)) assertEquals(!lyrics, rule(true, lyrics))
    }

    @Test
    fun theStatusBarStaysHiddenWithTheArtAndComesBackOnlyForTheLyrics() {
        assertTrue(immersiveHidesStatusBar(immersive = true, lyricsOpen = false))
        assertFalse(immersiveHidesStatusBar(immersive = true, lyricsOpen = true))
        // Immersive off or not applicable: this rule never hides it.
        assertFalse(immersiveHidesStatusBar(immersive = false, lyricsOpen = false))
        assertFalse(immersiveHidesStatusBar(immersive = false, lyricsOpen = true))
    }

    @Test
    fun theMovingCoverPredicateIsTrueForAnyOneOfItsInputs() {
        assertFalse(movingCoverShown(false, false, false, false, false))
        assertTrue(movingCoverShown(true, false, false, false, false))
        assertTrue(movingCoverShown(false, true, false, false, false))
        assertTrue(movingCoverShown(false, false, true, false, false))
        // The incoming song's cover counts at once, so a poster never flashes in front of it.
        assertTrue(movingCoverShown(false, false, false, true, false))
        assertTrue(movingCoverShown(false, false, false, false, true))
    }

    @Test
    fun anAppleAnimatedCoverIsMovingEvenThoughItIsNotACanvasThumbnail() {
        // The owner's case: animated covers on, the cover is Apple's, usesCanvasThumbnail is false.
        val moving =
            movingCoverShown(
                canvasThumbnailShown = false,
                animatedCoverRendered = true,
                displayedSongHasMovingCover = true,
                playingSongHasMovingCover = true,
                changeInvolvesMovingCover = false,
            )
        assertTrue(moving)
        // A moving cover does not hide the art: it is drawn in the same full-bleed layer.
        assertTrue(immersiveArtShown(immersive = true, lyricsOpen = false))
        assertTrue(immersiveHidesStatusBar(immersive = true, lyricsOpen = false))
    }

    @Test
    fun thePosterStepsAsideForAnAnimationAndIsFullAtOnceWhenThereIsNone() {
        // An animated cover fading in: the poster fades out with it.
        assertEquals(1f, immersivePosterAlpha(animatedCoverOnScreen = true, animationShown = 0f))
        assertEquals(0.5f, immersivePosterAlpha(animatedCoverOnScreen = true, animationShown = 0.5f))
        assertEquals(0f, immersivePosterAlpha(animatedCoverOnScreen = true, animationShown = 1f))
        // Animated to still: the animation value is still 1 for the next 300 ms, but the video is gone, so no dip.
        for (shown in listOf(0f, 0.3f, 1f)) assertEquals(1f, immersivePosterAlpha(animatedCoverOnScreen = false, animationShown = shown))
    }
}
