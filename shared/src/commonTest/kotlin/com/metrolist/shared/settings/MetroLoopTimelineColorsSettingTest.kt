/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T33: where the Timeline style takes its colours. A new standalone key: its default, its stored ordinals, and the proof that
 * adding it touched no existing install, preset or backup.
 */

package com.metrolist.shared.settings

import com.metrolist.shared.constants.MetroLoopLegacyMasterKey
import com.metrolist.shared.constants.MetroLoopTimelineColorsKey
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class MetroLoopTimelineColorsSettingTest {
    @Test
    fun theKeyIsTheOneTheBackupsAndTheDocsName() {
        assertEquals("metroloop_timeline_colors", MetroLoopTimelineColorsKey)
    }

    @Test
    fun aFreshInstallTakesTheColoursFromTheAlbumArtAndWritesNothing() {
        val map = MapSettings()
        assertEquals(TimelineColorSource.ALBUM_ART, Settings(map).metroLoopTimelineColors)
        assertNull(map.getIntOrNull(MetroLoopTimelineColorsKey))
    }

    @Test
    fun theChoiceIsStoredAsItsOrdinalAndSurvivesAReload() {
        val map = MapSettings()
        Settings(map).metroLoopTimelineColors = TimelineColorSource.APP_THEME
        assertEquals(TimelineColorSource.APP_THEME.ordinal, map.getInt(MetroLoopTimelineColorsKey, -1))
        assertEquals(TimelineColorSource.APP_THEME, Settings(map).metroLoopTimelineColors)
    }

    @Test
    fun theOrdinalsAreFixedAndAnUnknownOneFallsBackToAlbumArt() {
        assertEquals(listOf("ALBUM_ART", "APP_THEME", "BRIGHT", "ONE_COLOR"), TimelineColorSource.entries.map { it.name })
        val map = MapSettings().apply { putInt(MetroLoopTimelineColorsKey, 99) }
        assertEquals(TimelineColorSource.ALBUM_ART, Settings(map).metroLoopTimelineColors)
    }

    @Test
    fun theKeyIsNotPartOfTheStyleMigrationOrAnOldInstall() {
        assertFalse(MetroLoopTimelineColorsKey in METROLOOP_STYLE_KEYS)
        for (master in listOf(true, false)) {
            assertFalse(MetroLoopTimelineColorsKey in migratedMetroLoopStyleValues(master, stored = emptyMap()).keys)
        }
        val map = MapSettings().apply { putBoolean(MetroLoopLegacyMasterKey, true) }
        Settings(map)
        assertNull(map.getIntOrNull(MetroLoopTimelineColorsKey))
    }

    @Test
    fun importingAnOlderBackupLeavesTheChoiceAlone() {
        val settings = Settings(MapSettings())
        settings.metroLoopTimelineColors = TimelineColorSource.APP_THEME
        settings.importBackupSettings(
            PortableSettings(entries = listOf(PortableSetting(MetroLoopLegacyMasterKey, SettingType.BOOLEAN, "true"))),
        )
        assertEquals(TimelineColorSource.APP_THEME, settings.metroLoopTimelineColors)
    }
}
