/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T22: the lyrics style setting is a new standalone key. Its default, its stored ordinals, and the proof that adding it
 * touched no existing install, preset or backup.
 */

package com.metrolist.shared.settings

import com.metrolist.shared.constants.MetroLoopLegacyMasterKey
import com.metrolist.shared.constants.MetroLoopLyricsBlurKey
import com.metrolist.shared.constants.MetroLoopLyricsStyleKey
import com.russhwolf.settings.MapSettings
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetroLoopLyricsStyleSettingTest {
    @Test
    fun theKeysAreTheOnesTheBackupsAndTheDocsName() {
        assertEquals("metroloop_lyrics_style", MetroLoopLyricsStyleKey)
        assertEquals("metroloop_lyrics_blur", MetroLoopLyricsBlurKey)
    }

    @Test
    fun aFreshInstallReadsMetrolistWithBlurOn() {
        val settings = Settings(MapSettings())
        assertEquals(MetroLoopLyricsStyle.METROLIST, settings.metroLoopLyricsStyle)
        assertEquals(MetroLoopToggle.ON, settings.metroLoopLyricsBlur)
    }

    @Test
    fun readingTheDefaultsWritesNothing() {
        val map = MapSettings()
        val settings = Settings(map)
        settings.metroLoopLyricsStyle
        settings.metroLoopLyricsBlur
        assertNull(map.getIntOrNull(MetroLoopLyricsStyleKey))
        assertNull(map.getIntOrNull(MetroLoopLyricsBlurKey))
    }

    @Test
    fun theStyleIsStoredAsItsOrdinalAndSurvivesAReload() {
        val map = MapSettings()
        Settings(map).metroLoopLyricsStyle = MetroLoopLyricsStyle.KINETIC
        assertEquals(MetroLoopLyricsStyle.KINETIC.ordinal, map.getInt(MetroLoopLyricsStyleKey, -1))
        assertEquals(MetroLoopLyricsStyle.KINETIC, Settings(map).metroLoopLyricsStyle)
    }

    @Test
    fun theOrdinalsAreFixedAndAppendOnly() {
        // Stored as ordinal: reordering would change what an installed phone reads back. Names are the plan's order.
        assertEquals(
            listOf("METROLIST", "FLUID", "TIMELINE", "KINETIC"),
            MetroLoopLyricsStyle.entries.map { it.name },
        )
        assertEquals(0, MetroLoopLyricsStyle.METROLIST.ordinal)
    }

    @Test
    fun anUnknownStoredOrdinalFallsBackToMetrolist() {
        val map = MapSettings().apply { putInt(MetroLoopLyricsStyleKey, 99) }
        assertEquals(MetroLoopLyricsStyle.METROLIST, Settings(map).metroLoopLyricsStyle)
    }

    @Test
    fun blurOffIsStoredAndRead() {
        val map = MapSettings()
        Settings(map).metroLoopLyricsBlur = MetroLoopToggle.OFF
        assertEquals(MetroLoopToggle.OFF, Settings(map).metroLoopLyricsBlur)
    }

    // ---- migration safety: a new key, nothing existing changes -----------------------------------------------------

    @Test
    fun theLyricsKeysAreNotPartOfTheStyleMigration() {
        assertFalse(MetroLoopLyricsStyleKey in METROLOOP_STYLE_KEYS)
        assertFalse(MetroLoopLyricsBlurKey in METROLOOP_STYLE_KEYS)
    }

    @Test
    fun theAutoMigrationNeverWritesTheLyricsKeys() {
        for (master in listOf(true, false)) {
            val written = migratedMetroLoopStyleValues(master, stored = emptyMap())
            assertFalse(MetroLoopLyricsStyleKey in written.keys)
            assertFalse(MetroLoopLyricsBlurKey in written.keys)
        }
    }

    @Test
    fun startingTheSettingsOnAnOldInstallLeavesTheLyricsKeysUnset() {
        // The owner's phone as it was before T22: the master on, no lyrics keys at all.
        val map = MapSettings().apply { putBoolean("metroloop_obsidian_master", true) }
        val settings = Settings(map)
        assertNull(map.getIntOrNull(MetroLoopLyricsStyleKey))
        assertNull(map.getIntOrNull(MetroLoopLyricsBlurKey))
        assertEquals(MetroLoopLyricsStyle.METROLIST, settings.metroLoopLyricsStyle)
    }

    @Test
    fun importingAnOlderBackupLeavesTheLyricsChoiceAlone() {
        val settings = Settings(MapSettings())
        settings.metroLoopLyricsStyle = MetroLoopLyricsStyle.FLUID
        // An older backup has the master key and no lyrics keys.
        settings.importBackupSettings(
            PortableSettings(entries = listOf(PortableSetting(MetroLoopLegacyMasterKey, SettingType.BOOLEAN, "true"))),
        )
        assertEquals(MetroLoopLyricsStyle.FLUID, settings.metroLoopLyricsStyle)
        assertEquals(MetroLoopToggle.ON, settings.metroLoopLyricsBlur)
    }

    @Test
    fun theChoiceStaysOutsideThePresetsAndTheirDetection() {
        val settings = Settings(MapSettings())
        settings.applyMetroLoopStyle(MetroLoopPresets.MetroLoop)
        settings.metroLoopLyricsStyle = MetroLoopLyricsStyle.FLUID
        settings.metroLoopLyricsBlur = MetroLoopToggle.OFF
        assertEquals(PlayerStylePreset.METROLOOP, MetroLoopPresets.detect(settings.metroLoopStyleOptions()))
        // Applying a preset does not switch lyrics on or off.
        settings.applyMetroLoopStyle(MetroLoopPresets.Metrolist)
        assertEquals(MetroLoopLyricsStyle.FLUID, settings.metroLoopLyricsStyle)
        assertEquals(MetroLoopToggle.OFF, settings.metroLoopLyricsBlur)
        assertEquals(PlayerStylePreset.METROLIST, MetroLoopPresets.detect(settings.metroLoopStyleOptions()))
    }

    @Test
    fun aBackupRoundTripKeepsBothLyricsKeys() {
        val source = Settings(MapSettings())
        source.metroLoopLyricsStyle = MetroLoopLyricsStyle.TIMELINE
        source.metroLoopLyricsBlur = MetroLoopToggle.OFF
        val backup = source.exportBackupSettings()
        assertTrue(backup.entries.any { it.key == MetroLoopLyricsStyleKey && it.type == SettingType.INT })

        val target = Settings(MapSettings())
        target.importBackupSettings(backup)
        assertEquals(MetroLoopLyricsStyle.TIMELINE, target.metroLoopLyricsStyle)
        assertEquals(MetroLoopToggle.OFF, target.metroLoopLyricsBlur)
    }

    // T32: the same round trip as the app's backup file (the settings entry is JSON, read back with ignoreUnknownKeys), for every
    // style, into a device that already holds other values, both as a merge import and as a full restore.
    private val backupJson = Json { ignoreUnknownKeys = true }

    @Test
    fun everyStyleSurvivesTheBackupFileIntoADeviceWithOtherValues() {
        for (style in MetroLoopLyricsStyle.entries) {
            for (blur in MetroLoopToggle.entries) {
                // Chosen in the settings, so stored even when it is the default (a value never changed is not stored; see below).
                val source = Settings(MapSettings())
                source.metroLoopLyricsStyle = otherStyle(style)
                source.metroLoopLyricsStyle = style
                source.metroLoopLyricsBlur = otherToggle(blur)
                source.metroLoopLyricsBlur = blur
                val file = backupJson.encodeToString(PortableSettings.serializer(), source.exportBackupSettings())
                val read = backupJson.decodeFromString(PortableSettings.serializer(), file)

                val merged = Settings(MapSettings())
                merged.metroLoopLyricsStyle = otherStyle(style)
                merged.metroLoopLyricsBlur = otherToggle(blur)
                merged.importBackupSettings(read)
                assertEquals(style, merged.metroLoopLyricsStyle, "merge $style $blur")
                assertEquals(blur, merged.metroLoopLyricsBlur, "merge $style $blur")

                val restored = Settings(MapSettings())
                restored.metroLoopLyricsStyle = otherStyle(style)
                restored.metroLoopLyricsBlur = otherToggle(blur)
                restored.restoreBackupSettingsSnapshot(read)
                assertEquals(style, restored.metroLoopLyricsStyle, "restore $style $blur")
                assertEquals(blur, restored.metroLoopLyricsBlur, "restore $style $blur")
            }
        }
    }

    @Test
    fun aBackupFromADeviceThatNeverChoseAStyleFollowsTheUsualMergeAndRestoreRules() {
        // Like every Metrolist setting, a value never changed from its default is not stored, so the backup does not carry it.
        val backup = Settings(MapSettings()).exportBackupSettings()
        assertTrue(backup.entries.none { it.key == MetroLoopLyricsStyleKey || it.key == MetroLoopLyricsBlurKey })
        // A merge import keeps the device's own choice for a key the backup does not mention...
        val merged = Settings(MapSettings())
        merged.metroLoopLyricsStyle = MetroLoopLyricsStyle.KINETIC
        merged.importBackupSettings(backup)
        assertEquals(MetroLoopLyricsStyle.KINETIC, merged.metroLoopLyricsStyle)
        // ...and a full restore returns it to the default, as on the device the backup came from.
        val restored = Settings(MapSettings())
        restored.metroLoopLyricsStyle = MetroLoopLyricsStyle.KINETIC
        restored.metroLoopLyricsBlur = MetroLoopToggle.OFF
        restored.restoreBackupSettingsSnapshot(backup)
        assertEquals(MetroLoopLyricsStyle.METROLIST, restored.metroLoopLyricsStyle)
        assertEquals(MetroLoopToggle.ON, restored.metroLoopLyricsBlur)
    }

    @Test
    fun theBackupCarriesBothKeysUnderTheirStoredNames() {
        val source = Settings(MapSettings())
        source.metroLoopLyricsStyle = MetroLoopLyricsStyle.KINETIC
        source.metroLoopLyricsBlur = MetroLoopToggle.OFF
        val entries = source.exportBackupSettings().entries.associateBy { it.key }
        assertEquals(MetroLoopLyricsStyle.KINETIC.ordinal.toString(), entries.getValue(MetroLoopLyricsStyleKey).value)
        assertEquals(SettingType.INT, entries.getValue(MetroLoopLyricsBlurKey).type)
        assertEquals(MetroLoopToggle.OFF.ordinal.toString(), entries.getValue(MetroLoopLyricsBlurKey).value)
    }

    private fun otherStyle(style: MetroLoopLyricsStyle) =
        MetroLoopLyricsStyle.entries[
            (style.ordinal + 1) %
                MetroLoopLyricsStyle.entries.size,
        ]

    private fun otherToggle(toggle: MetroLoopToggle) = MetroLoopToggle.entries[(toggle.ordinal + 1) % MetroLoopToggle.entries.size]
}
