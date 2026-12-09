/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): resolver tests.
 */

package com.metrolist.shared.ui.obsidian

import com.metrolist.shared.settings.MetroLoopPresets
import com.metrolist.shared.settings.ObsidianPlayerLayout
import com.metrolist.shared.settings.ObsidianToggle
import com.metrolist.shared.settings.ProgressBarStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.SongTransitionStyle
import com.metrolist.shared.settings.metroLoopStyleOptions
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ObsidianStyleResolverTest {
    private val caps = ObsidianCaps()

    private val metroLoopPrefs =
        ObsidianPrefs(
            layout = ObsidianPlayerLayout.OBSIDIAN,
            transition = SongTransitionStyle.SKETCH_WAVE,
            progress = ProgressBarStyle.OBSIDIAN_LINEAR,
            morph = ObsidianToggle.ON,
            squish = ObsidianToggle.ON,
            blurIn = ObsidianToggle.ON,
            liveBackground = ObsidianToggle.ON,
            immersiveArtwork = ObsidianToggle.ON,
        )

    @Test
    fun theMetrolistValuesKeepEverythingMetrolist() {
        val style = resolveObsidianStyle(ObsidianPrefs(), motionEnabled = true, caps = caps)
        assertFalse(style.obsidianLayout)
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
        val style = resolveObsidianStyle(metroLoopPrefs, motionEnabled = true, caps = caps)
        assertTrue(style.obsidianLayout)
        assertEquals(SongTransitionKind.SKETCH_WAVE, style.transition)
        assertEquals(ProgressBarStyle.OBSIDIAN_LINEAR, style.progress)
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
            resolveObsidianStyle(
                ObsidianPrefs(
                    layout = options.layout,
                    transition = options.transition,
                    progress = options.progress,
                    morph = if (options.morph) ObsidianToggle.ON else ObsidianToggle.OFF,
                    squish = if (options.pressSquish) ObsidianToggle.ON else ObsidianToggle.OFF,
                    blurIn = if (options.textBlurIn) ObsidianToggle.ON else ObsidianToggle.OFF,
                    liveBackground = if (options.liveBackground) ObsidianToggle.ON else ObsidianToggle.OFF,
                    immersiveArtwork = if (options.immersiveArtwork) ObsidianToggle.ON else ObsidianToggle.OFF,
                ),
                motionEnabled = true,
                caps = caps,
            )
        assertEquals(resolveObsidianStyle(metroLoopPrefs, motionEnabled = true, caps = caps), migrated)
    }

    @Test
    fun eachOptionIsReadOnItsOwn() {
        val style =
            resolveObsidianStyle(
                ObsidianPrefs(
                    layout = ObsidianPlayerLayout.OBSIDIAN,
                    transition = SongTransitionStyle.CLASSIC,
                    progress = ProgressBarStyle.OBSIDIAN_SQUIGGLY,
                    morph = ObsidianToggle.ON,
                    squish = ObsidianToggle.OFF,
                    blurIn = ObsidianToggle.ON,
                    liveBackground = ObsidianToggle.ON,
                    immersiveArtwork = ObsidianToggle.OFF,
                ),
                motionEnabled = true,
                caps = caps,
            )
        assertTrue(style.obsidianLayout)
        assertEquals(SongTransitionKind.CLASSIC, style.transition)
        assertEquals(ProgressBarStyle.OBSIDIAN_SQUIGGLY, style.progress)
        assertTrue(style.morph)
        assertFalse(style.pressSquish)
        assertTrue(style.textBlurIn)
        assertTrue(style.liveBackground)
        assertFalse(style.immersiveArtwork)
    }

    @Test
    fun aStrayAutoReadsAsTheMetrolistValue() {
        val style =
            resolveObsidianStyle(
                ObsidianPrefs(
                    layout = ObsidianPlayerLayout.AUTO,
                    transition = SongTransitionStyle.AUTO,
                    progress = ProgressBarStyle.AUTO,
                    morph = ObsidianToggle.AUTO,
                    squish = ObsidianToggle.AUTO,
                    blurIn = ObsidianToggle.AUTO,
                    liveBackground = ObsidianToggle.AUTO,
                    immersiveArtwork = ObsidianToggle.AUTO,
                ),
                motionEnabled = true,
                caps = caps,
            )
        assertEquals(ObsidianStyle.Metrolist, style)
    }

    @Test
    fun motionOffStopsTransitionsAndEffectsButKeepsLayout() {
        val style = resolveObsidianStyle(metroLoopPrefs, motionEnabled = false, caps = caps)
        assertTrue(style.obsidianLayout)
        assertEquals(ProgressBarStyle.OBSIDIAN_LINEAR, style.progress)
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
            val style = resolveObsidianStyle(ObsidianPrefs(transition = transition), motionEnabled = false, caps = caps)
            assertEquals(SongTransitionKind.NONE, style.transition, "$transition")
        }
    }

    @Test
    fun theMetrolistValuesResolveExactlyToTheMetrolistBaseline() {
        val style = resolveObsidianStyle(ObsidianPrefs(), motionEnabled = true, caps = ObsidianCaps(nativeBlur = true))
        assertEquals(ObsidianStyle.Metrolist, style)
    }

    @Test
    fun nativeBlurNeedsBlurInAndCapability() {
        val on = resolveObsidianStyle(metroLoopPrefs, motionEnabled = true, caps = ObsidianCaps(nativeBlur = true))
        assertTrue(on.nativeBlur)
        val noCap = resolveObsidianStyle(metroLoopPrefs, motionEnabled = true, caps = ObsidianCaps(nativeBlur = false))
        assertFalse(noCap.nativeBlur)
    }

    @Test
    fun persistedDefaultsAreExplicitMetrolistValues() {
        val settings = Settings(MapSettings())
        assertFalse(settings.metroLoopObsidianMaster)
        assertEquals(ObsidianPlayerLayout.METROLIST, settings.metroLoopPlayerLayout)
        assertEquals(SongTransitionStyle.METROLIST, settings.metroLoopSongTransition)
        assertEquals(ProgressBarStyle.METROLIST, settings.metroLoopProgressBar)
        assertEquals(ObsidianToggle.OFF, settings.metroLoopPlayerMorph)
        assertEquals(ObsidianToggle.OFF, settings.metroLoopPressSquish)
        assertEquals(ObsidianToggle.OFF, settings.metroLoopTextBlurIn)
        assertEquals(ObsidianToggle.OFF, settings.metroLoopLiveBackground)
        assertEquals(ObsidianToggle.OFF, settings.metroLoopImmersiveArtwork)
    }
}
