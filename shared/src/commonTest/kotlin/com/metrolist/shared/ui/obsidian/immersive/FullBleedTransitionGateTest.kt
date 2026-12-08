// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): song-change transition.
package com.metrolist.shared.ui.obsidian.immersive

import com.metrolist.shared.settings.SongTransitionStyle
import com.metrolist.shared.ui.obsidian.ObsidianCaps
import com.metrolist.shared.ui.obsidian.ObsidianPrefs
import com.metrolist.shared.ui.obsidian.SongTransitionKind
import com.metrolist.shared.ui.obsidian.resolveObsidianStyle
import com.metrolist.shared.ui.obsidian.transition.ArtworkChangeSource
import com.metrolist.shared.ui.obsidian.transition.ArtworkDriver
import com.metrolist.shared.ui.obsidian.transition.SwipeArtworkMode
import com.metrolist.shared.ui.obsidian.transition.artworkTransitionEnabled
import com.metrolist.shared.ui.obsidian.transition.artworkTransitionSlotAvailable
import com.metrolist.shared.ui.obsidian.transition.selectArtworkDriver
import com.metrolist.shared.ui.obsidian.transition.swipeArtworkMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FullBleedTransitionGateTest {
    private fun slot(
        usesFullBleedArtwork: Boolean = true,
        hasArtwork: Boolean = true,
        isLandscape: Boolean = false,
        lyricsVisible: Boolean = false,
        showVideoSurface: Boolean = false,
        animatedCoverPresent: Boolean = false,
        usesCanvasThumbnail: Boolean = false,
        canvasTall: Boolean = false,
    ) = fullBleedTransitionSlotAvailable(
        usesFullBleedArtwork,
        hasArtwork,
        isLandscape,
        lyricsVisible,
        showVideoSurface,
        animatedCoverPresent,
        usesCanvasThumbnail,
        canvasTall,
    )

    @Test
    fun aStillCoverInThePortraitFullBleedLayerIsASlot() {
        assertTrue(slot())
    }

    @Test
    fun everyTermOfTheSlotCanTurnItOff() {
        assertFalse(slot(usesFullBleedArtwork = false))
        assertFalse(slot(hasArtwork = false))
        assertFalse(slot(isLandscape = true))
        assertFalse(slot(lyricsVisible = true))
        assertFalse(slot(showVideoSurface = true))
        assertFalse(slot(animatedCoverPresent = true))
        assertFalse(slot(usesCanvasThumbnail = true))
        assertFalse(slot(canvasTall = true))
    }

    @Test
    fun theCompactSlotIsStillTheComplementOfFullscreen() {
        // T5b's predicate is untouched: the compact card is never the full-bleed layer.
        assertTrue(artworkTransitionSlotAvailable(false, false, false, false, false))
        assertFalse(artworkTransitionSlotAvailable(false, true, false, false, false))
    }

    @Test
    fun hostingIsTrueForEitherSlotAndNeedsArtworkAndAnEnabledTransition() {
        assertTrue(artworkTransitionHostsArtwork(compactSlot = true, fullBleedSlot = false, hasArtwork = true, transitionEnabled = true))
        assertTrue(artworkTransitionHostsArtwork(compactSlot = false, fullBleedSlot = true, hasArtwork = true, transitionEnabled = true))
        assertFalse(artworkTransitionHostsArtwork(compactSlot = false, fullBleedSlot = false, hasArtwork = true, transitionEnabled = true))
        assertFalse(artworkTransitionHostsArtwork(compactSlot = true, fullBleedSlot = true, hasArtwork = false, transitionEnabled = true))
        assertFalse(artworkTransitionHostsArtwork(compactSlot = true, fullBleedSlot = true, hasArtwork = true, transitionEnabled = false))
    }

    @Test
    fun theTransitionRunsInBothSlotsForClassicAndSketchWaveOnly() {
        for (kind in SongTransitionKind.entries) {
            val expected = kind == SongTransitionKind.CLASSIC || kind == SongTransitionKind.SKETCH_WAVE
            assertEquals(expected, fullBleedTransitionRuns(kind, slotAvailable = true, enabled = true), "$kind")
        }
    }

    @Test
    fun noSlotOrADisabledTransitionNeverRuns() {
        for (kind in SongTransitionKind.entries) {
            assertFalse(fullBleedTransitionRuns(kind, slotAvailable = false, enabled = true), "$kind")
            assertFalse(fullBleedTransitionRuns(kind, slotAvailable = true, enabled = false), "$kind")
        }
    }

    @Test
    fun aSwipePlaysTheSameDriverAsAButtonSkipInTheFullBleedLayer() {
        // Revised Q1: swipes are not excluded. SWIPE shares the manual-skip driver, so the transition runs for it.
        assertEquals(ArtworkDriver.MANUAL_SKIP, selectArtworkDriver(ArtworkChangeSource.SWIPE, mixActive = false))
        assertEquals(
            selectArtworkDriver(ArtworkChangeSource.MANUAL, mixActive = false),
            selectArtworkDriver(ArtworkChangeSource.SWIPE, mixActive = false),
        )
        assertNotEquals(ArtworkDriver.NONE, selectArtworkDriver(ArtworkChangeSource.SWIPE, mixActive = true))
    }

    private data class Setup(
        val master: Boolean = true,
        val transition: SongTransitionStyle = SongTransitionStyle.AUTO,
        val motion: Boolean = true,
        val fullscreenStyle: Boolean = true,
        val animatedCoversOn: Boolean = true,
        val songHasAnimatedCover: Boolean = false,
    )

    private fun swipeModeFor(setup: Setup): SwipeArtworkMode {
        val style =
            resolveObsidianStyle(
                ObsidianPrefs(master = setup.master, transition = setup.transition),
                motionEnabled = setup.motion,
                caps = ObsidianCaps(),
            )
        // An animated cover is only drawn when the setting is on and the song has one.
        val animatedCoverPresent = setup.animatedCoversOn && setup.songHasAnimatedCover
        val compact =
            artworkTransitionSlotAvailable(
                showVideoSurface = false,
                usesFullscreenThumbnail = setup.fullscreenStyle,
                usesCanvasThumbnail = false,
                artworkBesideTitle = false,
                videoCollapsed = false,
            )
        val fullBleed = slot(usesFullBleedArtwork = setup.fullscreenStyle, animatedCoverPresent = animatedCoverPresent)
        return swipeArtworkMode(
            swipeEnabled = true,
            transition = style.transition,
            transitionHostsArtwork =
                artworkTransitionHostsArtwork(
                    compactSlot = compact,
                    fullBleedSlot = fullBleed,
                    hasArtwork = true,
                    transitionEnabled = artworkTransitionEnabled(contentActive = true, lyricsVisible = false),
                ),
        )
    }

    @Test
    fun theOwnersSetupTransitionsInsteadOfSlidingOnAStillSong() {
        // Master on, FULLSCREEN thumbnail, animated covers on, the song has no animated cover: swipe plays the transition.
        assertEquals(SwipeArtworkMode.TRANSITION, swipeModeFor(Setup()))
    }

    @Test
    fun theOwnersSetupKeepsTheSlideOnASongWithAnAnimatedCover() {
        assertEquals(SwipeArtworkMode.SLIDE, swipeModeFor(Setup(songHasAnimatedCover = true)))
        // The same song with animated covers switched off is a still cover again.
        assertEquals(SwipeArtworkMode.TRANSITION, swipeModeFor(Setup(songHasAnimatedCover = true, animatedCoversOn = false)))
    }

    @Test
    fun metrolistStyleAndMotionOffKeepTheSlideInFullscreen() {
        assertEquals(SwipeArtworkMode.SLIDE, swipeModeFor(Setup(master = false)))
        assertEquals(SwipeArtworkMode.SLIDE, swipeModeFor(Setup(motion = false)))
        assertEquals(SwipeArtworkMode.SLIDE, swipeModeFor(Setup(transition = SongTransitionStyle.METROLIST)))
    }

    @Test
    fun classicInFullscreenAlsoReplacesTheSlide() {
        assertEquals(SwipeArtworkMode.TRANSITION, swipeModeFor(Setup(master = false, transition = SongTransitionStyle.CLASSIC)))
        assertEquals(SwipeArtworkMode.TRANSITION, swipeModeFor(Setup(fullscreenStyle = false)))
    }

    @Test
    fun theCompactCardAndTheFullBleedLayerNeverHostAtTheSameTime() {
        // Both predicates see the same FULLSCREEN flag, so the render branch of the card and the layer cannot both draw.
        for (bits in 0 until 512) {
            fun flag(bit: Int) = bits and (1 shl bit) != 0
            val fullscreen = flag(0)
            val video = flag(1)
            val canvas = flag(2)
            val beside = flag(3)
            val collapsed = flag(4)
            val landscape = flag(5)
            val lyrics = flag(6)
            val animatedCover = flag(7)
            val tall = flag(8)
            val compact = artworkTransitionSlotAvailable(video, fullscreen, canvas, beside, collapsed)
            val fullBleed = slot(fullscreen, true, landscape, lyrics, video, animatedCover, canvas, tall)
            assertFalse(compact && fullBleed, "bits=$bits")
            val mode =
                swipeArtworkMode(
                    swipeEnabled = true,
                    transition = SongTransitionKind.SKETCH_WAVE,
                    transitionHostsArtwork = artworkTransitionHostsArtwork(compact, fullBleed, hasArtwork = true, transitionEnabled = true),
                )
            // The slide may only be off where one of the two layers draws the artwork.
            assertEquals(compact || fullBleed, mode == SwipeArtworkMode.TRANSITION, "bits=$bits")
        }
    }

    // region title colours follow the art on screen

    @Test
    fun theVisiblePaneDrivesTheTitleColours() {
        val gate = FullBleedContrastGate<String>()
        assertNull(gate.show("a"))
        assertEquals("light", gate.report("a", "light")?.contrast)
        assertEquals("light", gate.held)
    }

    @Test
    fun theIncomingPaneIsHeldUntilItIsRevealed() {
        val gate = FullBleedContrastGate<String>()
        gate.show("a")
        gate.report("a", "light")
        // The change starts: pane b measures its cover while a is still on screen.
        assertNull(gate.report("b", "dark"))
        assertEquals("light", gate.held)
        // Reveal: b's colours apply now.
        assertEquals("dark", gate.show("b")?.contrast)
        assertEquals("dark", gate.held)
    }

    @Test
    fun aMeasurementThatArrivesAfterTheRevealIsForwardedAtOnce() {
        val gate = FullBleedContrastGate<String>()
        gate.show("a")
        gate.report("a", "light")
        assertNull(gate.show("b"))
        assertEquals("light", gate.held)
        assertEquals("dark", gate.report("b", "dark")?.contrast)
    }

    @Test
    fun theOutgoingPaneCannotOverwriteTheRevealedColours() {
        val gate = FullBleedContrastGate<String>()
        gate.show("a")
        gate.report("a", "light")
        gate.report("b", "dark")
        gate.show("b")
        assertNull(gate.report("a", null))
        assertEquals("dark", gate.held)
    }

    @Test
    fun aRapidSkipBackToTheOutgoingArtReusesItsMeasurement() {
        val gate = FullBleedContrastGate<String>()
        gate.show("a")
        gate.report("a", "light")
        gate.report("b", "dark")
        assertEquals("light", gate.show("a")?.contrast)
    }

    @Test
    fun theGateForgetsOldUrlsSoItStaysSmall() {
        val gate = FullBleedContrastGate<String>()
        for (i in 0 until 10) gate.report("url$i", "c$i")
        assertNull(gate.show("url0"))
        assertEquals("c9", gate.show("url9")?.contrast)
    }

    // endregion
}
