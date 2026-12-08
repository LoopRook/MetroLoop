// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Immersive Player Mode state machine.
package com.metrolist.shared.ui.obsidian.immersive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ObsidianImmersiveStateTest {
    private fun onPlayback(
        playing: Boolean = false,
        buffering: Boolean = false,
        immersive: Boolean = true,
        canvasMode: Boolean = false,
        lyricsOpen: Boolean = false,
    ) = resolveArtworkExpansionOnPlaybackChange(playing, buffering, immersive, canvasMode, lyricsOpen)

    @Test
    fun playingExpandsAndPausedCollapses() {
        assertEquals(true, onPlayback(playing = true))
        assertEquals(false, onPlayback(playing = false))
    }

    @Test
    fun bufferingKeepsWhateverStateTheArtHas() {
        assertNull(onPlayback(playing = false, buffering = true))
    }

    @Test
    fun playingWinsOverBuffering() {
        assertEquals(true, onPlayback(playing = true, buffering = true))
    }

    @Test
    fun canvasModeAndLyricsLeaveTheFlagAlone() {
        for (playing in listOf(true, false)) {
            for (buffering in listOf(true, false)) {
                assertNull(onPlayback(playing, buffering, canvasMode = true))
                assertNull(onPlayback(playing, buffering, lyricsOpen = true))
                assertNull(onPlayback(playing, buffering, canvasMode = true, lyricsOpen = true))
            }
        }
    }

    @Test
    fun immersiveOffNeverExpands() {
        assertEquals(false, onPlayback(playing = true, immersive = false))
        assertEquals(false, onPlayback(playing = false, buffering = true, immersive = false))
        // The two overrides still come first.
        assertNull(onPlayback(playing = true, immersive = false, canvasMode = true))
        assertNull(onPlayback(playing = true, immersive = false, lyricsOpen = true))
    }

    @Test
    fun expandingIsImmediateAndAPauseCollapseWaits280Ms() {
        assertEquals(0L, artworkExpansionDelayMs(target = true, immersive = true))
        assertEquals(280L, artworkExpansionDelayMs(target = false, immersive = true))
        assertEquals(ARTWORK_PAUSE_COLLAPSE_DEBOUNCE_MS, artworkExpansionDelayMs(target = false, immersive = true))
    }

    @Test
    fun switchingImmersiveOffCollapsesAtOnce() {
        assertEquals(0L, artworkExpansionDelayMs(target = false, immersive = false))
    }

    @Test
    fun aNewSongExpandsOnlyIfItPlaysAndImmersiveIsOn() {
        assertTrue(artworkExpansionOnSongChange(playing = true, immersive = true, lyricsOpen = false, current = false))
        assertFalse(artworkExpansionOnSongChange(playing = false, immersive = true, lyricsOpen = false, current = true))
        assertFalse(artworkExpansionOnSongChange(playing = true, immersive = false, lyricsOpen = false, current = true))
    }

    @Test
    fun aNewSongKeepsTheFlagWhileTheLyricsAreOpen() {
        assertTrue(artworkExpansionOnSongChange(playing = false, immersive = true, lyricsOpen = true, current = true))
        assertFalse(artworkExpansionOnSongChange(playing = true, immersive = true, lyricsOpen = true, current = false))
    }

    @Test
    fun aTapFlipsTheFlagUnlessLyricsAreOpen() {
        assertEquals(true, artworkExpansionOnTap(expanded = false, lyricsOpen = false))
        assertEquals(false, artworkExpansionOnTap(expanded = true, lyricsOpen = false))
        assertNull(artworkExpansionOnTap(expanded = false, lyricsOpen = true))
        assertNull(artworkExpansionOnTap(expanded = true, lyricsOpen = true))
    }

    @Test
    fun theIdleTimerIs4Seconds() {
        assertEquals(4000L, autoExpandDelayMs())
        assertEquals(AUTO_EXPAND_DELAY_MS, 4000L)
    }

    private fun timer(
        playerVisible: Boolean = true,
        lyricsOpen: Boolean = false,
        overlayOpen: Boolean = false,
        crossfading: Boolean = false,
        expanded: Boolean = false,
        immersive: Boolean = true,
        movingCover: Boolean = false,
    ) = autoExpandTimerRuns(playerVisible, lyricsOpen, overlayOpen, crossfading, expanded, immersive, movingCover)

    @Test
    fun theTimerRunsOnlyForAVisibleCollapsedPlayerWithNothingInTheWay() {
        assertTrue(timer())
        assertFalse(timer(playerVisible = false))
        assertFalse(timer(lyricsOpen = true))
        assertFalse(timer(overlayOpen = true))
        assertFalse(timer(crossfading = true))
        assertFalse(timer(movingCover = true))
        assertFalse(timer(expanded = true))
        assertFalse(timer(immersive = false))
    }

    @Test
    fun theTimerDoesNotLookAtPlaybackSoAPausedIdlePlayerReExpands() {
        // As in the app the rule comes from: there is no "playing" input, so paused and playing behave the same.
        assertTrue(timer())
    }

    private fun hide(
        canvasMode: Boolean = false,
        controlsHidden: Boolean = false,
        derivedExpanded: Boolean = false,
        artworkExpanded: Boolean = false,
        lyricsOpen: Boolean = false,
        immersivePref: Boolean = true,
    ) = shouldHideStatusBar(canvasMode, controlsHidden, derivedExpanded, artworkExpanded, lyricsOpen, immersivePref)

    @Test
    fun lyricsNeverHideTheStatusBar() {
        for (bits in 0 until 32) {
            fun flag(bit: Int) = bits and (1 shl bit) != 0
            assertFalse(hide(flag(0), flag(1), flag(2), flag(3), lyricsOpen = true, immersivePref = flag(4)), "bits=$bits")
        }
    }

    @Test
    fun canvasModeHidesTheStatusBarExactlyWithTheControls() {
        assertTrue(hide(canvasMode = true, controlsHidden = true))
        assertFalse(hide(canvasMode = true, controlsHidden = false))
        // The expanded flag and the preference do not matter in canvas mode.
        assertTrue(hide(canvasMode = true, controlsHidden = true, artworkExpanded = false, immersivePref = false))
        assertFalse(hide(canvasMode = true, controlsHidden = false, artworkExpanded = true, immersivePref = true))
    }

    @Test
    fun otherwiseTheBarHidesWhenTheArtIsExpandedAndImmersiveIsOn() {
        assertTrue(hide(artworkExpanded = true))
        assertTrue(hide(derivedExpanded = true))
        assertFalse(hide())
        assertFalse(hide(artworkExpanded = true, immersivePref = false))
        assertFalse(hide(derivedExpanded = true, immersivePref = false))
        // The controls flag only matters in canvas mode.
        assertTrue(hide(artworkExpanded = true, controlsHidden = true))
        assertFalse(hide(controlsHidden = true))
    }

    @Test
    fun aTapDuringThePauseDebounceWinsOverTheLateCollapse() {
        // Scheduled with no taps, nothing happened, and the flag still differs from the target: apply.
        assertTrue(shouldApplyPendingExpansion(target = false, current = true, tapsWhenScheduled = 3, tapsNow = 3))
        // A tap came in while it waited: the late write is dropped, whichever way the tap went.
        assertFalse(shouldApplyPendingExpansion(target = false, current = true, tapsWhenScheduled = 3, tapsNow = 4))
        assertFalse(shouldApplyPendingExpansion(target = false, current = false, tapsWhenScheduled = 3, tapsNow = 4))
        // Nothing to do when the flag already has the target value.
        assertFalse(shouldApplyPendingExpansion(target = true, current = true, tapsWhenScheduled = 0, tapsNow = 0))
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
        // Playback never expands it, the idle timer never arms, and tapping is left to the animation.
        assertNull(onPlayback(playing = true, canvasMode = moving))
        assertNull(onPlayback(playing = false, canvasMode = moving))
        assertFalse(timer(movingCover = moving))
    }
}
