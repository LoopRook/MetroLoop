/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T31: when the player shows a lyrics style's own full-screen backdrop, and the recorded numbers of how it opens. Everything not
 * listed as drawing (the Metrolist and Fluid styles, closed lyrics, landscape, tablets, the fullscreen sheet, unsynced or loading
 * lyrics, desktop) keeps the player's own background and scrim.
 */

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.MetroLoopLyricsStyle.FLUID
import com.metrolist.shared.settings.MetroLoopLyricsStyle.KINETIC
import com.metrolist.shared.settings.MetroLoopLyricsStyle.METROLIST
import com.metrolist.shared.settings.MetroLoopLyricsStyle.TIMELINE
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.KineticViewSpec
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.kineticEdgeShadows
import com.metrolist.shared.ui.metroloop.lyrics.timeline.LyricsBackdropSignal
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsBackdropGateTest {
    private val ready = MetroLoopLyricsStyle.entries.toSet()
    private val phonePortrait = isLyricsPhonePortraitHost(isTv = false, smallestWidthDp = 411f, isPortrait = true)

    private val syncedLyrics = listOf(LyricsEntry(time = 0, text = "a"), LyricsEntry(time = 4000, text = "b"))
    private val unsyncedLyrics = listOf(LyricsEntry(time = 0, text = "a"), LyricsEntry(time = 0, text = "b"))

    /**
     * The whole decision as the player makes it: the view asks when the lyrics are open and its style really draws here
     * (`isLyricsVisible && lyricsOwnsBackdropNow(...)`, in KineticLyricsView and TimelineLyricsView, here with the style passed in
     * instead of read from the settings), then the player picks the backdrop. Live Background is not an input: the same backdrop
     * shows with it on or off.
     */
    private fun backdrop(
        style: MetroLoopLyricsStyle,
        lyricsOpen: Boolean = true,
        host: Boolean = phonePortrait,
        synced: Boolean = true,
        loading: Boolean = false,
        desktop: Boolean = false,
        held: MetroLoopLyricsStyle? = null,
        betweenSongs: Boolean = false,
        layerOnScreen: Boolean = true,
    ): MetroLoopLyricsStyle? {
        val lyrics = if (synced) syncedLyrics else unsyncedLyrics
        val requested = style.takeIf { lyricsOpen && lyricsOwnsBackdropNow(style, ready, host, lyrics, loading) }
        return lyricsBackdropTarget(requested, held, lyricsOpen, betweenSongs, desktop, layerOnScreen)
    }

    @Test
    fun kineticAndTimelineDrawingWithTheLyricsOpenGetTheirBackdrop() {
        assertEquals(KINETIC, backdrop(KINETIC))
        assertEquals(TIMELINE, backdrop(TIMELINE))
    }

    @Test
    fun theMetrolistAndFluidStylesKeepThePlayersBackground() {
        assertNull(backdrop(METROLIST))
        assertNull(backdrop(FLUID))
    }

    @Test
    fun closedLyricsKeepThePlayersBackground() {
        for (style in MetroLoopLyricsStyle.entries) assertNull(backdrop(style, lyricsOpen = false), style.name)
        // Even a style still holding its request, or one held across a song change, gives way the moment the lyrics close.
        assertNull(lyricsBackdropTarget(KINETIC, KINETIC, lyricsOpen = false, betweenSongs = true, isDesktop = false))
    }

    @Test
    fun landscapeTabletsAndTheFullscreenSheetKeepThePlayersBackground() {
        val landscape = isLyricsPhonePortraitHost(isTv = false, smallestWidthDp = 411f, isPortrait = false)
        val tablet = isLyricsPhonePortraitHost(isTv = false, smallestWidthDp = 800f, isPortrait = true)
        val tv = isLyricsPhonePortraitHost(isTv = true, smallestWidthDp = 411f, isPortrait = true)
        for (style in listOf(KINETIC, TIMELINE)) {
            assertNull(backdrop(style, host = landscape), "landscape ${style.name}")
            assertNull(backdrop(style, host = tablet), "tablet ${style.name}")
            assertNull(backdrop(style, host = tv), "tv ${style.name}")
            // The fullscreen sheet draws its lyrics through a call that never says it is the portrait phone host.
            assertNull(backdrop(style, host = false), "fullscreen sheet ${style.name}")
        }
        // And the player's backdrop layer is not composed there (nor in picture-in-picture): even a held request shows nothing.
        assertNull(lyricsBackdropTarget(KINETIC, KINETIC, lyricsOpen = true, betweenSongs = true, isDesktop = false, layerOnScreen = false))
    }

    @Test
    fun unsyncedOrLoadingLyricsKeepThePlayersBackground() {
        for (style in listOf(KINETIC, TIMELINE)) {
            assertNull(backdrop(style, synced = false), "unsynced ${style.name}")
            assertNull(backdrop(style, loading = true), "loading ${style.name}")
            // Opening the lyrics on a song that is still loading holds nothing: there was no backdrop before.
            assertNull(backdrop(style, loading = true, betweenSongs = true), "first open while loading ${style.name}")
        }
    }

    @Test
    fun desktopKeepsItsPlayerAsItWas() {
        for (style in MetroLoopLyricsStyle.entries) assertNull(backdrop(style, desktop = true), style.name)
        assertNull(lyricsBackdropTarget(KINETIC, KINETIC, lyricsOpen = true, betweenSongs = true, isDesktop = true))
    }

    @Test
    fun aSongChangeKeepsTheBackdropUntilTheNewLyricsAreIn() {
        // Between the songs the view steps aside (no lyrics yet, then loading): the backdrop on screen stays, no mesh flashes.
        assertEquals(KINETIC, backdrop(KINETIC, synced = false, held = KINETIC, betweenSongs = true))
        assertEquals(TIMELINE, backdrop(TIMELINE, loading = true, held = TIMELINE, betweenSongs = true))
        // The new song's lyrics are synced: the view asks again and it simply stays.
        assertEquals(KINETIC, backdrop(KINETIC, held = KINETIC, betweenSongs = false))
        // They are unsynced or missing: once they are in (or the short gap is over), the player's own background returns.
        assertNull(backdrop(KINETIC, synced = false, held = KINETIC, betweenSongs = false))
    }

    @Test
    fun theSongGapIsLoadingOrABriefEmptySpell() {
        assertTrue(lyricsBetweenSongs(lyricsEmpty = true, lyricsLoading = false, gapHoldOver = false))
        assertTrue(lyricsBetweenSongs(lyricsEmpty = false, lyricsLoading = true, gapHoldOver = true))
        // No lyrics found: the gap is over, nothing is on its way.
        assertFalse(lyricsBetweenSongs(lyricsEmpty = true, lyricsLoading = false, gapHoldOver = true))
        assertFalse(lyricsBetweenSongs(lyricsEmpty = false, lyricsLoading = false, gapHoldOver = false))
    }

    @Test
    fun switchingTheStyleWithTheLyricsOpenMovesToTheNewOne() {
        assertEquals(TIMELINE, backdrop(TIMELINE, held = KINETIC))
        assertEquals(KINETIC, backdrop(KINETIC, held = TIMELINE))
        // To a style without its own backdrop: back to the player's.
        assertNull(backdrop(FLUID, held = KINETIC))
        assertNull(backdrop(METROLIST, held = TIMELINE))
    }

    @Test
    fun theBackgroundAndScrimStepAsideOnlyOnceTheBackdropCoversThePlayer() {
        assertFalse(lyricsBackdropCovers(null, null, 1f))
        // Kinetic is opaque from 48% of the open progress, Timeline (its base follows the open progress) only at the end.
        assertFalse(lyricsBackdropCovers(KINETIC, KINETIC, 0.47f))
        assertTrue(lyricsBackdropCovers(KINETIC, KINETIC, 0.48f))
        assertFalse(lyricsBackdropCovers(TIMELINE, TIMELINE, 0.99f))
        assertTrue(lyricsBackdropCovers(TIMELINE, TIMELINE, 1.003f)) // the spring's small overshoot still covers
        // On the way out the mesh and scrim come back at once, while the backdrop is still opaque over them.
        assertFalse(lyricsBackdropCovers(null, KINETIC, 1f))
        // While another style's backdrop crossfades in, the old one is kept under it; covering waits for the new one.
        assertFalse(lyricsBackdropCovers(TIMELINE, KINETIC, 1f))
    }

    // ---- the recorded open progress -------------------------------------------------------------------------------------
    // KV = research/obsidian-decomp/jadx/sources/com/varun/obsidian/features/player/lyrics/kinetic/KineticLyricsViewKt.java
    // TV = .../lyrics/timeline/TimelineLyricsViewKt.java

    @Test
    fun recordedOpenNumbers() {
        assertEquals(0.88f, LyricsBackdropSpec.OPEN_DAMPING, "plan 1.5: lyrics_anim_progress spring(0.88, 235) for Kinetic and Timeline")
        assertEquals(235f, LyricsBackdropSpec.OPEN_STIFFNESS, "plan 1.5")
        assertEquals(0.48f, LyricsBackdropSpec.KINETIC_OPEN_FULL, "KV:474 backdrop alpha clamp(open / 0.48)")
        assertEquals(0.52f, LyricsBackdropSpec.KINETIC_DISC_FROM, "KV:6657 disc alpha clamp((open - 0.52) / 0.26)")
        assertEquals(0.26f, LyricsBackdropSpec.KINETIC_DISC_SPAN, "KV:6657")
        assertEquals(0.15f, LyricsBackdropSpec.KINETIC_WASH_MIN, "KV:429-430 wash centre clamped to 0.15..0.85")
        assertEquals(0.85f, LyricsBackdropSpec.KINETIC_WASH_MAX, "KV:429-430")
        assertEquals(0.004f, LyricsBackdropSpec.TIMELINE_WASH_MIN_OPEN, "TV:6994 no wash at or below 0.004")
        assertEquals(64f, KineticViewSpec.EDGE_SHADOW_TOP_DP, "KV:8075 top edge box 64 dp + top clearance")
        assertEquals(76f, KineticViewSpec.EDGE_SHADOW_BOTTOM_DP, "KV:8076 bottom edge box 76 dp + bottom clearance")
        assertEquals(0.86f, KineticViewSpec.EDGE_SHADOW_SOFT_ALPHA, "KV:8106-8107 black at 0.86")
    }

    @Test
    fun kineticFadesItsBackdropInByHalfwayAndItsDiscAfter() {
        assertEquals(0f, kineticBackdropAlpha(0f))
        assertEquals(0.5f, kineticBackdropAlpha(0.24f), 1e-5f)
        assertEquals(1f, kineticBackdropAlpha(0.48f))
        assertEquals(1f, kineticBackdropAlpha(1.01f))
        assertEquals(0f, kineticDiscOpenAlpha(0.52f))
        assertEquals(0.5f, kineticDiscOpenAlpha(0.65f), 1e-5f)
        assertEquals(1f, kineticDiscOpenAlpha(0.78f), 1e-5f)
        assertEquals(1f, kineticDiscOpenAlpha(1f))
    }

    @Test
    fun kineticsWashCentreStaysInsideTheMiddleOfTheWindow() {
        assertEquals(0.5f, kineticWashCentreFraction(180f, 360f))
        assertEquals(402f / 800f, kineticWashCentreFraction(402f, 800f), 1e-5f)
        assertEquals(0.15f, kineticWashCentreFraction(40f, 800f))
        assertEquals(0.85f, kineticWashCentreFraction(790f, 800f))
    }

    @Test
    fun kineticsSystemBarEdgesFollowTheInsets() {
        // A phone: 24 dp status bar, 24 dp navigation bar, 112 / 108 dp clearances.
        val edges = kineticEdgeShadows(statusTopDp = 24f, navBottomDp = 24f, topClearanceDp = 112f, bottomClearanceDp = 108f)
        assertEquals(176f, edges.topHeightDp)
        assertEquals(0.14f, edges.topSolidEnd, 1e-5f) // 24 / 176 is under the 0.14 floor
        assertEquals(0.72f * 112f / 176f, edges.topSoftEnd, 1e-5f)
        assertEquals(184f, edges.bottomHeightDp)
        assertEquals(1f - 24f / 184f, edges.bottomSolidStart, 1e-5f)
        assertEquals(1f - 0.78f * 108f / 184f, edges.bottomSoftStart, 1e-5f)
        // No insets: the floors and ceilings hold the order (solid, then soft, then clear).
        val none = kineticEdgeShadows(0f, 0f, 0f, 0f)
        assertEquals(0.14f, none.topSolidEnd)
        assertEquals(0.22f, none.topSoftEnd, 1e-5f)
        assertEquals(0.9f, none.bottomSolidStart)
        assertEquals(0.82f, none.bottomSoftStart, 1e-5f)
    }

    // ---- review fixes --------------------------------------------------------------------------------------------------------

    @AfterTest
    fun forgetTheGlobalState() {
        LyricsBackdrop.resetForTest()
        LyricsBackdropSignal.resetForTest()
    }

    /**
     * The player's text colour as PlayerScreen picks it: white while [lyricsBackdropLightContent], else what its own rule chose. On
     * a light app theme with the Solid background that rule picks the theme's dark `onSurface`.
     */
    private fun textColour(
        drawn: MetroLoopLyricsStyle?,
        open: Float,
        themed: Color = lightThemeOnSurface,
    ): Color = if (lyricsBackdropLightContent(drawn, open)) Color.White else themed

    private val lightThemeOnSurface = Color(0xFF1C1B1F)

    /** PlayerScreen: dark status bar icons when the text is dark (`luminance < 0.5`). */
    private fun darkStatusIcons(text: Color) = text.luminance() < 0.5f

    /** Theme.kt: `isAppearanceLightNavigationBars = !darkTheme && !backdropLight` (light app theme here). */
    private fun darkNavIcons(
        drawn: MetroLoopLyricsStyle?,
        open: Float,
    ) = !lyricsBackdropLightContent(drawn, open)

    @Test
    fun onALightThemeTheContentStaysLightUntilTheKineticBackdropHasFadedEnough() {
        // Closing: the target is gone at once but the backdrop fades on its spring; the text follows the backdrop, not the target.
        for (open in listOf(1f, 0.8f, 0.48f, 0.3f, 0.24f)) {
            assertEquals(Color.White, textColour(KINETIC, open), "open $open")
            assertFalse(darkStatusIcons(textColour(KINETIC, open)), "status bar at $open")
            assertFalse(darkNavIcons(KINETIC, open), "navigation bar at $open")
        }
        // Below half opacity (open < 0.24, as Kinetic is fully drawn at 0.48) the theme's dark colours are readable again.
        for (open in listOf(0.2f, 0.1f, 0f)) {
            assertEquals(lightThemeOnSurface, textColour(KINETIC, open), "open $open")
            assertTrue(darkStatusIcons(textColour(KINETIC, open)), "status bar at $open")
            assertTrue(darkNavIcons(KINETIC, open), "navigation bar at $open")
        }
        // Once the fade has finished nothing is drawn, and the theme has its own colours back.
        assertTrue(darkNavIcons(null, 0f))
        assertEquals(lightThemeOnSurface, textColour(null, 1f))
    }

    @Test
    fun onALightThemeTimelineTurnsTheContentLightHalfWay() {
        assertEquals(lightThemeOnSurface, textColour(TIMELINE, 0.4f)) // opening: the backdrop is still mostly see-through
        assertEquals(Color.White, textColour(TIMELINE, 0.5f))
        assertEquals(Color.White, textColour(TIMELINE, 1f))
        assertEquals(lightThemeOnSurface, textColour(TIMELINE, 0.49f)) // closing: dark again once it is mostly gone
    }

    @Test
    fun theLightStateOfTheGlobalBackdropFollowsWhatIsDrawn() {
        LyricsBackdrop.target = null
        LyricsBackdrop.drawn = KINETIC
        LyricsBackdrop.open = 1f
        assertTrue(LyricsBackdrop.lightContent) // closing has begun (no target) but the backdrop is still on screen
        assertTrue(metroLoopLyricsBackdropLightSystemBars())
        LyricsBackdrop.open = 0.1f
        assertFalse(LyricsBackdrop.lightContent)
    }

    @Test
    fun aPlayerThatLeavesForgetsItsBackdrop() {
        LyricsBackdrop.target = KINETIC
        LyricsBackdrop.drawn = KINETIC
        LyricsBackdrop.open = 1f
        LyricsBackdrop.kineticDiscCenterYDp = 402f
        LyricsBackdrop.resetForPlayer()
        assertNull(LyricsBackdrop.drawn)
        assertEquals(0f, LyricsBackdrop.open)
        assertFalse(LyricsBackdrop.lightContent)
        assertFalse(LyricsBackdrop.covers)
        // The disc centre is kept: it is where the stage last put the disc, and the stage reports it again when it returns.
        assertEquals(402f, LyricsBackdrop.kineticDiscCenterYDp)
    }

    @Test
    fun theDiscAndTheInlineTimelineAskWhetherTheLayerShowsTheirStyle() {
        // No layer (desktop, any other host): neither style is shown by it, so the disc shows and Timeline draws its own backdrop.
        LyricsBackdropSignal.request(KINETIC)
        assertFalse(LyricsBackdrop.layerShows(KINETIC))
        // The layer is on screen and Kinetic asks: it shows Kinetic, not Timeline.
        LyricsBackdropSignal.layerEntered()
        assertTrue(LyricsBackdrop.layerShows(KINETIC))
        assertFalse(LyricsBackdrop.layerShows(TIMELINE))
        // Fading out after the request is gone: still shown while drawn.
        LyricsBackdropSignal.release(KINETIC)
        LyricsBackdrop.drawn = KINETIC
        assertTrue(LyricsBackdrop.layerShows(KINETIC))
        LyricsBackdropSignal.layerLeft()
        assertFalse(LyricsBackdrop.layerShows(KINETIC))
    }

    @Test
    fun timelinesWashFadesEveryStopOnceWithTheOpenProgress() {
        // TV:6997-6999: 0.62, 0.42, 0.74, 0.16 and 0.07, each multiplied by the clamped open progress; nothing at or below 0.004.
        assertEquals(listOf(0.62f, 0.42f, 0.74f, 0.16f, 0.07f), timelineWashAlphas(1f).toList())
        val half = timelineWashAlphas(0.5f)
        listOf(0.31f, 0.21f, 0.37f, 0.08f, 0.035f).forEachIndexed { i, want -> assertEquals(want, half[i], 1e-5f, "stop $i") }
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f), timelineWashAlphas(0.004f).toList())
        assertEquals(timelineWashAlphas(1f).toList(), timelineWashAlphas(1.01f).toList())
        // The base and the artwork fade once too, in the layer, by the open progress itself; nothing else multiplies the wash.
        assertEquals(0.5f, lyricsBackdropAlpha(TIMELINE, 0.5f))
        assertEquals(0.5f, lyricsBackdropAlpha(KINETIC, 0.24f), 1e-5f)
        assertEquals(0f, lyricsBackdropAlpha(FLUID, 1f))
    }

    @Test
    fun aSongChangeWithTheLyricsOpenStepByStep() {
        // The driver's inputs frame by frame through a change to a song with synced lyrics, then to one with none.
        var shown: MetroLoopLyricsStyle? = KINETIC

        fun step(
            requested: MetroLoopLyricsStyle?,
            empty: Boolean,
            loading: Boolean,
            gapOver: Boolean,
        ): MetroLoopLyricsStyle? {
            shown = lyricsBackdropTarget(requested, shown, true, lyricsBetweenSongs(empty, loading, gapOver), false)
            return shown
        }
        assertEquals(KINETIC, step(null, empty = true, loading = false, gapOver = false)) // new song, lyrics cleared
        assertEquals(KINETIC, step(null, empty = true, loading = true, gapOver = false)) // fetch started
        assertEquals(KINETIC, step(null, empty = true, loading = true, gapOver = true)) // a slow fetch still holds it
        assertEquals(KINETIC, step(KINETIC, empty = false, loading = false, gapOver = false)) // synced lyrics: the view asks again
        assertEquals(KINETIC, step(null, empty = true, loading = false, gapOver = false)) // next song
        assertNull(step(null, empty = true, loading = false, gapOver = true)) // nothing found: the player's background returns
        assertNull(step(null, empty = false, loading = false, gapOver = false)) // and it does not come back by itself
    }
}
