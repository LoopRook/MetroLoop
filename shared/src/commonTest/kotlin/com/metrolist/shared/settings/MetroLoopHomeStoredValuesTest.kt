/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: the home styles' stored values. New keys, so a fresh install reads Metrolist and Light and nothing is written; the
 * ordinals and key strings are frozen for existing installs and backups; none of it joins the presets.
 */

package com.metrolist.shared.settings

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class MetroLoopHomeStoredValuesTest {
    @Test
    fun defaultsAreMetrolistAndLight() {
        val map = MapSettings()
        val settings = Settings(map)
        assertEquals(HomeStyle.METROLIST, settings.metroLoopHomeStyle)
        assertEquals(HomeThemeChoice.LIGHT, settings.metroLoopHomeThemeA)
        assertEquals(HomeThemeChoice.LIGHT, settings.metroLoopHomeThemeB)
        assertEquals(HomeLettering.PLAIN, settings.metroLoopHomeLetteringA)
        assertEquals(0xF6EFE2L, settings.metroLoopHomeBackgroundA)
        assertEquals(0x1C6B45L, settings.metroLoopHomeLetteringColorA)
        assertEquals(0xB9C8DAL, settings.metroLoopHomeWallB)
        assertEquals(0xE4354AL, settings.metroLoopHomeAccentB)
        assertEquals(HomeBarShape.FLOATING, settings.metroLoopHomeBarShape)
        assertEquals(HomeBarMaterial.FROSTED, settings.metroLoopHomeBarMaterialA)
        assertEquals(HomeBarMaterial.ACRYLIC, settings.metroLoopHomeBarMaterialB)
        assertEquals(OpenedPageTabs.SHRINK_NOW, settings.metroLoopHomeOpenedTabs)
        assertEquals(false, settings.metroLoopHomeBarNames)
        assertEquals(HomeTopButtons.WITH_NAMES, settings.metroLoopHomeTopButtonsB)
        assertEquals(HomeMixLook.NAMES, settings.metroLoopHomeMixLookB)
        assertEquals(HomeCubeSides.ACRYLIC, settings.metroLoopHomeCubeSidesB)
        assertEquals(HomeAPodcasts.SWITCH_AT_TOP, settings.metroLoopHomePodcastsA)
        for (key in HOME_KEYS) {
            assertNull(map.getIntOrNull(key), key)
            assertNull(map.getLongOrNull(key), key)
        }
    }

    @Test
    fun ordinalsNeverMove() {
        val map =
            MapSettings().apply {
                putInt("metroloop_home_style", 2)
                putInt("metroloop_home_theme_a", 4)
                putInt("metroloop_home_theme_b", 2)
                putInt("metroloop_home_lettering_a", 2)
                putInt("metroloop_home_bar_shape", 1)
                putInt("metroloop_home_bar_material_a", 2)
                putInt("metroloop_home_bar_material_b", 3)
                putInt("metroloop_home_opened_tabs", 3)
                putInt("metroloop_home_top_buttons_b", 1)
                putInt("metroloop_home_mix_look_b", 2)
                putInt("metroloop_home_cube_sides_b", 2)
                putInt("metroloop_home_podcasts_a", 1)
            }
        val settings = Settings(map)
        assertEquals(HomeStyle.HOME_B, settings.metroLoopHomeStyle)
        assertEquals(HomeThemeChoice.CUSTOM, settings.metroLoopHomeThemeA)
        assertEquals(HomeThemeChoice.FROM_COVER, settings.metroLoopHomeThemeB)
        assertEquals(HomeLettering.OWN, settings.metroLoopHomeLetteringA)
        assertEquals(HomeBarShape.EDGE, settings.metroLoopHomeBarShape)
        assertEquals(HomeBarMaterial.MICA, settings.metroLoopHomeBarMaterialA)
        assertEquals(HomeBarMaterial.SOLID, settings.metroLoopHomeBarMaterialB)
        assertEquals(OpenedPageTabs.HIDE, settings.metroLoopHomeOpenedTabs)
        assertEquals(HomeTopButtons.ICONS_ONLY, settings.metroLoopHomeTopButtonsB)
        assertEquals(HomeMixLook.CUBES, settings.metroLoopHomeMixLookB)
        assertEquals(HomeCubeSides.COVER_ART, settings.metroLoopHomeCubeSidesB)
        assertEquals(HomeAPodcasts.BUTTON_IN_BAR, settings.metroLoopHomePodcastsA)
        assertEquals(listOf("METROLIST", "HOME_A", "HOME_B"), HomeStyle.entries.map { it.name })
        assertEquals(listOf("LIGHT", "DARK", "FROM_COVER", "SYSTEM", "CUSTOM"), HomeThemeChoice.entries.map { it.name })
        assertEquals(listOf("PLAIN", "FROM_COVER", "OWN"), HomeLettering.entries.map { it.name })
        assertEquals(listOf("FLOATING", "EDGE"), HomeBarShape.entries.map { it.name })
        assertEquals(listOf("FROSTED", "ACRYLIC", "MICA", "SOLID"), HomeBarMaterial.entries.map { it.name })
        assertEquals(listOf("SHRINK_NOW", "STAY", "SHRINK_ON_SCROLL", "HIDE"), OpenedPageTabs.entries.map { it.name })
        assertEquals(listOf("WITH_NAMES", "ICONS_ONLY"), HomeTopButtons.entries.map { it.name })
        assertEquals(listOf("NAMES", "FLOATING", "CUBES"), HomeMixLook.entries.map { it.name })
        assertEquals(listOf("ACRYLIC", "PLAIN", "COVER_ART"), HomeCubeSides.entries.map { it.name })
        assertEquals(listOf("SWITCH_AT_TOP", "BUTTON_IN_BAR"), HomeAPodcasts.entries.map { it.name })
    }

    @Test
    fun homeSettingsAreNotPartOfThePresets() {
        val map = MapSettings()
        val settings = Settings(map)
        val before = MetroLoopPresets.detect(settings.metroLoopStyleOptions())
        settings.metroLoopHomeStyle = HomeStyle.HOME_A
        settings.metroLoopHomeThemeA = HomeThemeChoice.CUSTOM
        settings.metroLoopHomeThemeB = HomeThemeChoice.DARK
        settings.metroLoopHomeBackgroundA = 0xFFF6EFE2L
        settings.metroLoopHomeLetteringA = HomeLettering.OWN
        settings.metroLoopHomeLetteringColorA = 0xFFB4541AL
        settings.metroLoopHomeWallB = 0xFF2C3A55L
        settings.metroLoopHomeAccentB = 0xFFF2C230L
        settings.metroLoopHomeBarShape = HomeBarShape.EDGE
        settings.metroLoopHomeBarMaterialA = HomeBarMaterial.MICA
        settings.metroLoopHomeBarMaterialB = HomeBarMaterial.SOLID
        settings.metroLoopHomeOpenedTabs = OpenedPageTabs.HIDE
        settings.metroLoopHomeBarNames = true
        settings.metroLoopHomeTopButtonsB = HomeTopButtons.ICONS_ONLY
        settings.metroLoopHomeMixLookB = HomeMixLook.CUBES
        settings.metroLoopHomeCubeSidesB = HomeCubeSides.COVER_ART
        settings.metroLoopHomePodcastsA = HomeAPodcasts.BUTTON_IN_BAR
        settings.metroloopHomePodcastsJson = "{}"
        assertEquals(before, MetroLoopPresets.detect(settings.metroLoopStyleOptions()))
        assertFalse("metroloopHomePodcastsJson" in METROLOOP_STYLE_KEYS)
        for (key in HOME_KEYS) {
            assertFalse(key in METROLOOP_STYLE_KEYS, key)
        }
    }

    @Test
    fun theKeysAreTheOnesTheBackupsAndTheDocsName() {
        assertEquals("metroloop_home_style", com.metrolist.shared.constants.MetroLoopHomeStyleKey)
        assertEquals("metroloop_home_theme_a", com.metrolist.shared.constants.MetroLoopHomeThemeAKey)
        assertEquals("metroloop_home_theme_b", com.metrolist.shared.constants.MetroLoopHomeThemeBKey)
        assertEquals("metroloop_home_background_a", com.metrolist.shared.constants.MetroLoopHomeBackgroundAKey)
        assertEquals("metroloop_home_lettering_a", com.metrolist.shared.constants.MetroLoopHomeLetteringAKey)
        assertEquals("metroloop_home_lettering_color_a", com.metrolist.shared.constants.MetroLoopHomeLetteringColorAKey)
        assertEquals("metroloop_home_wall_b", com.metrolist.shared.constants.MetroLoopHomeWallBKey)
        assertEquals("metroloop_home_accent_b", com.metrolist.shared.constants.MetroLoopHomeAccentBKey)
        assertEquals("metroloop_home_bar_shape", com.metrolist.shared.constants.MetroLoopHomeBarShapeKey)
        assertEquals("metroloop_home_bar_material_a", com.metrolist.shared.constants.MetroLoopHomeBarMaterialAKey)
        assertEquals("metroloop_home_bar_material_b", com.metrolist.shared.constants.MetroLoopHomeBarMaterialBKey)
        assertEquals("metroloop_home_opened_tabs", com.metrolist.shared.constants.MetroLoopHomeOpenedTabsKey)
        assertEquals("metroloop_home_bar_names", com.metrolist.shared.constants.MetroLoopHomeBarNamesKey)
        assertEquals("metroloop_home_top_buttons_b", com.metrolist.shared.constants.MetroLoopHomeTopButtonsBKey)
        assertEquals("metroloop_home_mix_look_b", com.metrolist.shared.constants.MetroLoopHomeMixLookBKey)
        assertEquals("metroloop_home_cube_sides_b", com.metrolist.shared.constants.MetroLoopHomeCubeSidesBKey)
        assertEquals("metroloop_home_podcasts_a", com.metrolist.shared.constants.MetroLoopHomePodcastsAKey)
    }

    private companion object {
        val HOME_KEYS =
            listOf(
                "metroloop_home_style",
                "metroloop_home_theme_a",
                "metroloop_home_theme_b",
                "metroloop_home_background_a",
                "metroloop_home_lettering_a",
                "metroloop_home_lettering_color_a",
                "metroloop_home_wall_b",
                "metroloop_home_accent_b",
                "metroloop_home_bar_shape",
                "metroloop_home_bar_material_a",
                "metroloop_home_bar_material_b",
                "metroloop_home_opened_tabs",
                "metroloop_home_bar_names",
                "metroloop_home_top_buttons_b",
                "metroloop_home_mix_look_b",
                "metroloop_home_cube_sides_b",
                "metroloop_home_podcasts_a",
            )
    }
}
