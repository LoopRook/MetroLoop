/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): resolver tests.
 */

package com.metrolist.shared.ui.metroloop

import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.MetroLoopPlayerLayout
import com.metrolist.shared.settings.MetroLoopPresets
import com.metrolist.shared.settings.MetroLoopToggle
import com.metrolist.shared.settings.ProgressBarStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.SongTransitionStyle
import com.metrolist.shared.settings.metroLoopStyleOptions
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MetroLoopStyleResolverTest {
    private val caps = StyleCaps()

    private val metroLoopPrefs =
        StylePrefs(
            layout = MetroLoopPlayerLayout.METROLOOP,
            transition = SongTransitionStyle.SKETCH_WAVE,
            progress = ProgressBarStyle.LINEAR_GLOW,
            morph = MetroLoopToggle.ON,
            squish = MetroLoopToggle.ON,
            blurIn = MetroLoopToggle.ON,
            liveBackground = MetroLoopToggle.ON,
            immersiveArtwork = MetroLoopToggle.ON,
        )

    @Test
    fun theMetrolistValuesKeepEverythingMetrolist() {
        val style = resolveStyle(StylePrefs(), motionEnabled = true, caps = caps)
        assertFalse(style.metroLoopLayout)
        assertEquals(SongTransitionKind.METROLIST, style.transition)
        assertEquals(ProgressBarStyle.METROLIST, style.progress)
        assertFalse(style.morph)
        assertFalse(style.pressSquish)
        assertFalse(style.textBlurIn)
        assertFalse(style.liveBackground)
        assertFalse(style.immersiveArtwork)
    }

    @Test
    fun theMetroLoopValuesGiveTheListThatTheOldMasterOnResolved() {
        // The owner's resolved values before T16 (master on, every option on Auto): the update must not change them.
        val style = resolveStyle(metroLoopPrefs, motionEnabled = true, caps = caps)
        assertTrue(style.metroLoopLayout)
        assertEquals(SongTransitionKind.SKETCH_WAVE, style.transition)
        assertEquals(ProgressBarStyle.LINEAR_GLOW, style.progress)
        assertTrue(style.morph)
        assertTrue(style.pressSquish)
        assertTrue(style.textBlurIn)
        assertTrue(style.liveBackground)
        assertTrue(style.immersiveArtwork)
    }

    @Test
    fun aMigratedMasterOnOwnerResolvesToTheOldStyle() {
        val map = MapSettings()
        map.putBoolean("metroloop_obsidian_master", true)
        val options = Settings(map).metroLoopStyleOptions()
        assertEquals(MetroLoopPresets.MetroLoop, options)
        val migrated =
            resolveStyle(
                StylePrefs(
                    layout = options.layout,
                    transition = options.transition,
                    progress = options.progress,
                    morph = if (options.morph) MetroLoopToggle.ON else MetroLoopToggle.OFF,
                    squish = if (options.pressSquish) MetroLoopToggle.ON else MetroLoopToggle.OFF,
                    blurIn = if (options.textBlurIn) MetroLoopToggle.ON else MetroLoopToggle.OFF,
                    liveBackground = if (options.liveBackground) MetroLoopToggle.ON else MetroLoopToggle.OFF,
                    immersiveArtwork = if (options.immersiveArtwork) MetroLoopToggle.ON else MetroLoopToggle.OFF,
                ),
                motionEnabled = true,
                caps = caps,
            )
        assertEquals(resolveStyle(metroLoopPrefs, motionEnabled = true, caps = caps), migrated)
    }

    @Test
    fun eachOptionIsReadOnItsOwn() {
        val style =
            resolveStyle(
                StylePrefs(
                    layout = MetroLoopPlayerLayout.METROLOOP,
                    transition = SongTransitionStyle.CLASSIC,
                    progress = ProgressBarStyle.SQUIGGLY,
                    morph = MetroLoopToggle.ON,
                    squish = MetroLoopToggle.OFF,
                    blurIn = MetroLoopToggle.ON,
                    liveBackground = MetroLoopToggle.ON,
                    immersiveArtwork = MetroLoopToggle.OFF,
                ),
                motionEnabled = true,
                caps = caps,
            )
        assertTrue(style.metroLoopLayout)
        assertEquals(SongTransitionKind.CLASSIC, style.transition)
        assertEquals(ProgressBarStyle.SQUIGGLY, style.progress)
        assertTrue(style.morph)
        assertFalse(style.pressSquish)
        assertTrue(style.textBlurIn)
        assertTrue(style.liveBackground)
        assertFalse(style.immersiveArtwork)
    }

    @Test
    fun aStrayAutoReadsAsTheMetrolistValue() {
        val style =
            resolveStyle(
                StylePrefs(
                    layout = MetroLoopPlayerLayout.AUTO,
                    transition = SongTransitionStyle.AUTO,
                    progress = ProgressBarStyle.AUTO,
                    morph = MetroLoopToggle.AUTO,
                    squish = MetroLoopToggle.AUTO,
                    blurIn = MetroLoopToggle.AUTO,
                    liveBackground = MetroLoopToggle.AUTO,
                    immersiveArtwork = MetroLoopToggle.AUTO,
                ),
                motionEnabled = true,
                caps = caps,
            )
        assertEquals(ResolvedStyle.Metrolist, style)
    }

    @Test
    fun motionOffStopsTransitionsAndEffectsButKeepsLayout() {
        val style = resolveStyle(metroLoopPrefs, motionEnabled = false, caps = caps)
        assertTrue(style.metroLoopLayout)
        assertEquals(ProgressBarStyle.LINEAR_GLOW, style.progress)
        assertEquals(SongTransitionKind.NONE, style.transition)
        assertFalse(style.morph)
        assertFalse(style.pressSquish)
        assertFalse(style.textBlurIn)
        assertFalse(style.nativeBlur)
        // Layout/state flags are not motion effects and stay as chosen.
        assertTrue(style.liveBackground)
        assertTrue(style.immersiveArtwork)
    }

    @Test
    fun motionOffForcesEveryTransitionToNone() {
        for (transition in SongTransitionStyle.entries) {
            val style = resolveStyle(StylePrefs(transition = transition), motionEnabled = false, caps = caps)
            assertEquals(SongTransitionKind.NONE, style.transition, "$transition")
        }
    }

    @Test
    fun theMetrolistValuesResolveExactlyToTheMetrolistBaseline() {
        val style = resolveStyle(StylePrefs(), motionEnabled = true, caps = StyleCaps(nativeBlur = true))
        assertEquals(ResolvedStyle.Metrolist, style)
    }

    @Test
    fun nativeBlurNeedsBlurInAndCapability() {
        val on = resolveStyle(metroLoopPrefs, motionEnabled = true, caps = StyleCaps(nativeBlur = true))
        assertTrue(on.nativeBlur)
        val noCap = resolveStyle(metroLoopPrefs, motionEnabled = true, caps = StyleCaps(nativeBlur = false))
        assertFalse(noCap.nativeBlur)
    }

    // ---- T22 lyrics style ----------------------------------------------------------------------------------------------

    @Test
    fun theDefaultPrefsKeepMetrolistsLyrics() {
        val style = resolveStyle(StylePrefs(), motionEnabled = true, caps = caps)
        assertEquals(MetroLoopLyricsStyle.METROLIST, style.lyricsStyle)
        assertEquals(MetroLoopLyricsStyle.METROLIST, ResolvedStyle.Metrolist.lyricsStyle)
    }

    @Test
    fun theLyricsStyleIsALookSoMotionOffDoesNotChangeIt() {
        val prefs = StylePrefs(lyricsStyle = MetroLoopLyricsStyle.FLUID)
        assertEquals(MetroLoopLyricsStyle.FLUID, resolveStyle(prefs, motionEnabled = true, caps = caps).lyricsStyle)
        assertEquals(MetroLoopLyricsStyle.FLUID, resolveStyle(prefs, motionEnabled = false, caps = caps).lyricsStyle)
    }

    @Test
    fun theLyricsStyleIsIndependentOfThePlayerOptions() {
        val withPreset = resolveStyle(metroLoopPrefs.copy(lyricsStyle = MetroLoopLyricsStyle.KINETIC), motionEnabled = true, caps = caps)
        assertEquals(MetroLoopLyricsStyle.KINETIC, withPreset.lyricsStyle)
        val withoutPreset = resolveStyle(StylePrefs(lyricsStyle = MetroLoopLyricsStyle.KINETIC), motionEnabled = true, caps = caps)
        assertEquals(MetroLoopLyricsStyle.KINETIC, withoutPreset.lyricsStyle)
    }

    @Test
    fun lyricsBlurNeedsTheToggleAndTheNativeBlurCapability() {
        fun blur(
            toggle: MetroLoopToggle,
            nativeBlur: Boolean,
        ) = resolveStyle(StylePrefs(lyricsBlur = toggle), motionEnabled = true, caps = StyleCaps(nativeBlur)).lyricsBlur
        assertTrue(blur(MetroLoopToggle.ON, nativeBlur = true))
        assertFalse(blur(MetroLoopToggle.OFF, nativeBlur = true))
        assertFalse(blur(MetroLoopToggle.ON, nativeBlur = false))
        // A stray Auto counts as the default, which is on.
        assertTrue(blur(MetroLoopToggle.AUTO, nativeBlur = true))
    }

    @Test
    fun lyricsBlurIsALookSoMotionOffDoesNotChangeIt() {
        assertTrue(resolveStyle(StylePrefs(), motionEnabled = false, caps = caps).lyricsBlur)
    }

    @Test
    fun persistedDefaultsAreExplicitMetrolistValues() {
        val settings = Settings(MapSettings())
        assertFalse(settings.metroLoopLegacyMaster)
        assertEquals(MetroLoopPlayerLayout.METROLIST, settings.metroLoopPlayerLayout)
        assertEquals(SongTransitionStyle.METROLIST, settings.metroLoopSongTransition)
        assertEquals(ProgressBarStyle.METROLIST, settings.metroLoopProgressBar)
        assertEquals(MetroLoopToggle.OFF, settings.metroLoopPlayerMorph)
        assertEquals(MetroLoopToggle.OFF, settings.metroLoopPressSquish)
        assertEquals(MetroLoopToggle.OFF, settings.metroLoopTextBlurIn)
        assertEquals(MetroLoopToggle.OFF, settings.metroLoopLiveBackground)
        assertEquals(MetroLoopToggle.OFF, settings.metroLoopImmersiveArtwork)
    }
}
