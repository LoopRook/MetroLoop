/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Tests for the style presets, Custom detection, the Auto migration, the override predicate and Between songs.
 */

package com.metrolist.shared.settings

import com.metrolist.shared.constants.MetroLoopImmersiveArtworkKey
import com.metrolist.shared.constants.MetroLoopLiveBackgroundKey
import com.metrolist.shared.constants.MetroLoopObsidianMasterKey
import com.metrolist.shared.constants.MetroLoopPlayerLayoutKey
import com.metrolist.shared.constants.MetroLoopPlayerMorphKey
import com.metrolist.shared.constants.MetroLoopPressSquishKey
import com.metrolist.shared.constants.MetroLoopProgressBarKey
import com.metrolist.shared.constants.MetroLoopSongTransitionKey
import com.metrolist.shared.constants.MetroLoopTextBlurInKey
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MetroLoopStyleTest {
    private val metrolist = MetroLoopPresets.Metrolist
    private val metroLoop = MetroLoopPresets.MetroLoop

    // ---- presets and Custom --------------------------------------------------------------------------------------------

    @Test
    fun presetsAreDistinctAndDetected() {
        assertNotEquals(metrolist, metroLoop)
        assertEquals(PlayerStylePreset.METROLIST, MetroLoopPresets.detect(metrolist))
        assertEquals(PlayerStylePreset.METROLOOP, MetroLoopPresets.detect(metroLoop))
        assertEquals(metrolist, MetroLoopPresets.optionsFor(PlayerStylePreset.METROLIST))
        assertEquals(metroLoop, MetroLoopPresets.optionsFor(PlayerStylePreset.METROLOOP))
        assertEquals(null, MetroLoopPresets.optionsFor(PlayerStylePreset.CUSTOM))
    }

    @Test
    fun theMetroLoopPresetIsWhatTheOldMasterOnResolved() {
        // Verified against the old resolver: master on with every option on Auto.
        assertEquals(ObsidianPlayerLayout.OBSIDIAN, metroLoop.layout)
        assertEquals(SongTransitionStyle.SKETCH_WAVE, metroLoop.transition)
        assertEquals(ProgressBarStyle.OBSIDIAN_LINEAR, metroLoop.progress)
        assertTrue(metroLoop.morph && metroLoop.pressSquish && metroLoop.textBlurIn)
        assertTrue(metroLoop.liveBackground && metroLoop.immersiveArtwork)
    }

    @Test
    fun changingAnySingleOptionOfAPresetGivesCustom() {
        for (base in listOf(metrolist, metroLoop)) {
            val other = if (base == metrolist) metroLoop else metrolist
            val variants =
                listOf(
                    base.copy(layout = other.layout),
                    base.copy(immersiveArtwork = other.immersiveArtwork),
                    base.copy(liveBackground = other.liveBackground),
                    base.copy(transition = other.transition),
                    base.copy(morph = other.morph),
                    base.copy(pressSquish = other.pressSquish),
                    base.copy(textBlurIn = other.textBlurIn),
                    base.copy(progress = other.progress),
                )
            variants.forEach { assertEquals(PlayerStylePreset.CUSTOM, MetroLoopPresets.detect(it), "$it") }
        }
    }

    @Test
    fun customChoicesOutsideBothPresetsAreCustom() {
        val options = metroLoop.copy(transition = SongTransitionStyle.CLASSIC, progress = ProgressBarStyle.OBSIDIAN_SQUIGGLY)
        assertEquals(PlayerStylePreset.CUSTOM, MetroLoopPresets.detect(options))
    }

    @Test
    fun choosingAPresetWritesEveryOptionExplicitly() {
        val settings = Settings(MapSettings())
        settings.applyMetroLoopStyle(metroLoop)
        assertEquals(metroLoop, settings.metroLoopStyleOptions())
        assertEquals(PlayerStylePreset.METROLOOP, MetroLoopPresets.detect(settings.metroLoopStyleOptions()))
        assertNoAuto(settings)
        settings.applyMetroLoopStyle(metrolist)
        assertEquals(metrolist, settings.metroLoopStyleOptions())
        assertNoAuto(settings)
    }

    @Test
    fun anOptionStaysChangeableAfterAPresetAndTheRowShowsCustom() {
        val settings = Settings(MapSettings())
        settings.applyMetroLoopStyle(metroLoop)
        settings.metroLoopPressSquish = ObsidianToggle.OFF
        assertEquals(PlayerStylePreset.CUSTOM, MetroLoopPresets.detect(settings.metroLoopStyleOptions()))
        settings.metroLoopPressSquish = ObsidianToggle.ON
        assertEquals(PlayerStylePreset.METROLOOP, MetroLoopPresets.detect(settings.metroLoopStyleOptions()))
    }

    @Test
    fun aStrayAutoReadsAsTheMetrolistValue() {
        val settings = Settings(MapSettings())
        settings.metroLoopPlayerLayout = ObsidianPlayerLayout.AUTO
        settings.metroLoopSongTransition = SongTransitionStyle.AUTO
        settings.metroLoopProgressBar = ProgressBarStyle.AUTO
        settings.metroLoopLiveBackground = ObsidianToggle.AUTO
        assertEquals(metrolist, settings.metroLoopStyleOptions())
    }

    @Test
    fun aFreshInstallIsTheMetrolistPresetWithNoAuto() {
        val settings = Settings(MapSettings())
        assertEquals(metrolist, settings.metroLoopStyleOptions())
        assertNoAuto(settings)
    }

    private fun assertNoAuto(settings: Settings) {
        assertNotEquals(ObsidianPlayerLayout.AUTO, settings.metroLoopPlayerLayout)
        assertNotEquals(SongTransitionStyle.AUTO, settings.metroLoopSongTransition)
        assertNotEquals(ProgressBarStyle.AUTO, settings.metroLoopProgressBar)
        listOf(
            settings.metroLoopPlayerMorph,
            settings.metroLoopPressSquish,
            settings.metroLoopTextBlurIn,
            settings.metroLoopLiveBackground,
            settings.metroLoopImmersiveArtwork,
        ).forEach { assertNotEquals(ObsidianToggle.AUTO, it) }
    }

    // ---- migration ----------------------------------------------------------------------------------------------------

    private val allKeys =
        listOf(
            MetroLoopPlayerLayoutKey,
            MetroLoopSongTransitionKey,
            MetroLoopProgressBarKey,
            MetroLoopPlayerMorphKey,
            MetroLoopPressSquishKey,
            MetroLoopTextBlurInKey,
            MetroLoopLiveBackgroundKey,
            MetroLoopImmersiveArtworkKey,
        )

    // What each option resolved to under the old resolver, written out by hand: master on / master off.
    private val expectedOn =
        mapOf(
            MetroLoopPlayerLayoutKey to ObsidianPlayerLayout.OBSIDIAN.ordinal,
            MetroLoopSongTransitionKey to SongTransitionStyle.SKETCH_WAVE.ordinal,
            MetroLoopProgressBarKey to ProgressBarStyle.OBSIDIAN_LINEAR.ordinal,
            MetroLoopPlayerMorphKey to ObsidianToggle.ON.ordinal,
            MetroLoopPressSquishKey to ObsidianToggle.ON.ordinal,
            MetroLoopTextBlurInKey to ObsidianToggle.ON.ordinal,
            MetroLoopLiveBackgroundKey to ObsidianToggle.ON.ordinal,
            MetroLoopImmersiveArtworkKey to ObsidianToggle.ON.ordinal,
        )
    private val expectedOff =
        mapOf(
            MetroLoopPlayerLayoutKey to ObsidianPlayerLayout.METROLIST.ordinal,
            MetroLoopSongTransitionKey to SongTransitionStyle.METROLIST.ordinal,
            MetroLoopProgressBarKey to ProgressBarStyle.METROLIST.ordinal,
            MetroLoopPlayerMorphKey to ObsidianToggle.OFF.ordinal,
            MetroLoopPressSquishKey to ObsidianToggle.OFF.ordinal,
            MetroLoopTextBlurInKey to ObsidianToggle.OFF.ordinal,
            MetroLoopLiveBackgroundKey to ObsidianToggle.OFF.ordinal,
            MetroLoopImmersiveArtworkKey to ObsidianToggle.OFF.ordinal,
        )

    @Test
    fun autoIsOrdinalZeroInEveryEnum() {
        assertEquals(LEGACY_AUTO_ORDINAL, ObsidianPlayerLayout.AUTO.ordinal)
        assertEquals(LEGACY_AUTO_ORDINAL, SongTransitionStyle.AUTO.ordinal)
        assertEquals(LEGACY_AUTO_ORDINAL, ProgressBarStyle.AUTO.ordinal)
        assertEquals(LEGACY_AUTO_ORDINAL, ObsidianToggle.AUTO.ordinal)
        assertEquals(allKeys.toSet(), METROLOOP_STYLE_KEYS.toSet())
    }

    @Test
    fun everyAutoValueBecomesTheOldResolvedValueForBothMasterStates() {
        for (master in listOf(true, false)) {
            val expected = if (master) expectedOn else expectedOff
            for (key in allKeys) {
                // One option on Auto, the others explicit and different from the master's value.
                val others = allKeys.filter { it != key }.associateWith { (if (master) expectedOff else expectedOn).getValue(it) }
                val migrated = migratedMetroLoopStyleValues(master, others + (key to LEGACY_AUTO_ORDINAL))
                assertEquals(mapOf(key to expected.getValue(key)), migrated, "master=$master key=$key")
            }
        }
    }

    @Test
    fun aMissingKeyCountsAsAutoBecauseAutoWasTheDefault() {
        assertEquals(expectedOn, migratedMetroLoopStyleValues(true, emptyMap()))
        assertEquals(expectedOff, migratedMetroLoopStyleValues(false, emptyMap()))
    }

    @Test
    fun explicitValuesAreNeverChangedByTheMigration() {
        val explicit = allKeys.associateWith { expectedOff.getValue(it) }
        assertEquals(emptyMap(), migratedMetroLoopStyleValues(true, explicit))
        assertEquals(emptyMap(), migratedMetroLoopStyleValues(false, explicit))
    }

    private fun storeWith(
        master: Boolean?,
        stored: Map<String, Int>,
    ) = MapSettings().also { map ->
        master?.let { map.putBoolean(MetroLoopObsidianMasterKey, it) }
        stored.forEach { (key, value) -> map.putInt(key, value) }
    }

    @Test
    fun anOwnerWithTheMasterOnSeesNoChangeOnFirstRead() {
        // The old default: the master on and every option still on Auto (keys never written or written as 0).
        for (autoStored in listOf(emptyMap(), allKeys.associateWith { LEGACY_AUTO_ORDINAL })) {
            val map = storeWith(true, autoStored)
            val settings = Settings(map)
            assertEquals(metroLoop, settings.metroLoopStyleOptions())
            assertEquals(PlayerStylePreset.METROLOOP, MetroLoopPresets.detect(settings.metroLoopStyleOptions()))
            allKeys.forEach { assertEquals(expectedOn.getValue(it), map.getInt(it, -1), it) }
            assertTrue(map.getBoolean(MetroLoopObsidianMasterKey, false), "the master key is kept")
        }
    }

    @Test
    fun theOwnersExactStoredDataResolvesToTheMetroLoopPreset() {
        // master ON, layout = 0, morph = 0, live = 1, immersive = 1, everything else missing.
        val map =
            storeWith(
                true,
                mapOf(
                    MetroLoopPlayerLayoutKey to LEGACY_AUTO_ORDINAL,
                    MetroLoopPlayerMorphKey to LEGACY_AUTO_ORDINAL,
                    MetroLoopLiveBackgroundKey to ObsidianToggle.ON.ordinal,
                    MetroLoopImmersiveArtworkKey to ObsidianToggle.ON.ordinal,
                ),
            )
        val settings = Settings(map)
        assertEquals(metroLoop, settings.metroLoopStyleOptions())
        assertEquals(PlayerStylePreset.METROLOOP, MetroLoopPresets.detect(settings.metroLoopStyleOptions()))
        allKeys.forEach { assertEquals(expectedOn.getValue(it), map.getInt(it, -1), it) }
    }

    @Test
    fun anOwnerWithTheMasterOffGetsTheMetrolistValues() {
        val map = storeWith(false, allKeys.associateWith { LEGACY_AUTO_ORDINAL })
        assertEquals(metrolist, Settings(map).metroLoopStyleOptions())
        val noMaster = storeWith(null, emptyMap())
        assertEquals(metrolist, Settings(noMaster).metroLoopStyleOptions())
    }

    @Test
    fun mixedExplicitAndAutoKeepsTheExplicitChoicesWithTheMasterOn() {
        val map =
            storeWith(
                true,
                mapOf(
                    MetroLoopSongTransitionKey to SongTransitionStyle.CLASSIC.ordinal,
                    MetroLoopProgressBarKey to ProgressBarStyle.OBSIDIAN_SQUIGGLY.ordinal,
                    MetroLoopPressSquishKey to ObsidianToggle.OFF.ordinal,
                ),
            )
        val options = Settings(map).metroLoopStyleOptions()
        assertEquals(
            metroLoop.copy(
                transition = SongTransitionStyle.CLASSIC,
                progress = ProgressBarStyle.OBSIDIAN_SQUIGGLY,
                pressSquish = false,
            ),
            options,
        )
        assertEquals(PlayerStylePreset.CUSTOM, MetroLoopPresets.detect(options))
    }

    @Test
    fun theMigrationRunsOnceAndALaterChoiceIsNotUndone() {
        val map = storeWith(true, emptyMap())
        Settings(map).applyMetroLoopStyle(metrolist)
        // A second start with the master key still stored: the explicit Metrolist values stay.
        assertEquals(metrolist, Settings(map).metroLoopStyleOptions())
    }

    @Test
    fun anOldBackupsAutoValuesAreMigratedOnMergeAndMissingKeysStay() {
        val settings = Settings(MapSettings())

        fun entry(
            key: String,
            value: Int,
        ) = PortableSetting(key, SettingType.INT, value.toString())
        settings.importBackupSettings(
            PortableSettings(
                entries =
                    listOf(
                        PortableSetting(MetroLoopObsidianMasterKey, SettingType.BOOLEAN, "true"),
                        entry(MetroLoopPlayerLayoutKey, LEGACY_AUTO_ORDINAL),
                        entry(MetroLoopSongTransitionKey, SongTransitionStyle.CLASSIC.ordinal),
                    ),
            ),
        )
        // The Auto layout becomes MetroLoop (the backup's master is ON); the keys the backup lacks keep the device's values.
        assertEquals(
            metrolist.copy(layout = ObsidianPlayerLayout.OBSIDIAN, transition = SongTransitionStyle.CLASSIC),
            settings.metroLoopStyleOptions(),
        )
    }

    @Test
    fun mergingAnOldBackupKeepsTheDevicesExplicitChoicesTheBackupDoesNotMention() {
        val settings = Settings(MapSettings())
        settings.applyMetroLoopStyle(metroLoop.copy(progress = ProgressBarStyle.OBSIDIAN_SQUIGGLY, liveBackground = false))
        // A pre-T16 backup: the old master ON, one Auto value and one explicit value. The other keys are missing.
        settings.importBackupSettings(
            PortableSettings(
                entries =
                    listOf(
                        PortableSetting(MetroLoopObsidianMasterKey, SettingType.BOOLEAN, "true"),
                        PortableSetting(MetroLoopPressSquishKey, SettingType.INT, LEGACY_AUTO_ORDINAL.toString()),
                        PortableSetting(MetroLoopImmersiveArtworkKey, SettingType.INT, ObsidianToggle.OFF.ordinal.toString()),
                    ),
            ),
        )
        val options = settings.metroLoopStyleOptions()
        // Missing keys are left alone: Squiggly and live background off survive.
        assertEquals(ProgressBarStyle.OBSIDIAN_SQUIGGLY, options.progress)
        assertFalse(options.liveBackground)
        // The Auto value that the backup carries is converted with the backup's master, and the explicit value is applied.
        assertTrue(options.pressSquish)
        assertFalse(options.immersiveArtwork)
    }

    @Test
    fun aFullRestoreOfAnOldSnapshotResolvesKeysItLacks() {
        val settings = Settings(MapSettings())
        settings.restoreBackupSettingsSnapshot(
            PortableSettings(entries = listOf(PortableSetting(MetroLoopObsidianMasterKey, SettingType.BOOLEAN, "true"))),
        )
        assertEquals(metroLoop, settings.metroLoopStyleOptions())
    }

    @Test
    fun aFullRestoreOfAPostT16SnapshotIsExact() {
        val settings = Settings(MapSettings())
        settings.applyMetroLoopStyle(metroLoop)
        val snapshot = settings.exportBackupSettings()
        settings.applyMetroLoopStyle(metrolist)
        settings.restoreBackupSettingsSnapshot(snapshot)
        assertEquals(metroLoop, settings.metroLoopStyleOptions())
    }

    @Test
    fun aBackupWithExplicitValuesIsImportedAsIsEvenWithTheOldMasterKeyOn() {
        val settings = Settings(MapSettings())
        settings.applyMetroLoopStyle(metroLoop)
        settings.importBackupSettings(
            PortableSettings(
                entries =
                    listOf(PortableSetting(MetroLoopObsidianMasterKey, SettingType.BOOLEAN, "true")) +
                        expectedOff.map { (key, value) -> PortableSetting(key, SettingType.INT, value.toString()) },
            ),
        )
        assertEquals(metrolist, settings.metroLoopStyleOptions())
    }

    // ---- overridden Metrolist rows -------------------------------------------------------------------------------------

    private fun overridden(
        options: MetroLoopStyleOptions,
        available: Boolean = true,
        device: MetroLoopDevice = MetroLoopDevice.PhonePortrait,
    ) = MetroLoopOverriddenRow.entries.filter { isOverriddenByMetroLoop(it, options, available, device) }.toSet()

    @Test
    fun withTheMetrolistPresetNoRowIsControlled() {
        assertEquals(emptySet(), overridden(metrolist))
    }

    @Test
    fun tabletsTvsAndLandscapeKeepTheLayoutRowsEditable() {
        val layoutRows =
            setOf(
                MetroLoopOverriddenRow.PLAYER_THUMBNAIL_STYLE,
                MetroLoopOverriddenRow.IMMERSIVE_PLAYER,
                MetroLoopOverriddenRow.PLAYER_TYPE,
                MetroLoopOverriddenRow.PLAYER_ACTIONS_AT_BOTTOM,
                MetroLoopOverriddenRow.ROUNDED_PLAY_BUTTON,
            )
        val notPhonePortrait =
            listOf(
                MetroLoopDevice(phone = false, portrait = true), // tablet or TV
                MetroLoopDevice(phone = false, portrait = false),
                MetroLoopDevice(phone = true, portrait = false), // phone in landscape
            )
        for (device in notPhonePortrait) {
            val rows = overridden(metroLoop, device = device)
            assertEquals(emptySet(), rows.intersect(layoutRows), "$device")
            // Live Background, the progress bar and their rows are not portrait-phone only.
            assertEquals(
                setOf(
                    MetroLoopOverriddenRow.PLAYER_BACKGROUND_STYLE,
                    MetroLoopOverriddenRow.SLIDER_STYLE,
                    MetroLoopOverriddenRow.SLIDER_THICKNESS,
                ),
                rows,
                "$device",
            )
        }
        assertEquals(layoutRows, overridden(metroLoop).intersect(layoutRows))
    }

    @Test
    fun immersiveBackgroundLockNeedsAPortraitPhone() {
        val immersiveOnly = metrolist.copy(layout = ObsidianPlayerLayout.OBSIDIAN, immersiveArtwork = true)
        assertTrue(MetroLoopOverriddenRow.PLAYER_BACKGROUND_STYLE in overridden(immersiveOnly))
        assertFalse(MetroLoopOverriddenRow.PLAYER_BACKGROUND_STYLE in overridden(immersiveOnly, device = MetroLoopDevice(false, true)))
    }

    @Test
    fun withTheMetroLoopPresetOnAPortraitPhoneEveryOverriddenRowIsControlled() {
        assertEquals(MetroLoopOverriddenRow.entries.toSet(), overridden(metroLoop))
    }

    @Test
    fun nothingIsControlledWhereTheOptionsAreNotShown() {
        assertEquals(emptySet(), overridden(metroLoop, available = false))
    }

    @Test
    fun theProgressBarOverridesTheSliderRowsWhateverTheLayout() {
        val rows = setOf(MetroLoopOverriddenRow.SLIDER_STYLE, MetroLoopOverriddenRow.SLIDER_THICKNESS)
        for (progress in listOf(ProgressBarStyle.OBSIDIAN_SQUIGGLY, ProgressBarStyle.OBSIDIAN_LINEAR)) {
            assertEquals(rows, overridden(metrolist.copy(progress = progress)), "$progress")
        }
    }

    @Test
    fun theLayoutOverridesTheLayoutRowsOnly() {
        val options = metrolist.copy(layout = ObsidianPlayerLayout.OBSIDIAN)
        assertEquals(
            setOf(
                MetroLoopOverriddenRow.PLAYER_TYPE,
                MetroLoopOverriddenRow.PLAYER_ACTIONS_AT_BOTTOM,
                MetroLoopOverriddenRow.ROUNDED_PLAY_BUTTON,
            ),
            overridden(options),
        )
    }

    @Test
    fun liveBackgroundOverridesTheBackgroundStyleRowAlone() {
        assertEquals(setOf(MetroLoopOverriddenRow.PLAYER_BACKGROUND_STYLE), overridden(metrolist.copy(liveBackground = true)))
    }

    @Test
    fun immersiveOnlyOverridesWithTheMetroLoopLayout() {
        // Immersive needs the MetroLoop phone layout, so without it Metrolist's thumbnail and system bar rows still apply.
        val withoutLayout = overridden(metrolist.copy(immersiveArtwork = true))
        assertFalse(MetroLoopOverriddenRow.PLAYER_THUMBNAIL_STYLE in withoutLayout)
        assertFalse(MetroLoopOverriddenRow.IMMERSIVE_PLAYER in withoutLayout)
        assertFalse(MetroLoopOverriddenRow.PLAYER_BACKGROUND_STYLE in withoutLayout)
        val withLayout = overridden(metrolist.copy(layout = ObsidianPlayerLayout.OBSIDIAN, immersiveArtwork = true))
        assertTrue(MetroLoopOverriddenRow.PLAYER_THUMBNAIL_STYLE in withLayout)
        assertTrue(MetroLoopOverriddenRow.IMMERSIVE_PLAYER in withLayout)
        assertTrue(MetroLoopOverriddenRow.PLAYER_BACKGROUND_STYLE in withLayout)
    }

    @Test
    fun motionOptionsOverrideNoMetrolistRow() {
        val motion = metrolist.copy(transition = SongTransitionStyle.SKETCH_WAVE, morph = true, pressSquish = true, textBlurIn = true)
        assertEquals(emptySet(), overridden(motion))
    }

    // ---- Between songs ------------------------------------------------------------------------------------------------

    @Test
    fun betweenSongsMapsOntoMetrolistsCrossfadeToggle() {
        val settings = Settings(MapSettings())
        assertEquals(BetweenSongs.OFF, settings.metroLoopBetweenSongs)
        settings.metroLoopBetweenSongs = BetweenSongs.CROSSFADE
        assertTrue(settings.crossfadeEnabled)
        assertEquals(BetweenSongs.CROSSFADE, settings.metroLoopBetweenSongs)
        settings.metroLoopBetweenSongs = BetweenSongs.OFF
        assertFalse(settings.crossfadeEnabled)
        // Without Automix, Metrolist's own key and the choice agree. With Automix on they can differ (see the Automix tests):
        // there are two stored keys, and the choice is the only reader of both.
        settings.crossfadeEnabled = true
        assertEquals(BetweenSongs.CROSSFADE, settings.metroLoopBetweenSongs)
    }

    @Test
    fun theCrossfadeSwitchOnPlatformsWithoutTheChoiceGoesThroughTheChoice() {
        val settings = Settings(MapSettings())
        settings.setMetroLoopCrossfadeSwitch(true)
        assertEquals(BetweenSongs.CROSSFADE, settings.metroLoopBetweenSongs)
        // A stored Automix key (restored from a backup) does not survive turning the switch off.
        settings.metroLoopBetweenSongs = BetweenSongs.AUTOMIX
        settings.setMetroLoopCrossfadeSwitch(false)
        assertEquals(BetweenSongs.OFF, settings.metroLoopBetweenSongs)
        assertFalse(settings.crossfadeEnabled)
        assertFalse(settings.metroLoopAutomix)
        assertFalse(settings.metroLoopMixesBetweenSongs)
    }

    @Test
    fun betweenSongsHasThreeChoicesInOrder() {
        assertEquals(listOf(BetweenSongs.OFF, BetweenSongs.CROSSFADE, BetweenSongs.AUTOMIX), BetweenSongs.entries.toList())
    }

    @Test
    fun betweenSongsOfReadsBothKeysWithAutomixWinning() {
        assertEquals(BetweenSongs.OFF, betweenSongsOf(crossfadeEnabled = false, automixEnabled = false))
        assertEquals(BetweenSongs.OFF, betweenSongsOf(crossfadeEnabled = false))
        assertEquals(BetweenSongs.CROSSFADE, betweenSongsOf(crossfadeEnabled = true, automixEnabled = false))
        assertEquals(BetweenSongs.AUTOMIX, betweenSongsOf(crossfadeEnabled = false, automixEnabled = true))
        // Automix takes priority over crossfade when both keys are on.
        assertEquals(BetweenSongs.AUTOMIX, betweenSongsOf(crossfadeEnabled = true, automixEnabled = true))
    }

    @Test
    fun choosingAutomixTurnsTheAutomixGateOnAndKeepsCrossfadeAsTheFallbackForOtherPlatforms() {
        val settings = Settings(MapSettings())
        settings.metroLoopBetweenSongs = BetweenSongs.AUTOMIX
        assertTrue(settings.metroLoopAutomix)
        assertTrue(settings.crossfadeEnabled)
        assertEquals(BetweenSongs.AUTOMIX, settings.metroLoopBetweenSongs)
    }

    @Test
    fun theChoiceAndTheAutomixGateNeverDisagree() {
        val settings = Settings(MapSettings())
        for (choice in BetweenSongs.entries) {
            settings.metroLoopBetweenSongs = choice
            assertEquals(choice, settings.metroLoopBetweenSongs, "read back $choice")
            assertEquals(choice == BetweenSongs.AUTOMIX, settings.metroLoopAutomix, "gate for $choice")
            assertEquals(choice != BetweenSongs.OFF, settings.metroLoopMixesBetweenSongs, "mixing for $choice")
        }
    }

    @Test
    fun leavingAutomixTurnsTheGateOff() {
        val settings = Settings(MapSettings())
        settings.metroLoopBetweenSongs = BetweenSongs.AUTOMIX
        settings.metroLoopBetweenSongs = BetweenSongs.CROSSFADE
        assertFalse(settings.metroLoopAutomix)
        assertTrue(settings.crossfadeEnabled)
        settings.metroLoopBetweenSongs = BetweenSongs.AUTOMIX
        settings.metroLoopBetweenSongs = BetweenSongs.OFF
        assertFalse(settings.metroLoopAutomix)
        assertFalse(settings.crossfadeEnabled)
    }

    @Test
    fun theAutomixGateAloneIsTheAutomixChoice() {
        // The debug hook and the scheduler read and write the gate directly; the choice follows.
        val settings = Settings(MapSettings())
        settings.metroLoopAutomix = true
        assertEquals(BetweenSongs.AUTOMIX, settings.metroLoopBetweenSongs)
        assertTrue(settings.metroLoopMixesBetweenSongs)
        settings.metroLoopAutomix = false
        assertEquals(BetweenSongs.OFF, settings.metroLoopBetweenSongs)
        assertFalse(settings.metroLoopMixesBetweenSongs)
    }

    @Test
    fun switchingMetrolistsCrossfadeToggleOffKeepsAutomixChosen() {
        val settings = Settings(MapSettings())
        settings.metroLoopBetweenSongs = BetweenSongs.AUTOMIX
        settings.crossfadeEnabled = false
        assertEquals(BetweenSongs.AUTOMIX, settings.metroLoopBetweenSongs)
        assertTrue(settings.metroLoopMixesBetweenSongs)
    }

    @Test
    fun withAutomixOffTheChoiceBehavesExactlyAsBefore() {
        val settings = Settings(MapSettings())
        assertFalse(settings.metroLoopMixesBetweenSongs)
        settings.crossfadeEnabled = true
        assertEquals(BetweenSongs.CROSSFADE, settings.metroLoopBetweenSongs)
        assertTrue(settings.metroLoopMixesBetweenSongs)
        assertFalse(settings.metroLoopAutomix)
    }

    @Test
    fun choosingAPresetLeavesBetweenSongsAlone() {
        val settings = Settings(MapSettings())
        settings.metroLoopBetweenSongs = BetweenSongs.CROSSFADE
        settings.applyMetroLoopStyle(metroLoop)
        settings.applyMetroLoopStyle(metrolist)
        assertEquals(BetweenSongs.CROSSFADE, settings.metroLoopBetweenSongs)
    }
    // ---- Match tempo (Automix phase B) ----------------------------------------------------------------------------------

    @Test
    fun matchTempoIsOffByDefaultAndOnlyCountsWithAutomix() {
        val settings = Settings(MapSettings())
        assertFalse(settings.metroLoopMatchTempo)
        assertFalse(settings.metroLoopMatchesTempo)
        settings.metroLoopMatchTempo = true
        // The switch alone does nothing: Automix is not chosen.
        assertFalse(settings.metroLoopMatchesTempo)
        settings.metroLoopBetweenSongs = BetweenSongs.AUTOMIX
        assertTrue(settings.metroLoopMatchesTempo)
        settings.metroLoopBetweenSongs = BetweenSongs.CROSSFADE
        assertFalse(settings.metroLoopMatchesTempo)
        // The stored choice survives choosing something else and coming back.
        settings.metroLoopBetweenSongs = BetweenSongs.AUTOMIX
        assertTrue(settings.metroLoopMatchesTempo)
    }

    @Test
    fun theMatchTempoSwitchShowsOnlyForAutomixAndOnlyOnAndroid() {
        for (mode in BetweenSongs.entries) {
            assertEquals(mode == BetweenSongs.AUTOMIX, metroLoopShowsMatchTempo(androidPlatform = true, mode = mode), "android $mode")
            assertFalse(metroLoopShowsMatchTempo(androidPlatform = false, mode = mode), "desktop $mode")
        }
    }
}
