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
import com.metrolist.shared.ui.obsidian.transition.incomingPaneWasShown
import com.metrolist.shared.ui.obsidian.transition.restartOutgoingSlot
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
        changeInvolvesVideoCover: Boolean = false,
    ) = fullBleedTransitionSlotAvailable(
        usesFullBleedArtwork,
        hasArtwork,
        isLandscape,
        lyricsVisible,
        showVideoSurface,
        animatedCoverPresent,
        usesCanvasThumbnail,
        canvasTall,
        changeInvolvesVideoCover,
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
        assertFalse(slot(changeInvolvesVideoCover = true))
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

    // region video and still covers (spec 5.2 item 3)

    private fun step(
        previous: VideoCoverChange,
        song: String?,
        video: Boolean,
        holdElapsed: Boolean = false,
    ) = nextVideoCoverChange(previous, song, video, holdElapsed)

    /** A song that has been playing for a while: its own state is settled and any hold has elapsed. */
    private fun settled(
        song: String,
        video: Boolean,
    ): VideoCoverChange {
        val first = step(VideoCoverChange(), song, video)
        return step(first, song, video, holdElapsed = true)
    }

    @Test
    fun stillToStillRunsTheTransition() {
        val change = step(settled("a", video = false), "b", video = false)
        assertFalse(change.involvesVideo)
        assertTrue(slot(changeInvolvesVideoCover = change.involvesVideo))
    }

    @Test
    fun stillToVideoClosesTheSlotFromTheFirstFrameOfTheChange() {
        val change = step(settled("a", video = false), "b", video = true)
        // The song on screen is still the still song A at this frame, so only the playing song can say so.
        assertTrue(change.involvesVideo)
        assertFalse(slot(changeInvolvesVideoCover = change.involvesVideo))
        // It stays closed while B plays, so the host is never mounted and never aborted.
        assertTrue(step(change, "b", video = true, holdElapsed = true).involvesVideo)
    }

    @Test
    fun videoToStillKeepsTheCoverFadeUntilTheHoldHasElapsed() {
        val change = step(settled("a", video = true), "b", video = false)
        assertTrue(change.involvesVideo)
        // The displayed song flips to the still B: the slot's own terms are open, only the change keeps it closed.
        assertFalse(slot(changeInvolvesVideoCover = change.involvesVideo))
        // Rendering the same frame again does not release the hold early.
        assertTrue(step(change, "b", video = false).involvesVideo)
        // Once Metrolist's fade is over the slot opens, before the next change, so the host is mounted for it.
        val released = step(change, "b", video = false, holdElapsed = true)
        assertFalse(released.involvesVideo)
        assertTrue(slot(changeInvolvesVideoCover = released.involvesVideo))
    }

    @Test
    fun videoToVideoNeverOpensTheSlot() {
        val change = step(settled("a", video = true), "b", video = true)
        assertTrue(change.involvesVideo)
        assertTrue(step(change, "b", video = true, holdElapsed = true).involvesVideo)
    }

    @Test
    fun aSkipInsideTheHoldCarriesItAndStartsANewGeneration() {
        val first = step(settled("a", video = true), "b", video = false)
        val second = step(first, "c", video = false)
        assertNotEquals(first.generation, second.generation)
        // Metrolist's fade from A is still on screen, so the host does not mount mid-fade for the change to C.
        assertTrue(second.involvesVideo)
        assertFalse(step(second, "c", video = false, holdElapsed = true).involvesVideo)
    }

    @Test
    fun aSkipAfterTheHoldRunsTheTransitionAgain() {
        val released = step(step(settled("a", video = true), "b", video = false), "b", video = false, holdElapsed = true)
        assertFalse(step(released, "c", video = false).involvesVideo)
    }

    @Test
    fun theHoldOutlastsMetrolistsFiveHundredMillisecondCoverFade() {
        assertTrue(VIDEO_COVER_FADE_HOLD_MS > 500)
    }

    @Test
    fun theFirstSongOfASessionIsJudgedOnItsOwnCover() {
        assertFalse(step(VideoCoverChange(), "a", video = false).involvesVideo)
        assertTrue(step(VideoCoverChange(), "a", video = true).involvesVideo)
    }

    @Test
    fun aVideoThatResolvesLaterOnTheSameSongClosesTheSlot() {
        val still = settled("a", video = false)
        assertTrue(step(still, "a", video = true).involvesVideo)
    }

    // endregion

    @Test
    fun theRenderBranchAndTheSwipeGateAgreeForEveryEnabledInput() {
        for (enabled in listOf(true, false)) {
            for (slotOpen in listOf(true, false)) {
                for (kind in SongTransitionKind.entries) {
                    val runs = fullBleedTransitionRuns(kind, slotOpen, enabled)
                    val hosts = artworkTransitionHostsArtwork(false, slotOpen, hasArtwork = true, transitionEnabled = enabled)
                    // Whenever the style plays on a swipe, hosting the artwork and running the transition are one answer.
                    if (kind == SongTransitionKind.CLASSIC || kind == SongTransitionKind.SKETCH_WAVE) {
                        assertEquals(hosts, runs, "$kind $slotOpen $enabled")
                    }
                    if (runs) assertTrue(hosts)
                }
            }
        }
    }

    @Test
    fun onlyThePaneOnScreenAndThePaneOfTheCurrentSongMeasureTheContrast() {
        assertTrue(fullBleedPaneMeasuresContrast(paneUrl = "b", songUrl = "b", visibleUrl = "a"))
        assertTrue(fullBleedPaneMeasuresContrast(paneUrl = "a", songUrl = "b", visibleUrl = "a"))
        assertFalse(fullBleedPaneMeasuresContrast(paneUrl = "a", songUrl = "b", visibleUrl = "b"))
        assertFalse(fullBleedPaneMeasuresContrast(paneUrl = "a", songUrl = "b", visibleUrl = null))
    }

    @Test
    fun aSkipWhileTheIncomingArtIsStillLoadingKeepsThePaneThatWasOnScreenAsOutgoing() {
        // Running session: out 0, in 1. The incoming art has not arrived, so slot 1 was never shown with a picture.
        assertEquals(0, restartOutgoingSlot(runningIncoming = 1, runningOutgoing = 0, shown = 0, incomingShown = false))
        assertEquals(1, restartOutgoingSlot(runningIncoming = 1, runningOutgoing = 0, shown = 0, incomingShown = true))
        assertEquals(1, restartOutgoingSlot(runningIncoming = 0, runningOutgoing = 1, shown = 1, incomingShown = false))
        assertEquals(0, restartOutgoingSlot(runningIncoming = null, runningOutgoing = null, shown = 0, incomingShown = true))
    }

    @Test
    fun aPaneCountsAsShownOnlyAfterTheRevealEvenIfItsArtLoadedEarly() {
        // A cached cover is ready at the change frame, but the reveal is at 1220 ms: before it the pane was never seen.
        assertFalse(incomingPaneWasShown(wallMs = 50, incomingReady = true))
        assertFalse(incomingPaneWasShown(wallMs = 1219, incomingReady = true))
        assertTrue(incomingPaneWasShown(wallMs = 1220, incomingReady = true))
        // After the reveal it still needs its art.
        assertFalse(incomingPaneWasShown(wallMs = 1500, incomingReady = false))
    }

    @Test
    fun theHoldReleasesEvenIfTheNewCoverNeverLoads() {
        // Shown: the fade hold only.
        assertEquals(VIDEO_COVER_FADE_HOLD_MS, videoCoverHoldDelayMs(displayedIsPlaying = true, msSinceChange = 0))
        assertEquals(VIDEO_COVER_FADE_HOLD_MS, videoCoverHoldDelayMs(displayedIsPlaying = true, msSinceChange = 10_000))
        // Never shown: bounded by the maximum wait plus the hold, however long it has already waited.
        assertEquals(VIDEO_COVER_HOLD_MAX_WAIT_MS + VIDEO_COVER_FADE_HOLD_MS, videoCoverHoldDelayMs(false, 0))
        assertEquals(VIDEO_COVER_FADE_HOLD_MS + 100, videoCoverHoldDelayMs(false, VIDEO_COVER_HOLD_MAX_WAIT_MS - 100))
        assertEquals(VIDEO_COVER_FADE_HOLD_MS, videoCoverHoldDelayMs(false, 60_000))
        // So a hold whose cover never loads is always released: elapsed after that delay, the next song is judged on its own.
        val held = step(settled("a", video = true), "b", video = false)
        assertTrue(held.involvesVideo)
        assertFalse(step(held, "b", video = false, holdElapsed = true).involvesVideo)
    }

    // region the Immersive expanded layer is a full-bleed layer too (it is the owner's default path)

    /** What PlayerScreen computes for the expanded layer: the same slot and the same run gate as the stock layer. */
    private fun immersiveRuns(
        change: VideoCoverChange,
        displayedMoving: Boolean,
        playingMoving: Boolean = change.songHasVideo,
        enabled: Boolean = true,
        transition: SongTransitionKind = SongTransitionKind.SKETCH_WAVE,
    ): Boolean {
        val moving =
            movingCoverShown(
                canvasThumbnailShown = false,
                animatedCoverRendered = false,
                displayedSongHasMovingCover = displayedMoving,
                playingSongHasMovingCover = playingMoving,
                changeInvolvesMovingCover = change.involvesVideo,
            )
        val open =
            slot(
                usesFullBleedArtwork = fullBleedLayerPresent(usesFullscreenThumbnail = false, immersiveCapable = true),
                animatedCoverPresent = moving,
                changeInvolvesVideoCover = change.involvesVideo,
            )
        return fullBleedTransitionRuns(transition, open, enabled)
    }

    @Test
    fun theLayerPresenceIsEitherTheStockFullscreenLayerOrImmersive() {
        assertFalse(fullBleedLayerPresent(usesFullscreenThumbnail = false, immersiveCapable = false))
        assertTrue(fullBleedLayerPresent(usesFullscreenThumbnail = true, immersiveCapable = false))
        assertTrue(fullBleedLayerPresent(usesFullscreenThumbnail = false, immersiveCapable = true))
    }

    @Test
    fun immersiveStillToStillRunsTheTransition() {
        val change = step(settled("a", video = false), "b", video = false)
        assertTrue(immersiveRuns(change, displayedMoving = false))
    }

    @Test
    fun immersiveStillToVideoNeverMountsASessionAndSoNeverAbortsOne() {
        val change = step(settled("a", video = false), "b", video = true)
        // The displayed song is still the still A at the first frame; the playing song is what closes it.
        assertFalse(immersiveRuns(change, displayedMoving = false))
        assertFalse(immersiveRuns(step(change, "b", video = true, holdElapsed = true), displayedMoving = true))
    }

    @Test
    fun immersiveVideoToStillKeepsTheCoverFadeThenReopensBeforeTheNextChange() {
        val change = step(settled("a", video = true), "b", video = false)
        // Displayed is still the video A, then flips to the still B: closed both times.
        assertFalse(immersiveRuns(change, displayedMoving = true))
        assertFalse(immersiveRuns(change, displayedMoving = false))
        // After the hold the layer is hosted again, in time for the next change.
        val released = step(change, "b", video = false, holdElapsed = true)
        assertTrue(immersiveRuns(released, displayedMoving = false))
    }

    @Test
    fun immersiveVideoToVideoStaysOnMetrolistsFade() {
        val change = step(settled("a", video = true), "b", video = true)
        assertFalse(immersiveRuns(change, displayedMoving = true))
    }

    @Test
    fun anAnimatedCoverNeverRunsASketchEvenWhenItIsNotACanvasThumbnail() {
        // Apple animated cover: usesCanvasThumbnail is false, but it is a moving cover, so the slot is closed.
        val steady = settled("a", video = true)
        assertFalse(immersiveRuns(steady, displayedMoving = true))
        assertFalse(immersiveRuns(steady, displayedMoving = false, playingMoving = true))
    }

    @Test
    fun immersiveAndTheSwipeGateAgreeOnTheRealInputsAcrossTheFourChanges() {
        val a = settled("a", video = false)
        val v = settled("a", video = true)
        // Each change with the song it plays into, as plain facts, so the expectation is not derived from the code under test.
        val cases =
            listOf(
                Triple(step(a, "b", video = false), false, "still to still"),
                Triple(step(a, "b", video = true), true, "still to video"),
                Triple(step(v, "b", video = false), false, "video to still"),
                Triple(step(v, "b", video = true), true, "video to video"),
            )
        for ((change, incomingVideo, name) in cases) {
            val outgoingVideo = name.startsWith("video")
            for (displayedMoving in listOf(true, false)) {
                for (enabled in listOf(true, false)) {
                    for (kind in SongTransitionKind.entries) {
                        // The truth, from the rules of spec 5.2: no video on either side, nothing moving on screen, enabled,
                        // and a style that plays on a swipe.
                        val expected =
                            !incomingVideo && !outgoingVideo && !displayedMoving && enabled &&
                                (kind == SongTransitionKind.CLASSIC || kind == SongTransitionKind.SKETCH_WAVE)
                        val moving =
                            movingCoverShown(
                                canvasThumbnailShown = false,
                                animatedCoverRendered = false,
                                displayedSongHasMovingCover = displayedMoving,
                                playingSongHasMovingCover = incomingVideo,
                                changeInvolvesMovingCover = change.involvesVideo,
                            )
                        val open =
                            slot(
                                usesFullBleedArtwork = fullBleedLayerPresent(false, true),
                                animatedCoverPresent = moving,
                                changeInvolvesVideoCover = change.involvesVideo,
                            )
                        // The layer runs the transition, and the swipe gate turns the slide off, for exactly that case.
                        val label = "$name $displayedMoving $enabled $kind"
                        assertEquals(expected, fullBleedTransitionRuns(kind, open, enabled), "layer $label")
                        val swipe = swipeArtworkMode(true, kind, artworkTransitionHostsArtwork(false, open, true, enabled))
                        assertEquals(expected, swipe == SwipeArtworkMode.TRANSITION, "swipe $label")
                    }
                }
            }
        }
    }

    @Test
    fun withImmersiveTheCardKeepsItsSlotButNeverRunsATransitionOrCountsAsHostingOne() {
        // The card's render slot does not look at the cover kind at all: it is the pre-T14 slot, so the layout is unchanged.
        val slot = artworkTransitionSlotAvailable(false, false, false, false, false)
        assertTrue(slot)
        for (immersive in listOf(true, false)) {
            // Immersive off: exactly as before. Immersive on: the full-bleed layer runs the one transition, never the card.
            assertEquals(!immersive, immersiveCardTransitionActive(immersive), "active $immersive")
            assertEquals(slot && !immersive, swipeCompactSlot(slot, immersive), "swipe $immersive")
        }
    }

    @Test
    fun theSlideIsNeverOnWithImmersiveAndOtherwiseIsTheOldRule() {
        for (mode in SwipeArtworkMode.entries) {
            assertFalse(artworkSlideEnabled(mode, immersiveCapable = true), "immersive $mode")
            // Immersive off: the slide is on except where the transition replaces it (the pre-T14 expression).
            assertEquals(mode != SwipeArtworkMode.TRANSITION, artworkSlideEnabled(mode, immersiveCapable = false), "off $mode")
        }
    }

    @Test
    fun aSwipeOnAMovingCoverInImmersiveChangesTheSongWithoutASlideOrATransition() {
        // An Apple animated cover on screen, the owner's setup with Sketch Wave: the full-bleed slot is closed, the card hosts
        // nothing, so no transition hosts the art and the mode is the slide, which Immersive then turns off.
        val open = slot(usesFullBleedArtwork = fullBleedLayerPresent(false, true), animatedCoverPresent = true)
        assertFalse(open)
        val mode =
            swipeArtworkMode(
                true,
                SongTransitionKind.SKETCH_WAVE,
                artworkTransitionHostsArtwork(swipeCompactSlot(true, true), open, true, true),
            )
        assertEquals(SwipeArtworkMode.SLIDE, mode)
        assertFalse(artworkSlideEnabled(mode, immersiveCapable = true))
        // No transition runs over it either.
        assertFalse(fullBleedTransitionRuns(SongTransitionKind.SKETCH_WAVE, open, enabled = true))
    }

    @Test
    fun aSwipeOnAStillCoverInImmersiveStillPlaysTheLayersTransitionWithoutASlide() {
        val open = slot(usesFullBleedArtwork = fullBleedLayerPresent(false, true))
        assertTrue(open)
        val mode =
            swipeArtworkMode(
                true,
                SongTransitionKind.SKETCH_WAVE,
                artworkTransitionHostsArtwork(swipeCompactSlot(true, true), open, true, true),
            )
        assertEquals(SwipeArtworkMode.TRANSITION, mode)
        assertFalse(artworkSlideEnabled(mode, immersiveCapable = true))
    }

    @Test
    fun someArtworkHostIsAlwaysRenderedInEveryMovingAndStillState() {
        // The hosts the Immersive player can draw artwork with: the canvas backdrop (a canvas thumbnail on screen) and the
        // full-bleed layer, which is mounted whenever the art is shown and draws the still, with an animated cover over it.
        // The lyrics view is the only state that hides the layer, and it draws its own background.
        for (canvasThumbnail in listOf(true, false)) {
            for (displayedMoving in listOf(true, false)) {
                for (lyricsOpen in listOf(true, false)) {
                    val layerMounted = immersiveArtShown(immersive = true, lyricsOpen = lyricsOpen)
                    // displayedMoving no longer decides it: the layer draws the poster for a moving cover too.
                    assertTrue(layerMounted || canvasThumbnail || lyricsOpen, "$canvasThumbnail $displayedMoving $lyricsOpen")
                }
            }
        }
    }

    // endregion
}
