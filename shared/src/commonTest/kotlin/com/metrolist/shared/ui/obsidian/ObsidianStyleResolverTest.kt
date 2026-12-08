/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): resolver tests.
 */

package com.metrolist.shared.ui.obsidian

import com.metrolist.shared.settings.ObsidianPlayerLayout
import com.metrolist.shared.settings.ObsidianToggle
import com.metrolist.shared.settings.ProgressBarStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.SongTransitionStyle
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ObsidianStyleResolverTest {
    private val caps = ObsidianCaps()

    @Test
    fun masterOffKeepsEverythingMetrolist() {
        val style = resolveObsidianStyle(ObsidianPrefs(master = false), motionEnabled = true, caps = caps)
        assertFalse(style.obsidianLayout)
        assertEquals(SongTransitionKind.METROLIST, style.transition)
        assertEquals(ProgressBarStyle.METROLIST, style.progress)
        assertFalse(style.morph)
        assertFalse(style.pressSquish)
        assertFalse(style.textBlurIn)
    }

    @Test
    fun masterOnWithAutoGivesAllObsidian() {
        val style = resolveObsidianStyle(ObsidianPrefs(master = true), motionEnabled = true, caps = caps)
        assertTrue(style.obsidianLayout)
        assertEquals(SongTransitionKind.SKETCH_WAVE, style.transition)
        assertEquals(ProgressBarStyle.OBSIDIAN_SQUIGGLY, style.progress)
        assertTrue(style.morph)
        assertTrue(style.pressSquish)
        assertTrue(style.textBlurIn)
    }

    @Test
    fun explicitOverridesWinWithMasterOff() {
        val style =
            resolveObsidianStyle(
                ObsidianPrefs(
                    master = false,
                    layout = ObsidianPlayerLayout.OBSIDIAN,
                    transition = SongTransitionStyle.CLASSIC,
                    progress = ProgressBarStyle.OBSIDIAN_SQUIGGLY,
                    morph = ObsidianToggle.ON,
                    squish = ObsidianToggle.ON,
                    blurIn = ObsidianToggle.ON,
                ),
                motionEnabled = true,
                caps = caps,
            )
        assertTrue(style.obsidianLayout)
        assertEquals(SongTransitionKind.CLASSIC, style.transition)
        assertEquals(ProgressBarStyle.OBSIDIAN_SQUIGGLY, style.progress)
        assertTrue(style.morph && style.pressSquish && style.textBlurIn)
    }

    @Test
    fun explicitOverridesWinWithMasterOn() {
        val style =
            resolveObsidianStyle(
                ObsidianPrefs(
                    master = true,
                    layout = ObsidianPlayerLayout.METROLIST,
                    transition = SongTransitionStyle.METROLIST,
                    progress = ProgressBarStyle.METROLIST,
                    morph = ObsidianToggle.OFF,
                    squish = ObsidianToggle.OFF,
                    blurIn = ObsidianToggle.OFF,
                ),
                motionEnabled = true,
                caps = caps,
            )
        assertFalse(style.obsidianLayout)
        assertEquals(SongTransitionKind.METROLIST, style.transition)
        assertEquals(ProgressBarStyle.METROLIST, style.progress)
        assertFalse(style.morph || style.pressSquish || style.textBlurIn)
    }

    @Test
    fun motionOffStopsTransitionsAndEffectsButKeepsLayout() {
        val style = resolveObsidianStyle(ObsidianPrefs(master = true), motionEnabled = false, caps = caps)
        assertTrue(style.obsidianLayout)
        assertEquals(ProgressBarStyle.OBSIDIAN_SQUIGGLY, style.progress)
        assertEquals(SongTransitionKind.NONE, style.transition)
        assertFalse(style.morph)
        assertFalse(style.pressSquish)
        assertFalse(style.textBlurIn)
    }

    @Test
    fun motionOffWithExplicitOnTogglesStillOff() {
        val style =
            resolveObsidianStyle(
                ObsidianPrefs(morph = ObsidianToggle.ON, squish = ObsidianToggle.ON, blurIn = ObsidianToggle.ON),
                motionEnabled = false,
                caps = caps,
            )
        assertFalse(style.morph || style.pressSquish || style.textBlurIn)
    }

    @Test
    fun motionOffForcesEveryTransitionToNone() {
        val style = resolveObsidianStyle(ObsidianPrefs(master = false), motionEnabled = false, caps = caps)
        assertEquals(SongTransitionKind.NONE, style.transition)
    }

    @Test
    fun masterOffResolvesExactlyToMetrolistBaseline() {
        val style = resolveObsidianStyle(ObsidianPrefs(master = false), motionEnabled = true, caps = ObsidianCaps(nativeBlur = true))
        assertEquals(ObsidianStyle.Metrolist, style)
    }

    @Test
    fun nativeBlurNeedsBlurInAndCapability() {
        val on = resolveObsidianStyle(ObsidianPrefs(master = true), motionEnabled = true, caps = ObsidianCaps(nativeBlur = true))
        assertTrue(on.nativeBlur)
        val noCap = resolveObsidianStyle(ObsidianPrefs(master = true), motionEnabled = true, caps = ObsidianCaps(nativeBlur = false))
        assertFalse(noCap.nativeBlur)
    }

    @Test
    fun persistedDefaultsAreMasterOffAndOptionsAuto() {
        val settings = Settings(MapSettings())
        assertFalse(settings.metroLoopObsidianMaster)
        assertEquals(ObsidianPlayerLayout.AUTO, settings.metroLoopPlayerLayout)
        assertEquals(SongTransitionStyle.AUTO, settings.metroLoopSongTransition)
        assertEquals(ProgressBarStyle.AUTO, settings.metroLoopProgressBar)
        assertEquals(ObsidianToggle.AUTO, settings.metroLoopPlayerMorph)
        assertEquals(ObsidianToggle.AUTO, settings.metroLoopPressSquish)
        assertEquals(ObsidianToggle.AUTO, settings.metroLoopTextBlurIn)
    }
}
