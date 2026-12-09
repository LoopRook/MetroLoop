/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T19 guard: the style options are stored as enum ordinals under fixed key strings. The rename of the Obsidian* names must
 * never change what an existing install, or a backup made before it, reads back. Every literal below is the value as it was
 * written before the rename; do not "fix" them to follow a new constant name.
 */

package com.metrolist.shared.settings

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals

class MetroLoopStoredValuesTest {
    // The values the T19 brief described for the owner's phone after the T16 migration: layout 2 (was OBSIDIAN), transition 3
    // (SKETCH_WAVE), progress 3 (was OBSIDIAN_LINEAR), toggles ON. The phone's DataStore actually had progress 2 (was OBSIDIAN_SQUIGGLY)
    // when it was pulled on 2026-12-09, so both ordinals are tested below.
    private fun ownersPhone() =
        MapSettings().apply {
            putInt("metroloop_player_layout", 2)
            putInt("metroloop_song_transition", 3)
            putInt("metroloop_progress_bar", 3)
            putInt("metroloop_player_morph", 1)
            putInt("metroloop_press_squish", 1)
            putInt("metroloop_text_blur_in", 1)
            putInt("metroloop_live_background", 1)
            putInt("metroloop_immersive_artwork", 1)
            putBoolean("metroloop_obsidian_master", true)
        }

    @Test
    fun theOwnersStoredValuesStillLoadAsTheSameChoices() {
        val settings = Settings(ownersPhone())
        assertEquals(MetroLoopPlayerLayout.METROLOOP, settings.metroLoopPlayerLayout)
        assertEquals(SongTransitionStyle.SKETCH_WAVE, settings.metroLoopSongTransition)
        assertEquals(ProgressBarStyle.LINEAR_GLOW, settings.metroLoopProgressBar)
        assertEquals(MetroLoopToggle.ON, settings.metroLoopPlayerMorph)
        assertEquals(MetroLoopToggle.ON, settings.metroLoopPressSquish)
        assertEquals(MetroLoopToggle.ON, settings.metroLoopTextBlurIn)
        assertEquals(MetroLoopToggle.ON, settings.metroLoopLiveBackground)
        assertEquals(MetroLoopToggle.ON, settings.metroLoopImmersiveArtwork)
        assertEquals(MetroLoopPresets.MetroLoop, settings.metroLoopStyleOptions())
        assertEquals(PlayerStylePreset.METROLOOP, MetroLoopPresets.detect(settings.metroLoopStyleOptions()))
    }

    @Test
    fun loadingDoesNotRewriteTheStoredValues() {
        val map = ownersPhone()
        Settings(map)
        assertEquals(2, map.getInt("metroloop_player_layout", -1))
        assertEquals(3, map.getInt("metroloop_song_transition", -1))
        assertEquals(3, map.getInt("metroloop_progress_bar", -1))
        assertEquals(true, map.getBoolean("metroloop_obsidian_master", false))
    }

    @Test
    fun theSquigglyChoiceStillLoadsFromItsOldOrdinal() {
        val map = ownersPhone().apply { putInt("metroloop_progress_bar", 2) }
        assertEquals(ProgressBarStyle.SQUIGGLY, Settings(map).metroLoopProgressBar)
    }

    @Test
    fun theMetroLoopPresetWritesTheSameIntsAsBefore() {
        val map = MapSettings()
        Settings(map).applyMetroLoopStyle(MetroLoopPresets.MetroLoop)
        assertEquals(2, map.getInt("metroloop_player_layout", -1))
        assertEquals(3, map.getInt("metroloop_song_transition", -1))
        assertEquals(3, map.getInt("metroloop_progress_bar", -1))
        for (key in listOf(
            "metroloop_player_morph",
            "metroloop_press_squish",
            "metroloop_text_blur_in",
            "metroloop_live_background",
            "metroloop_immersive_artwork",
        )) {
            assertEquals(1, map.getInt(key, -1), key)
        }
    }

    @Test
    fun theMetrolistPresetWritesTheSameIntsAsBefore() {
        val map = MapSettings()
        Settings(map).applyMetroLoopStyle(MetroLoopPresets.Metrolist)
        assertEquals(1, map.getInt("metroloop_player_layout", -1))
        assertEquals(1, map.getInt("metroloop_song_transition", -1))
        assertEquals(1, map.getInt("metroloop_progress_bar", -1))
        for (key in listOf(
            "metroloop_player_morph",
            "metroloop_press_squish",
            "metroloop_text_blur_in",
            "metroloop_live_background",
            "metroloop_immersive_artwork",
        )) {
            assertEquals(2, map.getInt(key, -1), key)
        }
    }

    @Test
    fun aBackupMadeBeforeTheRenameRestoresTheSameChoices() {
        // A backup entry is key, type and the ordinal as text; it never carries an enum name.
        val backup =
            PortableSettings(
                entries =
                    listOf(
                        PortableSetting("metroloop_player_layout", SettingType.INT, "2"),
                        PortableSetting("metroloop_song_transition", SettingType.INT, "3"),
                        PortableSetting("metroloop_progress_bar", SettingType.INT, "3"),
                        PortableSetting("metroloop_player_morph", SettingType.INT, "1"),
                        PortableSetting("metroloop_press_squish", SettingType.INT, "1"),
                        PortableSetting("metroloop_text_blur_in", SettingType.INT, "1"),
                        PortableSetting("metroloop_live_background", SettingType.INT, "1"),
                        PortableSetting("metroloop_immersive_artwork", SettingType.INT, "1"),
                    ),
            )
        val settings = Settings(MapSettings())
        settings.importBackupSettings(backup)
        assertEquals(MetroLoopPresets.MetroLoop, settings.metroLoopStyleOptions())
        val exported = settings.exportBackupSettings().entries.associate { it.key to it.value }
        assertEquals("2", exported["metroloop_player_layout"])
        assertEquals("3", exported["metroloop_progress_bar"])
    }

    @Test
    fun theOldMasterKeyIsStillReadToConvertAutoValues() {
        val map = MapSettings().apply { putBoolean("metroloop_obsidian_master", true) }
        assertEquals(MetroLoopPresets.MetroLoop, Settings(map).metroLoopStyleOptions())
    }

    @Test
    fun theEnumOrderThatGivesTheOrdinalsTheirMeaningIsFrozen() {
        assertEquals(listOf("AUTO", "METROLIST", "METROLOOP"), MetroLoopPlayerLayout.entries.map { it.name })
        assertEquals(listOf("AUTO", "METROLIST", "CLASSIC", "SKETCH_WAVE"), SongTransitionStyle.entries.map { it.name })
        assertEquals(listOf("AUTO", "METROLIST", "SQUIGGLY", "LINEAR_GLOW"), ProgressBarStyle.entries.map { it.name })
        assertEquals(listOf("AUTO", "ON", "OFF"), MetroLoopToggle.entries.map { it.name })
    }
}
